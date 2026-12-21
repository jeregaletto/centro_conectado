package com.centroconectado.api.avisos;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AvisoRepository extends JpaRepository<Aviso, Long> {

    @Query("""
            select distinct a from Aviso a left join a.sectores s
            where a.activo = true
              and a.vigenteHasta >= :ahora
              and (a.sectores is empty or s.id = :sectorId)
            order by a.fijado desc, a.publicadoEn desc
            """)
    List<Aviso> findVisibles(@Param("sectorId") Long sectorId, @Param("ahora") LocalDateTime ahora);

    /**
     * Cambios de horario vigentes que empiezan a regir en el rango, con el mismo filtro que la Agenda: con
     * {@code soloSector} solo los dirigidos al área; sin él, también los de todo el Centro. Nunca los de otras áreas.
     */
    @Query("""
            select distinct a from Aviso a left join a.sectores s
            where a.activo = true
              and a.tipo = com.centroconectado.api.avisos.TipoAviso.CAMBIO_HORARIO
              and a.vigenteHasta >= :ahora
              and a.rigeDesde between :desde and :hasta
              and (s.id = :sectorId or (:soloSector = false and a.sectores is empty))
            order by a.rigeDesde, a.publicadoEn
            """)
    List<Aviso> findCambiosDeHorarioQueRigenEntre(@Param("sectorId") Long sectorId,
                                                  @Param("soloSector") boolean soloSector,
                                                  @Param("desde") LocalDate desde,
                                                  @Param("hasta") LocalDate hasta,
                                                  @Param("ahora") LocalDateTime ahora);

    /** Vigentes de cualquier sector (para quien publica para todo el Centro). */
    List<Aviso> findByActivoTrueAndVigenteHastaGreaterThanEqualOrderByPublicadoEnDesc(LocalDateTime ahora);

    /** Vigentes que publicó una persona. */
    List<Aviso> findByActivoTrueAndAutorIdAndVigenteHastaGreaterThanEqualOrderByPublicadoEnDesc(Long autorId,
                                                                                                LocalDateTime ahora);

    List<Aviso> findByActivoTrueAndVigenteHastaBetweenOrderByVigenteHastaAsc(LocalDateTime desde,
                                                                              LocalDateTime hasta);
}
