package com.centroconectado.api.biblioteca.asistente.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.asistente.AsistenteService;
import com.centroconectado.api.biblioteca.asistente.DisponibilidadAsistente;
import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;
import com.centroconectado.api.biblioteca.asistente.RecuperadorFragmentos;
import com.centroconectado.api.biblioteca.asistente.evals.CasoEval.Esperado;
import com.centroconectado.api.biblioteca.dto.RespuestaAsistenteDto;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.common.exception.CampoInvalidoException;
import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.centroconectado.api.ia.ProveedorLlm;
import com.centroconectado.api.ia.RespuestaLlm;
import com.centroconectado.api.jobs.TareasProgramadas;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * Nivel 2 de los evals: el set completo contra Gemini real y la base de la demo (PostgreSQL en el puerto 5433, ya
 * sembrada e indexada por la demo). Manual: mvn verify no lo corre (el nombre no termina en Test ni en IT) y además
 * pide -Devals.gemini=true. Gasta cuota gratuita de Gemini.
 * <pre>
 * cd backend
 * mvn test -Dtest=EvalsGemini -Devals.gemini=true -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * Cada caso pasa por AsistenteService.preguntar, el camino del endpoint sin HTTP: detector, embeddings y modelo reales,
 * permisos en el SQL y validación de citas. Entre preguntas que salen a Gemini hay una pausa (-Devals.pausa-segundos,
 * 6 por defecto) y sin reintentos propios: en el primer 429 que sobreviva al reintento del cliente se corta y queda el
 * reporte parcial. No distingue la cuota diaria de la por minuto (el cliente nunca lee el cuerpo del error); con la
 * pausa por defecto, la por minuto no debería llegar.
 * <p>
 * Escribe ../docs/evals/resultado-AAAA-MM-DD.md (lo reescribe después de cada caso). La key llega como en la demo
 * (ver {@link SoporteEvalsGemini}); si falta, falla antes de llamar a nada. No escribe en la base: sin Flyway, sin
 * seed, sin indexar al arrancar y sin las tareas programadas.
 */
@EnabledIfSystemProperty(named = "evals.gemini", matches = "true")
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "app.seed=false",
        "app.asistente.indexar-al-arrancar=false",
        "app.asistente.limites.por-minuto=1000",
        "app.asistente.limites.por-dia=1000"})
@ActiveProfiles("postgres")
@Import(EvalsGemini.Config.class)
class EvalsGemini {

    private static final Logger log = LoggerFactory.getLogger(EvalsGemini.class);
    /** Problemas de configuración: todas las preguntas siguientes fallarían igual. */
    private static final Set<Motivo> CORTAN = Set.of(Motivo.LIMITE_CUOTA, Motivo.NO_CONFIGURADO, Motivo.TLS,
            Motivo.SIN_CONEXION);

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        Traza traza() {
            return new Traza();
        }

        @Bean
        @Primary
        RecuperadorQueAnota recuperadorQueAnota(NamedParameterJdbcTemplate jdbc, Traza traza) {
            return new RecuperadorQueAnota(jdbc, traza);
        }

        @Bean
        @Primary
        ProveedorLlm llmQueAnota(@Qualifier("proveedorLlm") ProveedorLlm gemini, Traza traza) {
            return (pregunta, contexto) -> {
                try {
                    RespuestaLlm r = gemini.responder(pregunta, contexto);
                    traza.modelo = r.modelo();
                    return r;
                } catch (ProveedorIaException e) {
                    traza.falla = e;
                    throw e;
                }
            };
        }

