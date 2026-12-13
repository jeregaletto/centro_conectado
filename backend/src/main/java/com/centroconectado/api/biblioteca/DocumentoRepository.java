package com.centroconectado.api.biblioteca;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface DocumentoRepository extends JpaRepository<Documento, Long> {

    /**
     * Ids de los documentos que puede ver el usuario: el mismo predicado SQL que usa la búsqueda del asistente
     * ({@link AlcanceDocumentos#PREDICADO_SQL}), por eso es una consulta nativa.
     */
    @Query(value = "SELECT d.id FROM documentos d WHERE " + AlcanceDocumentos.PREDICADO_SQL, nativeQuery = true)
    List<Long> findIdsVisibles(@Param("ahora") LocalDateTime ahora, @Param("verTodo") boolean verTodo,
                               @Param("sectorId") Long sectorId);

    /**
     * El url de un documento, solo si el usuario puede verlo (mismo predicado que el listado y el asistente).
     * Vacío tanto si no existe como si no le corresponde: quien llama no puede distinguir los dos casos.
     */
    @Query(value = "SELECT d.url FROM documentos d WHERE d.id = :id AND " + AlcanceDocumentos.PREDICADO_SQL,
            nativeQuery = true)
    Optional<String> findUrlVisible(@Param("id") long id, @Param("ahora") LocalDateTime ahora,
                                    @Param("verTodo") boolean verTodo, @Param("sectorId") Long sectorId);

    /** Carga para mostrar (sector y autor en la misma consulta). No filtra: recibe ids ya autorizados. */
    @Query("""
            select d from Documento d left join fetch d.sector join fetch d.publicadoPor
            where d.id in :ids
            order by d.categoria, d.titulo
            """)
    List<Documento> findConDetalle(@Param("ids") Collection<Long> ids);

    @Query("""
            select d from Documento d left join d.sector s
            where d.activo = true
              and d.vigenteHasta >= :ahora
              and d.categoria = :categoria
              and (s is null or s.id = :sectorId)
            order by d.titulo
            """)
    List<Documento> findVigentesPorCategoriaYSector(@Param("categoria") CategoriaDocumento categoria,
                                                    @Param("sectorId") Long sectorId,
                                                    @Param("ahora") LocalDateTime ahora);

    List<Documento> findByActivoTrueAndVigenteHastaBetweenOrderByVigenteHastaAsc(LocalDateTime desde,
                                                                                  LocalDateTime hasta);

    /** SELECT ... FOR UPDATE: serializa las escrituras del índice de un mismo documento. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Documento d where d.id = :id")
    Optional<Documento> findByIdParaActualizar(@Param("id") Long id);

    /** Documentos visibles, con texto, en alguno de los estados pedidos (para indexar lo pendiente). */
    @Query("""
            select d.id from Documento d
            where d.activo = true and d.vigenteHasta >= :ahora
              and d.contenido is not null and d.indexacionEstado in :estados
            order by d.id
            """)
    List<Long> findIdsParaIndexar(@Param("ahora") LocalDateTime ahora,
                                  @Param("estados") Collection<EstadoIndexacion> estados);
}
