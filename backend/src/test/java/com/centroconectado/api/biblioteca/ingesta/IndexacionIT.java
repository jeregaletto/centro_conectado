package com.centroconectado.api.biblioteca.ingesta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.centroconectado.api.biblioteca.BibliotecaService;
import com.centroconectado.api.biblioteca.CategoriaDocumento;
import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.biblioteca.DocumentoRepository;
import com.centroconectado.api.biblioteca.EstadoIndexacion;
import com.centroconectado.api.biblioteca.dto.GuardarDocumentoRequest;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.soporte.CanariosDemo;
import com.centroconectado.api.soporte.EmbeddingsDePrueba;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * Ciclo de vida del índice contra PostgreSQL + pgvector reales, con embeddings falsos.
 * La indexación posterior al commit corre en el mismo hilo (indexacion-sincronica en el perfil test):
 * cuando vuelve el método del servicio, el listener AFTER_COMMIT ya terminó.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
class IndexacionIT {

    private static final String TEXTO_A = "Protocolo de prueba. Ante una falta de insumos avisar a Maestranza al interno 501.";
    private static final String TEXTO_B = "Versión nueva. Las heladeras de vacunas se controlan dos veces por día.";

    @Autowired private BibliotecaService biblioteca;
    @Autowired private IndexadorDocumentos indexador;
    @Autowired private FragmentoRepository fragmentos;
    @Autowired private DocumentoRepository documentos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SectorRepository sectores;
    @Autowired private EmbeddingsDePrueba embeddings;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transacciones;

    @AfterEach
    void restablecerProveedor() {
        embeddings.restablecer();
    }

    @Test
    void indexaLosPendientesDelSeedYNoGastaLlamadasEnVencidosNiInactivos() {
        indexador.indexarPendientes();

        for (String titulo : List.of("Reglamento interno básico", "Protocolo de higiene de manos",
                "Plan de evacuación ante incendio", "Protocolo de cobertura de ausencias en turno noche",
                "Protocolo de pase de guardia", "Préstamo de equipos de rehabilitación",
                "Circuito de admisión y turnos", "Protocolo de residuos patogénicos")) {
            Documento d = porTitulo(titulo);
            assertThat(d.getIndexacionEstado()).as(titulo).isEqualTo(EstadoIndexacion.INDEXADO);
            assertThat(fragmentos.contarDeDocumento(d.getId())).as(titulo).isPositive();
            assertThat(jdbc.queryForList("""
                    SELECT DISTINCT documento_version || '|' || modelo_embedding || '|' || vector_dims(embedding)
                    FROM documento_fragmentos WHERE documento_id = ?""", String.class, d.getId()))
                    .containsExactly(d.getVersion() + "|" + EmbeddingsDePrueba.MODELO + "|768");
        }
        for (String titulo : List.of("Guardia de fin de semana 2025", "Manual del sistema de turnos anterior")) {
            Documento d = porTitulo(titulo);
            assertThat(d.getIndexacionEstado()).as(titulo).isEqualTo(EstadoIndexacion.PENDIENTE);
            assertThat(fragmentos.contarDeDocumento(d.getId())).as(titulo).isZero();
        }
        assertThat(fragmentosQueContienen(CanariosDemo.VENCIDO)).isZero();
        assertThat(fragmentosQueContienen(CanariosDemo.INACTIVO)).isZero();
        // Lo que no tiene texto no se indexa.
        assertThat(porTitulo("Misión, visión y valores").getIndexacionEstado()).isEqualTo(EstadoIndexacion.SIN_CONTENIDO);
    }

    @Test
    void alCambiarElTextoSeReemplazanLosFragmentosDespuesDelCommit() {
        long id = crearDocumento("Heladeras", null, "1.0");

        assertThat(biblioteca.guardarContenido(id, TEXTO_A).estado()).isEqualTo(EstadoIndexacion.PENDIENTE);
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.INDEXADO);
        assertThat(textosDe(id)).anySatisfy(t -> assertThat(t).contains("interno 501"));

