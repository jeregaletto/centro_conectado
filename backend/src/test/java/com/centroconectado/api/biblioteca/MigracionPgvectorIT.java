package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.centroconectado.api.soporte.AsistenteConPgvector;

/**
 * La V3 corre en PostgreSQL real con pgvector, V1 y V2 siguen siendo las mismas y la V4 (áreas), la V5 (código de
 * acceso por área), la V6 (facultades de publicación) y la V7 (agenda y equipo) van después.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
class MigracionPgvectorIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void flywayAplicoV1V2LaV3DePostgresqlYDespuesDeLaV4ALaV7() {
        List<String> scripts = jdbc.queryForList(
                "SELECT script FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        assertThat(scripts).containsExactly(
                "V1__esquema_inicial.sql",
                "V2__links_notificaciones_y_tokens_revocados.sql",
                "V3__asistente_biblioteca.sql",
                "V4__areas_del_centro.sql",
                "V5__codigo_acceso_area.sql",
                "V6__facultades_publicacion.sql",
                "V7__agenda_y_equipo.sql");
    }

    @Test
    void laExtensionVectorEstaInstaladaYElEmbeddingEsDe768() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_extension WHERE extname = 'vector'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT format_type(atttypid, atttypmod) FROM pg_attribute
                WHERE attrelid = 'documento_fragmentos'::regclass AND attname = 'embedding'
                """, String.class)).isEqualTo("vector(768)");
    }

    @Test
    void losFragmentosNoTienenColumnasDePermisos() {
        List<String> columnas = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_name = 'documento_fragmentos' ORDER BY ordinal_position
                """, String.class);
        assertThat(columnas).containsExactly("id", "documento_id", "orden", "texto", "embedding",
                "documento_version", "modelo_embedding", "creado_en");
    }
}
