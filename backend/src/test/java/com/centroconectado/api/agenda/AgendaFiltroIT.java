package com.centroconectado.api.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.agenda.dto.EventoDto;
import com.centroconectado.api.avisos.Aviso;
import com.centroconectado.api.avisos.AvisoRepository;
import com.centroconectado.api.avisos.TipoAviso;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Usuario;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * El filtro de la Agenda contra PostgreSQL real: para cada persona del seed y cada alcance, lo que devuelve la base
 * es exactamente lo que dice la regla escrita a mano (el oráculo). En especial, nada dirigido solo a otras áreas y
 * nada del equipo de gestión para quien no es parte. Mismo contexto que los otros IT (se reutiliza el contenedor).
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
@Transactional
class AgendaFiltroIT {

    @Autowired private AgendaService agenda;
    @Autowired private EventoRepository eventos;
    @Autowired private AvisoRepository avisos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private Clock clock;

    @Test
    void cadaPersonaVeExactamenteLoQueDiceLaReglaEnLosDosAlcances() {
        LocalDate desde = LocalDate.now(clock).minusDays(1);
        LocalDate hasta = desde.plusDays(60);
        List<Usuario> personas = usuarios.findByActivoTrue();
        assertThat(personas).hasSizeGreaterThan(5);

        for (Usuario p : personas) {
            UsuarioAutenticado u = UsuarioAutenticado.de(p);
            for (AlcanceAgenda alcance : AlcanceAgenda.values()) {
                List<EventoDto> entradas = agenda.listar(u, desde, hasta, alcance);
                String caso = p.getUsuario() + " / " + alcance;

                Set<Long> eventosDevueltos = entradas.stream().filter(e -> e.origen() == OrigenAgenda.EVENTO)
                        .map(EventoDto::id).collect(Collectors.toSet());
                assertThat(eventosDevueltos).as(caso + ": eventos").isEqualTo(eventosEsperados(u, alcance, desde, hasta));

                Set<Long> avisosDevueltos = entradas.stream().filter(e -> e.origen() == OrigenAgenda.CAMBIO_HORARIO)
                        .map(EventoDto::avisoId).collect(Collectors.toSet());
                assertThat(avisosDevueltos).as(caso + ": cambios de horario")
                        .isEqualTo(cambiosEsperados(u, alcance, desde, hasta));

                assertThat(entradas).as(caso + ": ordenada").isSortedAccordingTo(
                        (a, b) -> a.inicio().compareTo(b.inicio()));
            }
        }
    }

    @Test
    void elSeedTieneCasosDeCadaTipoParaQueLaPruebaDigaAlgo() {
        List<Evento> todos = eventos.findAll();
        assertThat(todos).anyMatch(Evento::isSoloReferentes);
        assertThat(todos).anyMatch(e -> e.getTipo() == TipoEvento.ATENEO);
        assertThat(todos).anyMatch(e -> e.getSectores().isEmpty() && !e.isSoloReferentes());
        assertThat(todos).anyMatch(e -> !e.getSectores().isEmpty());
        assertThat(avisos.findAll()).filteredOn(a -> a.getRigeDesde() != null)
                .anyMatch(a -> a.getSectores().isEmpty())
                .anyMatch(a -> !a.getSectores().isEmpty());
    }

    /** La regla, escrita a mano sobre las entidades. */
    private Set<Long> eventosEsperados(UsuarioAutenticado u, AlcanceAgenda alcance, LocalDate desde, LocalDate hasta) {
        LocalDateTime inicioRango = desde.atStartOfDay();
        LocalDateTime finRango = hasta.plusDays(1).atStartOfDay();
        boolean gestion = u.rol() == Rol.REFERENTE
                || u.rol() == Rol.DIRECCION;
        Set<Long> ids = new HashSet<>();
        for (Evento e : eventos.findAll()) {
            boolean enRango = e.getInicio().isBefore(finRango) && !e.getFin().isBefore(inicioRango);
            boolean miArea = e.getSectores().stream().anyMatch(s -> s.getId().equals(u.sectorId()));
            boolean general = e.getSectores().isEmpty();
            boolean permitido = !e.isSoloReferentes() || gestion;
            boolean dirigido = alcance == AlcanceAgenda.SECTOR
                    ? miArea || e.isSoloReferentes()
                    : miArea || general;
            if (enRango && permitido && dirigido) {
                ids.add(e.getId());
            }
        }
        return ids;
    }

    private Set<Long> cambiosEsperados(UsuarioAutenticado u, AlcanceAgenda alcance, LocalDate desde, LocalDate hasta) {
        LocalDateTime ahora = LocalDateTime.now(clock);
        Set<Long> ids = new HashSet<>();
        for (Aviso a : avisos.findAll()) {
            boolean vigente = a.isActivo() && !a.getVigenteHasta().isBefore(ahora);
            boolean rigeEnRango = a.getRigeDesde() != null && !a.getRigeDesde().isBefore(desde)
                    && !a.getRigeDesde().isAfter(hasta);
            boolean miArea = a.getSectores().stream().anyMatch(s -> s.getId().equals(u.sectorId()));
            boolean dirigido = miArea || (alcance == AlcanceAgenda.CENTRO && a.getSectores().isEmpty());
            if (a.getTipo() == TipoAviso.CAMBIO_HORARIO && vigente && rigeEnRango && dirigido) {
                ids.add(a.getId());
            }
        }
        return ids;
    }
}