        biblioteca.guardarContenido(id, TEXTO_B);
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.INDEXADO);
        assertThat(textosDe(id)).allSatisfy(t -> assertThat(t).doesNotContain("interno 501"))
                .anySatisfy(t -> assertThat(t).contains("heladeras de vacunas"));
    }

    @Test
    void guardarElMismoTextoNoReindexa() {
        long id = crearDocumento("Sin cambios", null, "1.0");
        biblioteca.guardarContenido(id, TEXTO_A);
        int llamadas = embeddings.llamadas();

        biblioteca.guardarContenido(id, "  " + TEXTO_A + "  ");

        assertThat(embeddings.llamadas()).isEqualTo(llamadas);
    }

    @Test
    void siLaTransaccionSeDeshaceNoSeIndexaNada() {
        long id = crearDocumento("Rollback", null, "1.0");
        int llamadas = embeddings.llamadas();

        new TransactionTemplate(transacciones).executeWithoutResult(estado -> {
            biblioteca.guardarContenido(id, TEXTO_A);
            estado.setRollbackOnly();
        });

        assertThat(embeddings.llamadas()).isEqualTo(llamadas);
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.SIN_CONTENIDO);
        assertThat(documentos.findById(id).orElseThrow().getContenido()).isNull();
    }

    @Test
    void cambiarSectorCategoriaOVigenciaNoReindexaPorqueLosPermisosNoEstanEnElIndice() {
        long id = crearDocumento("Cambia de sector", null, "1.0");
        biblioteca.guardarContenido(id, TEXTO_A);
        List<Long> antes = idsDeFragmentos(id);
        int llamadas = embeddings.llamadas();

        Long kinesiologia = sectores.findByCodigo("TRAUMATOLOGIA").orElseThrow().getId();
        biblioteca.actualizar(id, new GuardarDocumentoRequest("Cambia de sector", "otra descripción",
                CategoriaDocumento.REGLAMENTO, "/docs/prueba.pdf", kinesiologia, "1.0", null));

        assertThat(idsDeFragmentos(id)).isEqualTo(antes);
        assertThat(embeddings.llamadas()).isEqualTo(llamadas);
    }

    @Test
    void cambiarTituloOVersionReindexaYLaCitaLlevaLaVersionNueva() {
        long id = crearDocumento("Versionado", null, "1.0");
        biblioteca.guardarContenido(id, TEXTO_A);

        biblioteca.actualizar(id, new GuardarDocumentoRequest("Versionado", null, CategoriaDocumento.PROTOCOLO,
                "/docs/prueba.pdf", null, "2.0", null));

        assertThat(estado(id)).isEqualTo(EstadoIndexacion.INDEXADO);
        assertThat(jdbc.queryForList("SELECT DISTINCT documento_version FROM documento_fragmentos WHERE documento_id = ?",
                String.class, id)).containsExactly("2.0");
    }

    @Test
    void darDeBajaBorraLosFragmentosYRenovarLosVuelveACrear() {
        long id = crearDocumento("Baja y renovación", null, "1.0");
        biblioteca.guardarContenido(id, TEXTO_A);

        biblioteca.eliminar(id);
        assertThat(fragmentos.contarDeDocumento(id)).isZero();
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.PENDIENTE);

        biblioteca.renovar(id, null);
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.INDEXADO);
        assertThat(fragmentos.contarDeDocumento(id)).isPositive();
    }

    @Test
    void siGeminiFallaQuedaEnErrorSinFragmentosYReindexarLoRecupera() {
        long id = crearDocumento("Cuota agotada", null, "1.0");
        embeddings.fallarCon(new ProveedorIaException(Motivo.LIMITE_CUOTA, 429, 4));

        biblioteca.guardarContenido(id, TEXTO_A);
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.ERROR);
        assertThat(fragmentos.contarDeDocumento(id)).isZero();

        embeddings.restablecer();
        assertThat(biblioteca.reindexar(id).estado()).isEqualTo(EstadoIndexacion.INDEXADO);
        assertThat(fragmentos.contarDeDocumento(id)).isPositive();
    }

    @Test
    void siElDocumentoCambiaMientrasSeCalculanLosEmbeddingsNoSeEscribeTextoViejo() {
        long id = crearDocumento("Edición concurrente", null, "1.0");
        jdbc.update("UPDATE documentos SET contenido = ?, indexacion_estado = 'PENDIENTE' WHERE id = ?", TEXTO_A, id);
        embeddings.alVectorizar(() -> jdbc.update("UPDATE documentos SET contenido = ? WHERE id = ?", TEXTO_B, id));

        assertThat(indexador.indexar(id)).isEqualTo(IndexadorDocumentos.Resultado.DESCARTADO);

        assertThat(fragmentos.contarDeDocumento(id)).isZero();
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.PENDIENTE);
    }

    @Test
    void cambiarDeModeloDeEmbeddingsDejaLosDocumentosPendientesYSeReindexanConElActual() {
        long id = crearDocumento("Modelo viejo", null, "1.0");
        jdbc.update("UPDATE documentos SET contenido = ?, indexacion_estado = 'INDEXADO' WHERE id = ?", TEXTO_A, id);
        new TransactionTemplate(transacciones).executeWithoutResult(s -> fragmentos.reemplazar(id, "1.0",
                "modelo-anterior", java.time.LocalDateTime.now(), List.of(
                        new FragmentoRepository.NuevoFragmento(0, TEXTO_A, EmbeddingsDePrueba.vectorizar(TEXTO_A)))));

        assertThat(indexador.marcarDesactualizadosPorModelo()).isPositive();
        assertThat(estado(id)).isEqualTo(EstadoIndexacion.PENDIENTE);
        assertThat(fragmentos.contarDeDocumento(id)).isZero();

        assertThat(indexador.indexar(id)).isEqualTo(IndexadorDocumentos.Resultado.INDEXADO);
        assertThat(jdbc.queryForList("SELECT DISTINCT modelo_embedding FROM documento_fragmentos WHERE documento_id = ?",
                String.class, id)).containsExactly(EmbeddingsDePrueba.MODELO);
    }

    @Test
    void reindexarExigeTextoYDocumentoVisible() {
        long sinTexto = crearDocumento("Sin texto", null, "1.0");
        assertThatThrownBy(() -> biblioteca.reindexar(sinTexto)).isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("no tiene texto");

        long dadoDeBaja = crearDocumento("Dado de baja", null, "1.0");
        biblioteca.guardarContenido(dadoDeBaja, TEXTO_A);
        biblioteca.eliminar(dadoDeBaja);
        assertThatThrownBy(() -> biblioteca.reindexar(dadoDeBaja)).isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("renovalo");
    }

    // --- Ayudas ---

    private long crearDocumento(String titulo, Long sectorId, String version) {
        UsuarioAutenticado comunicacion = UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase("comunicacion").orElseThrow());
        return biblioteca.crear(new GuardarDocumentoRequest(titulo, null,
                CategoriaDocumento.PROTOCOLO, "/docs/prueba.pdf", sectorId, version, null), comunicacion).id();
    }

    private Documento porTitulo(String titulo) {
        return documentos.findAll().stream().filter(d -> d.getTitulo().equals(titulo)).findFirst().orElseThrow();
    }

    private EstadoIndexacion estado(long id) {
        return documentos.findById(id).orElseThrow().getIndexacionEstado();
    }

    private List<String> textosDe(long id) {
        return jdbc.queryForList("SELECT texto FROM documento_fragmentos WHERE documento_id = ? ORDER BY orden",
                String.class, id);
    }

    private List<Long> idsDeFragmentos(long id) {
        return jdbc.queryForList("SELECT id FROM documento_fragmentos WHERE documento_id = ? ORDER BY id", Long.class, id);
    }

    private int fragmentosQueContienen(String texto) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM documento_fragmentos WHERE texto LIKE ?", Integer.class,
                "%" + texto + "%");
        return n == null ? 0 : n;
    }
}
