package com.centroconectado.api.biblioteca.asistente;

import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.centroconectado.api.biblioteca.AlcanceDocumentos;
import com.centroconectado.api.biblioteca.ArchivosBiblioteca;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository;

/**
 * Búsqueda semántica con los permisos dentro de la misma consulta. Los fragmentos no guardan sector ni vigencia:
 * se resuelven con un JOIN a documentos en cada búsqueda, así que mover un documento de sector, darlo de baja o
 * que se venza se nota en la búsqueda siguiente, sin reindexar ni purgar nada.
 * <p>
 * Búsqueda exacta (sin índice HNSW ni IVFFlat): con decenas de documentos recorre todo en milisegundos y no
 * pierde resultados. Con miles convendría un índice HNSW, que es aproximado.
 */
@Repository
public class RecuperadorFragmentos {

    /**
     * Además del predicado de permisos, solo fragmentos del modelo de embeddings actual (otro modelo es otro
     * espacio vectorial) y de la versión vigente del documento (nunca citar una versión vieja).
     */
    static final String SQL = "SELECT f.id, f.documento_id, d.titulo, d.version, d.url, f.orden, f.texto,"
            + " 1 - (f.embedding <=> CAST(:consulta AS vector)) AS similitud"
            + " FROM documento_fragmentos f JOIN documentos d ON d.id = f.documento_id"
            + " WHERE " + AlcanceDocumentos.PREDICADO_SQL
            + " AND f.modelo_embedding = :modelo"
            + " AND f.documento_version IS NOT DISTINCT FROM d.version"
            + " ORDER BY f.embedding <=> CAST(:consulta AS vector), f.id"
            + " LIMIT :k";

    private final NamedParameterJdbcTemplate jdbc;

    public RecuperadorFragmentos(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Los k fragmentos visibles más parecidos a la consulta, del más parecido al menos parecido. */
    public List<FragmentoRecuperado> buscar(float[] consulta, AlcanceDocumentos alcance, String modelo, int k) {
        MapSqlParameterSource parametros = alcance.parametros()
                .addValue("consulta", FragmentoRepository.literalVector(consulta))
                .addValue("modelo", modelo)
                .addValue("k", k);
        return jdbc.query(SQL, parametros, (rs, i) -> new FragmentoRecuperado(
                rs.getLong("id"),
                rs.getLong("documento_id"),
                rs.getString("titulo"),
                rs.getString("version"),
                rs.getInt("orden"),
                rs.getString("texto"),
                rs.getDouble("similitud"),
                ArchivosBiblioteca.tienePdf(rs.getString("url"))));
    }
}
