package com.centroconectado.api.biblioteca.asistente.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.EstadoIndexacion;
import com.centroconectado.api.biblioteca.asistente.evals.FixtureEmbeddings.VectorDeConsulta;
import com.centroconectado.api.biblioteca.asistente.evals.FixtureEmbeddings.VectorDeFragmento;
import com.centroconectado.api.biblioteca.ingesta.IndexadorDocumentos;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.soporte.LlmDePrueba;

/**
 * Regenera {@link FixtureEmbeddings} con Gemini real. Manual: mvn verify no lo corre (el nombre no termina en Test ni
 * en IT) y además pide -Devals.regenerar=true. Hace falta Docker y la key (ver {@link SoporteEvalsGemini}):
 * <pre>
 * cd backend
 * mvn test -Dtest=RegenerarEmbeddingsEvals -Devals.regenerar=true -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * Siembra el seed en un PostgreSQL de Testcontainers e indexa con el indexador y el fragmentador reales (los mismos que
 * usa {@link EvalsRecuperacionIT}), grabando cada vector que devuelve Gemini. Después vectoriza el texto entero de lo
 * vencido y lo dado de baja (el IT los fuerza al índice) y la pregunta de cada caso que llega a la búsqueda. Las
 * preguntas con datos de pacientes no se mandan: no salen del servidor ni en un eval. Son unas 10 llamadas de lote y
 * una por pregunta distinta, con una pausa entre preguntas (-Devals.pausa-segundos, 1 por defecto). Al modelo de
 * respuestas no se lo llama.
 */
@EnabledIfSystemProperty(named = "evals.regenerar", matches = "true")
@SpringBootTest(properties = {
        "app.seed=true",
        "app.asistente.almacen=pgvector",
        "app.asistente.indexar-al-arrancar=false",
        "app.asistente.indexacion-sincronica=true"})
@ActiveProfiles("postgres")
@Import(RegenerarEmbeddingsEvals.Config.class)
class RegenerarEmbeddingsEvals {

    private static final Logger log = LoggerFactory.getLogger(RegenerarEmbeddingsEvals.class);

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgresConPgvector() {
            return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                    .asCompatibleSubstituteFor("postgres"));
        }

        @Bean
        @Primary
        GrabadorEmbeddings grabadorEmbeddings(@Qualifier("proveedorEmbeddings") ProveedorEmbeddings gemini) {
            return new GrabadorEmbeddings(gemini);
        }

        @Bean
        @Primary
        LlmDePrueba llmDePrueba() {
            return new LlmDePrueba();
        }
    }

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.jwt.secret", SoporteEvalsGemini::secretoJwtAlAzar);
    }

    @Autowired private AppProperties props;
    @Autowired private IndexadorDocumentos indexador;
    @Autowired private DocumentoRepository documentos;
    @Autowired private GrabadorEmbeddings grabador;
    @Autowired private Clock clock;

    @Test
    void regenerarFixture() {
        assertThat(props.asistente().gemini().tieneApiKey()).as(SoporteEvalsGemini.FALTA_KEY).isTrue();
        Duration pausa = SoporteEvalsGemini.pausaConfigurada(1);
        SetDeEvals set = SetDeEvals.cargar();

        indexador.indexarPendientes();
        LocalDateTime ahora = LocalDateTime.now(clock);
        List<Documento> conTexto = documentos.findAll().stream()
                .filter(d -> d.getContenido() != null && !d.getContenido().isBlank())
                .toList();
        for (Documento d : conTexto) {
            if (d.isActivo() && !d.getVigenteHasta().isBefore(ahora)) {
                assertThat(d.getIndexacionEstado())
                        .as("\"%s\" no se pudo indexar: el motivo está en el log (Indexación fallida). %s",
                                d.getTitulo(), SoporteEvalsGemini.PISTA_TLS)
                        .isEqualTo(EstadoIndexacion.INDEXADO);
            } else {
                grabador.vectorizarDocumentos(d.getTitulo(), List.of(d.getContenido()));
            }
        }

        Map<String, float[]> porPregunta = new LinkedHashMap<>();
        List<VectorDeConsulta> consultas = new ArrayList<>();
        for (CasoEval caso : set.casos()) {
            if (!caso.llegaALaBusqueda()) {
                continue;
            }
            float[] vector = porPregunta.get(caso.pregunta());
            if (vector == null) {
                if (!porPregunta.isEmpty()) {
                    SoporteEvalsGemini.pausa(pausa);
                }
                vector = grabador.vectorizarConsulta(caso.pregunta());
                porPregunta.put(caso.pregunta(), vector);
            }
            consultas.add(new VectorDeConsulta(caso.id(), FixtureEmbeddings.claveConsulta(caso.pregunta()),
                    FixtureEmbeddings.codificar(vector)));
        }

        List<VectorDeFragmento> fragmentos = grabador.fragmentos();
        new FixtureEmbeddings(grabador.modelo(), ProveedorEmbeddings.DIMENSIONES, LocalDate.now(clock).toString(),
                FixtureEmbeddings.COMANDO_REGENERAR, fragmentos, consultas)
                .escribir(FixtureEmbeddings.ARCHIVO);
        log.info("Fixture regenerado en {}: modelo {}, {} fragmentos, {} preguntas ({} distintas)",
                FixtureEmbeddings.ARCHIVO.toAbsolutePath(), grabador.modelo(), fragmentos.size(), consultas.size(),
                porPregunta.size());
    }

    /** Pasa cada llamada a Gemini y guarda los vectores de fragmentos que devuelve (sin duplicados). */
    static final class GrabadorEmbeddings implements ProveedorEmbeddings {

        private final ProveedorEmbeddings gemini;
        private final Map<String, VectorDeFragmento> fragmentos = new LinkedHashMap<>();

        GrabadorEmbeddings(ProveedorEmbeddings gemini) {
            this.gemini = gemini;
        }

        @Override
        public String modelo() {
            return gemini.modelo();
        }

        @Override
        public synchronized List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
            List<float[]> vectores = gemini.vectorizarDocumentos(titulo, textos);
            for (int i = 0; i < textos.size(); i++) {
                String clave = FixtureEmbeddings.claveFragmento(titulo, textos.get(i));
                fragmentos.put(clave, new VectorDeFragmento(titulo, i, clave, FixtureEmbeddings.codificar(vectores.get(i))));
            }
            return vectores;
        }

        @Override
        public float[] vectorizarConsulta(String texto) {
            return gemini.vectorizarConsulta(texto);
        }

        synchronized List<VectorDeFragmento> fragmentos() {
            return List.copyOf(fragmentos.values());
        }
    }
}