        @Bean
        @Primary
        EmbeddingsQueAnotan embeddingsQueAnotan(@Qualifier("proveedorEmbeddings") ProveedorEmbeddings gemini,
                                                Traza traza) {
            return new EmbeddingsQueAnotan(gemini, traza);
        }
    }

    /** Que este proceso no mande recordatorios ni toque vencimientos de la base de la demo. */
    @MockitoBean
    private TareasProgramadas tareasProgramadas;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.jwt.secret", SoporteEvalsGemini::secretoJwtAlAzar);
        registro.add("spring.datasource.url", EvalsGemini::urlDeLaBase);
    }

    @BeforeAll
    static void laBaseDeLaDemoEstaArriba() {
        Matcher m = Pattern.compile("//([^:/]+):(\\d+)/").matcher(urlDeLaBase());
        if (!m.find()) {
            return;
        }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(m.group(1), Integer.parseInt(m.group(2))), 2000);
        } catch (IOException e) {
            fail("No hay PostgreSQL en " + m.group(1) + ":" + m.group(2) + ". Levantá la base de la demo "
                    + "(INICIAR-DEMO.cmd, o docker compose -f backend/docker-compose.yml up -d) o pasá -Devals.db-url=...");
        }
    }

    @Autowired private AsistenteService asistente;
    @Autowired private DisponibilidadAsistente disponibilidad;
    @Autowired private ProveedorEmbeddings embeddings;
    @Autowired private AppProperties props;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private DocumentoRepository documentos;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private Traza traza;

    @Test
    void correrElSetContraGemini() {
        assertThat(disponibilidad.habilitado()).as(SoporteEvalsGemini.FALTA_KEY).isTrue();
        Integer indexados = jdbc.queryForObject(
                "SELECT COUNT(*) FROM documento_fragmentos WHERE modelo_embedding = ?", Integer.class, embeddings.modelo());
        assertThat(indexados).as("La base no tiene fragmentos indexados con %s: arrancá la demo una vez para que indexe.",
                embeddings.modelo()).isPositive();

        SetDeEvals set = SetDeEvals.cargar();
        Duration pausa = SoporteEvalsGemini.pausaConfigurada(6);
        LocalDateTime inicio = LocalDateTime.now(clock);
        Path archivo = Path.of("..", "docs", "evals", "resultado-" + inicio.toLocalDate() + ".md").toAbsolutePath().normalize();
        AppProperties.Gemini gemini = props.asistente().gemini();
        ReporteNivel2.Corrida corrida = new ReporteNivel2.Corrida(inicio, urlDeLaBase().replaceFirst("^jdbc:postgresql://", ""),
                embeddings.modelo(), gemini.modeloRespuestas(), gemini.modeloRespuestasRespaldo(),
                props.asistente().recuperacion().umbralSimilitud(), props.asistente().recuperacion().topK(), pausa,
                noVisibles(inicio), set.casos().size());

        List<ResultadoNivel2> resultados = new ArrayList<>();
        String corte = null;
        Motivo motivoDelCorte = null;
        boolean salioAGemini = false;
        for (CasoEval caso : set.casos()) {
            if (caso.llegaALaBusqueda()) {
                if (salioAGemini) {
                    SoporteEvalsGemini.pausa(pausa);
                }
                salioAGemini = true;
            }
            resultados.add(correr(caso));
            ProveedorIaException falla = traza.falla;
            if (falla != null && CORTAN.contains(falla.getMotivo())) {
                motivoDelCorte = falla.getMotivo();
                corte = (motivoDelCorte == Motivo.LIMITE_CUOTA ? "429 de cuota" : "falla de " + motivoDelCorte)
                        + " en " + caso.id() + ".";
                break;
            }
            escribir(archivo, ReporteNivel2.markdown(corrida, resultados, null));
        }
        escribir(archivo, ReporteNivel2.markdown(corrida, resultados, corte));

        long aciertos = resultados.stream().filter(ResultadoNivel2::acierto).count();
        log.info("Evals nivel 2: {} de {} aciertos en {} casos corridos{}. Reporte: {}", aciertos, resultados.size(),
                resultados.size(), corte == null ? "" : " (cortado: " + corte + ")", archivo);
        assertThat(resultados).as("Fuga de permisos: es un bug, no un resultado. Detalle en %s", archivo)
                .allMatch(r -> r.fugas().isEmpty());
        if (motivoDelCorte != null && motivoDelCorte != Motivo.LIMITE_CUOTA) {
            fail("Se cortó por " + motivoDelCorte + ". " + SoporteEvalsGemini.PISTA_TLS + " Reporte parcial: " + archivo);
        }
    }

    private ResultadoNivel2 correr(CasoEval caso) {
        UsuarioAutenticado u = UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase(caso.usuario())
                .orElseThrow(() -> new IllegalStateException("No existe el usuario de demo " + caso.usuario())));
        traza.limpiar();
        long inicio = System.nanoTime();
        try {
            RespuestaAsistenteDto r = asistente.preguntar(u, caso.pregunta());
            return new ResultadoNivel2(caso, r.encontrado() ? Esperado.RESPONDE : Esperado.NO_ENCONTRADO, null, r,
                    traza.candidatos, traza.modelo, milis(inicio));
        } catch (CampoInvalidoException e) {
            return new ResultadoNivel2(caso, Esperado.RECHAZO_400, null, null, traza.candidatos, null, milis(inicio));
        } catch (AsistenteNoDisponibleException e) {
            ProveedorIaException falla = traza.falla;
            String motivo = falla == null ? "NO_DISPONIBLE"
                    : falla.getMotivo() == Motivo.LIMITE_CUOTA ? "CUOTA (429)" : falla.getMotivo().name();
            return new ResultadoNivel2(caso, null, motivo, null, traza.candidatos, traza.modelo, milis(inicio));
        } catch (DemasiadosIntentosException e) {
            return new ResultadoNivel2(caso, null, "LIMITE_POR_USUARIO", null, traza.candidatos, null, milis(inicio));
        }
    }

    private List<String> noVisibles(LocalDateTime ahora) {
        return documentos.findAll().stream()
                .filter(d -> d.getContenido() != null && !d.getContenido().isBlank())
                .filter(d -> !d.isActivo() || d.getVigenteHasta().isBefore(ahora))
                .map(d -> d.getTitulo())
                .sorted()
                .toList();
    }

    private static String urlDeLaBase() {
        String puerto = System.getenv("DB_PUERTO_HOST");
        return System.getProperty("evals.db-url", "jdbc:postgresql://localhost:"
                + (puerto == null || puerto.isBlank() ? "5433" : puerto) + "/centro_conectado");
    }

    private static long milis(long inicioNanos) {
        return (System.nanoTime() - inicioNanos) / 1_000_000;
    }

    private static void escribir(Path archivo, String contenido) {
        try {
            Files.createDirectories(archivo.getParent());
            Files.writeString(archivo, contenido);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Lo que pasó adentro de la última consulta. Una consulta a la vez: el runner es secuencial. */
    static final class Traza {
        volatile List<FragmentoRecuperado> candidatos = List.of();
        volatile String modelo;
        volatile ProveedorIaException falla;

        void limpiar() {
            candidatos = List.of();
            modelo = null;
            falla = null;
        }
    }

    /** La búsqueda real (mismo SQL y permisos), anotando los candidatos para el reporte. */
    static class RecuperadorQueAnota extends RecuperadorFragmentos {

        private final Traza traza;

        RecuperadorQueAnota(NamedParameterJdbcTemplate jdbc, Traza traza) {
            super(jdbc);
            this.traza = traza;
        }

        @Override
        public List<FragmentoRecuperado> buscar(float[] consulta, AlcanceDocumentos alcance, String modelo, int k) {
            List<FragmentoRecuperado> candidatos = super.buscar(consulta, alcance, modelo, k);
            traza.candidatos = candidatos;
            return candidatos;
        }
    }

    /** Gemini real, anotando la falla si la hay (el servicio la convierte en "no disponible" y pierde el motivo). */
    static final class EmbeddingsQueAnotan implements ProveedorEmbeddings {

        private final ProveedorEmbeddings gemini;
        private final Traza traza;

        EmbeddingsQueAnotan(ProveedorEmbeddings gemini, Traza traza) {
            this.gemini = gemini;
            this.traza = traza;
        }

        @Override
        public String modelo() {
            return gemini.modelo();
        }

        @Override
        public List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
            try {
                return gemini.vectorizarDocumentos(titulo, textos);
            } catch (ProveedorIaException e) {
                traza.falla = e;
                throw e;
            }
        }

        @Override
        public float[] vectorizarConsulta(String texto) {
            try {
                return gemini.vectorizarConsulta(texto);
            } catch (ProveedorIaException e) {
                traza.falla = e;
                throw e;
            }
        }
    }
}
