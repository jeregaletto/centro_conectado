package com.centroconectado.api.biblioteca.ingesta;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Acceso a documento_fragmentos con SQL explícito (JdbcTemplate): el tipo vector de pgvector no tiene
 * mapeo natural en JPA y, sobre todo, la consulta de búsqueda tiene que quedar a la vista, con los permisos
 * dentro del WHERE. El vector viaja como literal de texto con CAST(... AS vector): no hace falta otra librería.
 * Participa de la transacción de JPA en curso (mismo DataSource).
 */
@Repository
public class FragmentoRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public FragmentoRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record NuevoFragmento(int orden, String texto, float[] embedding) {
    }

    /** Reemplaza todos los fragmentos del documento (borrar e insertar, en la transacción del llamador). */
    public void reemplazar(long documentoId, String documentoVersion, String modelo, LocalDateTime creadoEn,
                           List<NuevoFragmento> fragmentos) {
        borrarDeDocumento(documentoId);
        SqlParameterSource[] filas = fragmentos.stream()
                .map(f -> new MapSqlParameterSource()
                        .addValue("documentoId", documentoId)
                        .addValue("orden", f.orden())
                        .addValue("texto", f.texto())
                        .addValue("embedding", literalVector(f.embedding()))
                        .addValue("version", documentoVersion)
                        .addValue("modelo", modelo)
                        .addValue("creadoEn", creadoEn))
                .toArray(SqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO documento_fragmentos
                    (documento_id, orden, texto, embedding, documento_version, modelo_embedding, creado_en)
                VALUES (:documentoId, :orden, :texto, CAST(:embedding AS vector), :version, :modelo, :creadoEn)
                """, filas);
    }

    public int borrarDeDocumento(long documentoId) {
        return jdbc.update("DELETE FROM documento_fragmentos WHERE documento_id = :id", Map.of("id", documentoId));
    }

    public int contarDeDocumento(long documentoId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM documento_fragmentos WHERE documento_id = :id",
                Map.of("id", documentoId), Integer.class);
        return n == null ? 0 : n;
    }

    /** Documentos con fragmentos calculados con otro modelo de embeddings (hay que reindexarlos). */
    public List<Long> documentosConOtroModelo(String modelo) {
        return jdbc.queryForList("""
                SELECT DISTINCT documento_id FROM documento_fragmentos
                WHERE modelo_embedding <> :modelo ORDER BY documento_id
                """, Map.of("modelo", modelo), Long.class);
    }

    /** "[0.1,-0.2,...]": formato de entrada de pgvector. Float.toString no depende del locale (es_AR usa coma). */
    public static String literalVector(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 12).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Float.toString(v[i]));
        }
        return sb.append(']').toString();
    }
}
