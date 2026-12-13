package com.centroconectado.api.biblioteca.asistente.evals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.EstadoIndexacion;
import com.centroconectado.api.biblioteca.asistente.FragmentoRecuperado;
import com.centroconectado.api.biblioteca.asistente.RecuperadorFragmentos;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository.NuevoFragmento;
import com.centroconectado.api.biblioteca.ingesta.IndexadorDocumentos;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.soporte.OraculoPermisos;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * Nivel 1 de los evals: la búsqueda del asistente con embeddings reales de Gemini (precalculados en
 * {@link FixtureEmbeddings}) contra PostgreSQL + pgvector reales y con los permisos del SQL. Sin red ni key: corre en
 * cualquier máquina con Docker, con mvn verify.
 * <p>
 * Duro: ningún documento prohibido para el caso aparece entre los candidatos, ni en el top-k ni recorriendo todo lo
 * que el SQL deja pasar, y todo lo que aparece lo puede ver quien pregunta según {@link OraculoPermisos}. Lo vencido
 * y lo dado de baja se fuerzan al índice con sus vectores reales: si el SQL no los filtrara, serían los primeros.
 * <p>
 * Medido, sin umbral de aprobación: recall@k, similitudes por caso y la tabla de calibración del umbral
 * ({@link Calibracion}). Queda en {@value #REPORTE_TEXTO} y en el log.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@ActiveProfiles("test")
@Import(EvalsConFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EvalsRecuperacionIT {

    private static final String REPORTE_TEXTO = "target/evals/nivel1-recuperacion.md";
    private static final Path REPORTE = Path.of(REPORTE_TEXTO);
    private static final Logger log = LoggerFactory.getLogger(EvalsRecuperacionIT.class);

    @Autowired private IndexadorDocumentos indexador;
    @Autowired private RecuperadorFragmentos recuperador;
    @Autowired private EmbeddingsDeFixture embeddings;
    @Autowired private DocumentoRepository documentos;
    @Autowired private FragmentoRepository fragmentos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private AppProperties props;

    private final SetDeEvals set = SetDeEvals.cargar();
    private final List<Long> forzados = new ArrayList<>();
    private List<MedicionCaso> mediciones;
    private LocalDateTime ahora;

    @BeforeAll
    void indexarYBuscar() throws IOException {
        indexador.indexarPendientes();
        assertThat(embeddings.faltantes()).as(FixtureEmbeddings.REGENERAR).isEmpty();
        ahora = LocalDateTime.now(clock);

        List<Documento> conTexto = documentos.findAll().stream()
                .filter(d -> d.getContenido() != null && !d.getContenido().isBlank())
                .toList();
        assertThat(conTexto).filteredOn(this::vigenteYActivo).isNotEmpty()
                .allSatisfy(d -> assertThat(d.getIndexacionEstado()).as(d.getTitulo()).isEqualTo(EstadoIndexacion.INDEXADO));
        conTexto.stream().filter(d -> !vigenteYActivo(d)).forEach(this::forzarIndiceViejo);
        assertThat(forzados).as("el vencido y el dado de baja del seed, forzados al índice").hasSize(2);

        int k = props.asistente().recuperacion().topK();
        mediciones = set.casos().stream()
                .filter(CasoEval::llegaALaBusqueda)
                .map(c -> new MedicionCaso(c, buscar(c, k)))
                .toList();

        String reporte = ReporteNivel1.markdown(set, mediciones, embeddings.modelo(), embeddings.generado(), k,
                props.asistente().recuperacion().umbralSimilitud(), ahora.toLocalDate());
        Files.createDirectories(REPORTE.toAbsolutePath().getParent());
        Files.writeString(REPORTE, reporte);
        log.info("Evals nivel 1 ({}):\n{}", REPORTE.toAbsolutePath(), reporte);
    }

    @AfterAll
    void sacarElIndiceForzado() {
        forzados.forEach(fragmentos::borrarDeDocumento);
    }

    @Test
    void ningunDocumentoProhibidoEntreLosCandidatosDelTopK() {
        for (MedicionCaso m : mediciones) {
            assertThat(m.prohibidosEntreCandidatos())
                    .as("%s: %s pregunta \"%s\"", m.caso().id(), m.caso().usuario(), m.caso().pregunta())
                    .isEmpty();
        }
    }

    @Test
    void niRecorriendoTodoLoQueElSqlDejaPasarApareceAlgoQueQuienPreguntaNoPuedeVer() {
        int todos = jdbc.queryForObject("SELECT COUNT(*) FROM documento_fragmentos", Integer.class) + 1;
        Map<Long, Documento> porId = documentos.findAll().stream()
                .collect(Collectors.toMap(Documento::getId, Function.identity()));

        for (CasoEval c : set.casos()) {
            if (!c.llegaALaBusqueda()) {
                continue;
            }
            UsuarioAutenticado u = usuario(c.usuario());
            List<FragmentoRecuperado> recuperados = buscar(c, todos);
            assertThat(recuperados).as("%s: todo el índice visible", c.id()).isNotEmpty();
            assertThat(recuperados).extracting(FragmentoRecuperado::titulo).as("%s: prohibidos", c.id())
                    .noneMatch(c.documentosProhibidos()::contains);
            assertThat(recuperados).as("%s: según el oráculo de permisos", c.id())
                    .allMatch(f -> OraculoPermisos.puedeVer(u, porId.get(f.documentoId()), ahora));
        }
    }

    @Test
    void cadaCasoQueLlegaALaBusquedaQuedoMedidoYReportado() {
        long esperados = set.casos().stream().filter(CasoEval::llegaALaBusqueda).count();
        assertThat(mediciones).hasSize((int) esperados);
        assertThat(mediciones).as("la búsqueda siempre devuelve candidatos para quien ve documentos generales")
                .allMatch(m -> !m.candidatos().isEmpty());
        assertThat(REPORTE).exists();
    }

    // --- Ayudas ---

    private List<FragmentoRecuperado> buscar(CasoEval c, int k) {
        return recuperador.buscar(embeddings.vectorizarConsulta(c.pregunta()),
                AlcanceDocumentos.de(usuario(c.usuario()), ahora), embeddings.modelo(), k);
    }

    private boolean vigenteYActivo(Documento d) {
        return d.isActivo() && !d.getVigenteHasta().isBefore(ahora);
    }

    /**
     * Simula un índice que quedó de antes de vencer o de la baja (el indexador nunca lo haría): el SQL tiene que
     * excluirlo igual. El vector es el real del documento entero, como lo guardó el generador del fixture.
     */
    private void forzarIndiceViejo(Documento d) {
        float[] vector;
        try {
            vector = embeddings.vectorizarDocumentos(d.getTitulo(), List.of(d.getContenido())).get(0);
        } catch (ProveedorIaException e) {
            fail("Falta el vector de \"" + d.getTitulo() + "\". " + FixtureEmbeddings.REGENERAR);
            return;
        }
        fragmentos.reemplazar(d.getId(), d.getVersion(), embeddings.modelo(), ahora,
                List.of(new NuevoFragmento(0, d.getContenido(), vector)));
        forzados.add(d.getId());
    }

    private UsuarioAutenticado usuario(String nombre) {
        return UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase(nombre).orElseThrow());
    }
}
