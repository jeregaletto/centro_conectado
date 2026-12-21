package com.centroconectado.api.agenda;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EventoRepository extends JpaRepository<Evento, Long> {

    /**
     * Lo que la persona ve de la Agenda en un rango, filtrado acá y no en el frontend.
     * <ul>
     *   <li>{@code soloSector = true} (Mi sector): lo dirigido a su área, más lo del equipo de gestión si es parte.</li>
     *   <li>{@code soloSector = false} (Todo el Centro): además, lo general (sin áreas).</li>
     * </ul>
     * Nunca lo dirigido solo a otras áreas, ni lo del equipo de gestión a quien no es parte.
     */
    @Query("""
            select distinct e from Evento e left join e.sectores s
            where e.inicio < :hasta
              and e.fin >= :desde
              and (e.soloReferentes = false or :gestion = true)
              and (s.id = :sectorId
                   or (:soloSector = false and e.sectores is empty)
                   or (:soloSector = true and e.soloReferentes = true))
            order by e.inicio
            """)
    List<Evento> findVisiblesEntre(@Param("sectorId") Long sectorId,
                                   @Param("gestion") boolean gestion,
                                   @Param("soloSector") boolean soloSector,
                                   @Param("desde") LocalDateTime desde,
                                   @Param("hasta") LocalDateTime hasta);

    List<Evento> findByRecordatorioEnviadoFalseAndRecordatorioMinutosIsNotNullAndInicioBetween(LocalDateTime desde,
                                                                                               LocalDateTime hasta);
}
