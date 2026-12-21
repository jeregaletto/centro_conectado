package com.centroconectado.api.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.centroconectado.api.agenda.dto.EventoDto;
import com.centroconectado.api.avisos.Aviso;
import com.centroconectado.api.avisos.AvisoRepository;
import com.centroconectado.api.avisos.TipoAviso;
import com.centroconectado.api.notificaciones.NotificacionService;
import com.centroconectado.api.notificaciones.TipoNotificacion;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.AlcancePublicacionService;
import com.centroconectado.api.usuarios.AudienciaService;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.Usuario;
import com.centroconectado.api.usuarios.UsuarioRepository;

/**
 * Filtro de la Agenda sin Spring ni base: qué pide el servicio al repositorio según el alcance y el rol, cómo arma
 * los cambios de horario derivados y a quién avisa de la reunión del equipo de gestión. El SQL real se prueba en
 * {@code AgendaFiltroIT} (PostgreSQL) y {@code AgendaApiTest} (H2).
 */
class AgendaFiltroTest {

    private static final long PROPIA = 1L;
    private static final long OTRA = 2L;
    private static final LocalDate HOY = LocalDate.of(2026, 12, 21);

    private EventoRepository eventos;
    private AvisoRepository avisos;
    private AudienciaService audiencia;
    private NotificacionService notificaciones;
    private AgendaService service;
    private Sector propia;
    private Usuario autor;

    @BeforeEach
    void preparar() {
        eventos = mock(EventoRepository.class);
        avisos = mock(AvisoRepository.class);
        audiencia = mock(AudienciaService.class);
        notificaciones = mock(NotificacionService.class);
        Clock clock = Clock.fixed(HOY.atTime(8, 0).atZone(ZoneId.of("America/Argentina/Buenos_Aires")).toInstant(),
                ZoneId.of("America/Argentina/Buenos_Aires"));
        service = new AgendaService(eventos, avisos, mock(UsuarioRepository.class),
                mock(AlcancePublicacionService.class), audiencia, notificaciones, clock);
        propia = area(PROPIA, "Área propia");
        autor = persona(10L, Rol.DIRECCION, propia);
    }

    // ---------- Quién es el equipo de gestión ----------

    @ParameterizedTest
    @EnumSource(Rol.class)
    void elEquipoDeGestionSonLosReferentesYDireccionSinRolNuevo(Rol rol) {
        assertThat(EquipoDeGestion.incluye(rol)).isEqualTo(rol == Rol.REFERENTE || rol == Rol.DIRECCION);
    }

    @ParameterizedTest
    @EnumSource(Rol.class)
    void unEventoSoloParaReferentesLoVeSoloElEquipoDeGestion(Rol rol) {
        Evento reunion = evento("Reunión de gestión", HOY.atTime(8, 30), Set.of());
        reunion.setSoloReferentes(true);

        assertThat(reunion.esVisiblePara(PROPIA, rol)).isEqualTo(EquipoDeGestion.incluye(rol));
    }

    @Test
    void unEventoDeOtraAreaNoLoVeNadieDeLaMia() {
        Evento deOtra = evento("De otra área", HOY.atTime(10, 0), Set.of(area(OTRA, "Otra área")));
        Evento general = evento("General", HOY.atTime(10, 0), Set.of());

        for (Rol rol : Rol.values()) {
            assertThat(deOtra.esVisiblePara(PROPIA, rol)).as(rol.name()).isFalse();
            assertThat(general.esVisiblePara(PROPIA, rol)).as(rol.name()).isTrue();
        }
    }

    // ---------- Qué le pide el servicio a la base ----------

    @Test
    void porDefectoPideMiSectorYConTodoElCentroPideTambienLoGeneral() {
        UsuarioAutenticado profesional = new UsuarioAutenticado(50L, "prof", Rol.PROFESIONAL, PROPIA);

        service.listar(profesional, HOY, HOY, null);
        verify(eventos).findVisiblesEntre(eq(PROPIA), eq(false), eq(true), any(), any());
        verify(avisos).findCambiosDeHorarioQueRigenEntre(eq(PROPIA), eq(true), eq(HOY), eq(HOY), any());

        service.listar(profesional, HOY, HOY, AlcanceAgenda.CENTRO);
        verify(eventos).findVisiblesEntre(eq(PROPIA), eq(false), eq(false), any(), any());
        verify(avisos).findCambiosDeHorarioQueRigenEntre(eq(PROPIA), eq(false), eq(HOY), eq(HOY), any());
    }

    @Test
    void elReferentePideConLaMarcaDelEquipoDeGestion() {
        UsuarioAutenticado referente = new UsuarioAutenticado(51L, "ref", Rol.REFERENTE, PROPIA);

        service.listar(referente, HOY, HOY, AlcanceAgenda.SECTOR);

        verify(eventos).findVisiblesEntre(eq(PROPIA), eq(true), eq(true), any(), any());
    }

