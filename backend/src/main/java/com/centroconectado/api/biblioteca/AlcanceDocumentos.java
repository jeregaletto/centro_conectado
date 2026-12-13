package com.centroconectado.api.biblioteca;

import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import com.centroconectado.api.security.UsuarioAutenticado;

/**
 * Qué documentos puede ver un usuario en un momento dado. Es el único predicado de permisos de la biblioteca y
 * existe como texto SQL ({@link #PREDICADO_SQL}) para que el listado y la búsqueda del asistente usen exactamente
 * el mismo, dentro del WHERE: nada se filtra después en Java ni se le delega al modelo.
 * <p>
 * Se arma solo con {@link #de(UsuarioAutenticado, LocalDateTime)}, desde el usuario autenticado (claims del JWT):
 * ningún dato del request decide el alcance.
 */
public record AlcanceDocumentos(LocalDateTime ahora, boolean verTodo, Long sectorId) {

    /**
     * Activo, vigente y, salvo para Dirección y Calidad, general o del sector del usuario. Necesita la tabla
     * documentos con alias {@code d} y los parámetros {@code :ahora}, {@code :verTodo} y {@code :sectorId}.
     * Los CAST le dan tipo a los parámetros (PostgreSQL no lo infiere de un nulo) y funcionan igual en H2.
     */
    public static final String PREDICADO_SQL = "d.activo = TRUE AND d.vigente_hasta >= :ahora"
            + " AND (CAST(:verTodo AS BOOLEAN) OR d.sector_id IS NULL OR d.sector_id = CAST(:sectorId AS BIGINT))";

    public AlcanceDocumentos {
        Objects.requireNonNull(ahora, "ahora");
    }

    public static AlcanceDocumentos de(UsuarioAutenticado usuario, LocalDateTime ahora) {
        return new AlcanceDocumentos(ahora, usuario.esGestorGeneral(), usuario.sectorId());
    }

    /** Los parámetros del predicado, para NamedParameterJdbcTemplate. */
    public MapSqlParameterSource parametros() {
        return new MapSqlParameterSource()
                .addValue("ahora", ahora)
                .addValue("verTodo", verTodo)
                .addValue("sectorId", sectorId);
    }
}