    @Test
    void inicioMuestraLoDeHoyDeTodoElCentro() {
        UsuarioAutenticado profesional = new UsuarioAutenticado(50L, "prof", Rol.PROFESIONAL, PROPIA);

        service.hoy(profesional);

        verify(eventos).findVisiblesEntre(eq(PROPIA), eq(false), eq(false), eq(HOY.atStartOfDay()),
                eq(HOY.plusDays(1).atStartOfDay()));
    }

    // ---------- Cambios de horario derivados del aviso ----------

    @Test
    void elCambioDeHorarioApareceElDiaQueRigeDeSoloLecturaYEnlazadoAlAviso() {
        Evento reunion = evento("Reunión", HOY.atTime(14, 0), Set.of(propia));
        ReflectionTestUtils.setField(reunion, "id", 7L);
        Aviso cambio = new Aviso("Nuevo horario de la mañana", "Desde hoy el primer turno es a las 7:30.",
                TipoAviso.CAMBIO_HORARIO, false, true, autor, HOY.minusDays(2).atStartOfDay(), HOY.plusDays(10).atStartOfDay());
        ReflectionTestUtils.setField(cambio, "id", 33L);
        cambio.setRigeDesde(HOY);
        cambio.reemplazarSectores(Set.of(propia));
        when(eventos.findVisiblesEntre(any(), anyBoolean(), anyBoolean(), any(), any())).thenReturn(List.of(reunion));
        when(avisos.findCambiosDeHorarioQueRigenEntre(any(), anyBoolean(), any(), any(), any())).thenReturn(List.of(cambio));

        List<EventoDto> agenda = service.listar(new UsuarioAutenticado(50L, "prof", Rol.PROFESIONAL, PROPIA), HOY, HOY,
                AlcanceAgenda.SECTOR);

        assertThat(agenda).extracting(EventoDto::origen).containsExactly(OrigenAgenda.CAMBIO_HORARIO, OrigenAgenda.EVENTO);
        EventoDto derivado = agenda.get(0);
        assertThat(derivado.id()).isNull();
        assertThat(derivado.tipo()).isNull();
        assertThat(derivado.avisoId()).isEqualTo(33L);
        assertThat(derivado.enlace()).isEqualTo("/inicio?aviso=33");
        assertThat(derivado.soloLectura()).isTrue();
        assertThat(derivado.todoElDia()).isTrue();
        assertThat(derivado.titulo()).isEqualTo(cambio.getTitulo());
        assertThat(derivado.inicio()).isEqualTo(HOY.atStartOfDay());
        assertThat(derivado.sectores()).containsExactly("Área propia");
        EventoDto evento = agenda.get(1);
        assertThat(evento.id()).isEqualTo(7L);
        assertThat(evento.soloLectura()).isFalse();
    }

    // ---------- Recordatorio de la reunión del equipo de gestión ----------

    @Test
    @SuppressWarnings("unchecked")
    void elRecordatorioDeLaReunionDeGestionSoloLlegaAlEquipoDeGestion() {
        Evento reunion = evento("Reunión del equipo de gestión", HOY.atTime(8, 20), Set.of());
        reunion.setSoloReferentes(true);
        reunion.setRecordatorioMinutos(30);
        Usuario referente = persona(1L, Rol.REFERENTE, propia);
        Usuario direccion = persona(2L, Rol.DIRECCION, propia);
        Usuario profesional = persona(3L, Rol.PROFESIONAL, propia);
        Usuario calidad = persona(4L, Rol.COMUNICACION, propia);
        when(eventos.findByRecordatorioEnviadoFalseAndRecordatorioMinutosIsNotNullAndInicioBetween(any(), any()))
                .thenReturn(List.of(reunion));
        when(audiencia.destinatarios(any())).thenReturn(List.of(referente, direccion, profesional, calidad));

        assertThat(service.procesarRecordatorios()).isEqualTo(1);

        ArgumentCaptor<Collection<Usuario>> destinatarios = ArgumentCaptor.forClass(Collection.class);
        verify(notificaciones).notificar(destinatarios.capture(), eq(TipoNotificacion.RECORDATORIO_EVENTO), any(),
                any(), any());
        assertThat(destinatarios.getValue()).containsExactlyInAnyOrder(referente, direccion);
    }

    private Evento evento(String titulo, LocalDateTime inicio, Set<Sector> sectores) {
        Evento e = new Evento(titulo, null, TipoEvento.REUNION, null, inicio, inicio.plusHours(1), null, autor,
                inicio.minusDays(1));
        e.reemplazarSectores(sectores);
        return e;
    }

    private static Usuario persona(long id, Rol rol, Sector sector) {
        Usuario u = new Usuario("u" + id, "hash", "Persona", "De prueba " + id, "Puesto", rol, sector,
                LocalDateTime.of(2026, 1, 1, 0, 0));
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    private static Sector area(long id, String nombre) {
        Sector s = new Sector("AREA_" + id, nombre, null);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }
}
