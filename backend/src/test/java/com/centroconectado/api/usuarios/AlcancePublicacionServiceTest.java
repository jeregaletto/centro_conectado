package com.centroconectado.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.centroconectado.api.common.exception.CampoInvalidoException;
import com.centroconectado.api.common.exception.PublicacionNoPermitidaException;
import com.centroconectado.api.security.UsuarioAutenticado;

/**
 * Quién publica qué: la matriz completa de rol × facultad × tipo × destino, sin Spring ni base. Lo esperado se
 * escribe acá a partir del pedido (no se copia de ReglasPublicacion), así un cambio en la regla rompe la matriz.
 */
class AlcancePublicacionServiceTest {

    private static final long PROPIA = 1L;
    private static final long OTRA = 2L;
    private static final long USUARIO = 50L;

    /** La facultad que habilita cada tipo, según el pedido. Eventos, reuniones y ateneos van con las novedades. */
    private static final Map<TipoPublicacion, FacultadPublicacion> FACULTAD_DEL_TIPO = Map.of(
            TipoPublicacion.CAMBIO_HORARIO, FacultadPublicacion.PUBLICA_CAMBIOS_HORARIO,
            TipoPublicacion.NOVEDAD, FacultadPublicacion.PUBLICA_NOVEDADES_Y_PROTOCOLOS,
            TipoPublicacion.EVENTO, FacultadPublicacion.PUBLICA_NOVEDADES_Y_PROTOCOLOS,
            TipoPublicacion.REUNION, FacultadPublicacion.PUBLICA_NOVEDADES_Y_PROTOCOLOS,
            TipoPublicacion.ATENEO, FacultadPublicacion.PUBLICA_NOVEDADES_Y_PROTOCOLOS,
            TipoPublicacion.CAPACITACION, FacultadPublicacion.PUBLICA_CAPACITACIONES,
            TipoPublicacion.URGENTE, FacultadPublicacion.PUBLICA_URGENTES);

    /** Lo que publica un referente sin facultad, solo para su área. Nunca cambios de horario ni capacitaciones. */
    private static final Set<TipoPublicacion> DEL_REFERENTE = EnumSet.of(
            TipoPublicacion.NOVEDAD, TipoPublicacion.URGENTE, TipoPublicacion.EVENTO, TipoPublicacion.REUNION,
            TipoPublicacion.ATENEO);

    enum Destino { TODO_EL_CENTRO, SU_AREA, OTRA_AREA, AMBAS }

    enum Resultado { PUBLICA, CAMPO_INVALIDO_400, PROHIBIDO_403 }

    private final FacultadService facultadService = mock(FacultadService.class);
    private AlcancePublicacionService service;

    @BeforeEach
    void preparar() {
        Map<Long, Sector> areas = Map.of(PROPIA, area(PROPIA, "Área propia"), OTRA, area(OTRA, "Otra área"));
        SectorRepository sectores = mock(SectorRepository.class);
        when(sectores.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(areas.get(i.<Long>getArgument(0))));
        when(sectores.findAllById(anyIterable())).thenAnswer(i -> {
            Iterable<Long> ids = i.getArgument(0);
            return StreamSupport.stream(ids.spliterator(), false).map(areas::get).filter(a -> a != null).toList();
        });
        service = new AlcancePublicacionService(sectores, facultadService);
    }

    // ---------- La matriz ----------

    static Stream<Arguments> matriz() {
        List<Arguments> casos = new ArrayList<>();
        List<FacultadPublicacion> facultades = new ArrayList<>();
        facultades.add(null);
        facultades.addAll(List.of(FacultadPublicacion.values()));
        for (Rol rol : Rol.values()) {
            for (FacultadPublicacion facultad : facultades) {
                for (TipoPublicacion tipo : TipoPublicacion.values()) {
                    for (Destino destino : Destino.values()) {
                        casos.add(Arguments.of(rol, facultad, tipo, destino, esperado(rol, facultad, tipo, destino)));
                    }
                }
            }
        }
        return casos.stream();
    }

    /** La regla del pedido, escrita como se lee. */
    private static Resultado esperado(Rol rol, FacultadPublicacion facultad, TipoPublicacion tipo, Destino destino) {
        // Dirección (y Subgerencia, que lleva el rol DIRECCION): todo, a todo el Centro.
        if (rol == Rol.DIRECCION) {
            return Resultado.PUBLICA;
        }
        // Con la facultad de ese tipo: a cualquier destino.
        if (facultad != null && FACULTAD_DEL_TIPO.get(tipo) == facultad) {
            return Resultado.PUBLICA;
        }
        // Referente sin facultad: novedades, urgentes, eventos y reuniones, solo para su área.
        if (rol == Rol.REFERENTE && DEL_REFERENTE.contains(tipo)) {
            return destino == Destino.TODO_EL_CENTRO || destino == Destino.SU_AREA
                    ? Resultado.PUBLICA
                    : Resultado.CAMPO_INVALIDO_400;
        }
        // Calidad, profesional, administrativo y maestranza sin facultad: no publican.
        return Resultado.PROHIBIDO_403;
    }

    @ParameterizedTest(name = "{0} con {1}: {2} a {3} → {4}")
    @MethodSource("matriz")
    void matrizRolFacultadTipoDestino(Rol rol, FacultadPublicacion facultad, TipoPublicacion tipo, Destino destino,
                                      Resultado esperado) {
        when(facultadService.de(USUARIO)).thenReturn(facultad == null
                ? EnumSet.noneOf(FacultadPublicacion.class)
                : EnumSet.of(facultad));
        UsuarioAutenticado actor = new UsuarioAutenticado(USUARIO, "persona", rol, PROPIA);

        switch (esperado) {
            case PUBLICA -> {
                Set<Sector> sectores = service.resolver(tipo, ids(destino), actor);
                assertThat(sectores).extracting(Sector::getId).containsExactlyInAnyOrderElementsOf(
                        destinoResuelto(rol, facultad, tipo, destino));
            }
            case CAMPO_INVALIDO_400 -> assertThatThrownBy(() -> service.resolver(tipo, ids(destino), actor))
                    .isInstanceOf(CampoInvalidoException.class);
            case PROHIBIDO_403 -> assertThatThrownBy(() -> service.resolver(tipo, ids(destino), actor))
                    .isInstanceOf(PublicacionNoPermitidaException.class)
                    .hasMessageContaining(tipo.getEtiqueta())
                    .hasMessageContaining(FACULTAD_DEL_TIPO.get(tipo).getEtiqueta());
        }
        // Lo que ve el frontend (opciones) dice lo mismo que el servicio.
        assertThat(service.opciones(actor).containsKey(tipo)).isEqualTo(esperado != Resultado.PROHIBIDO_403);
    }

    /** Lista vacía es «todo el Centro» salvo para quien solo llega a su área: ahí es su área. */
    private static List<Long> destinoResuelto(Rol rol, FacultadPublicacion facultad, TipoPublicacion tipo,
                                              Destino destino) {
        boolean soloSuArea = rol == Rol.REFERENTE && FACULTAD_DEL_TIPO.get(tipo) != facultad;
        return switch (destino) {
            case TODO_EL_CENTRO -> soloSuArea ? List.of(PROPIA) : List.of();
            case SU_AREA -> List.of(PROPIA);
            case OTRA_AREA -> List.of(OTRA);
            case AMBAS -> List.of(PROPIA, OTRA);
        };
    }

    private static List<Long> ids(Destino destino) {
        return switch (destino) {
            case TODO_EL_CENTRO -> List.of();
            case SU_AREA -> List.of(PROPIA);
            case OTRA_AREA -> List.of(OTRA);
            case AMBAS -> List.of(PROPIA, OTRA);
        };
    }

    // ---------- Moderación (MODERAR_AVISOS) ----------

    @ParameterizedTest(name = "{0}")
    @EnumSource(Rol.class)
    void moderarAvisosLoTienenSoloDireccionYCalidadYNoHabilitaAPublicar(Rol rol) {
        boolean modera = rol.getPermisos().contains(Permiso.MODERAR_AVISOS);
        assertThat(modera).isEqualTo(rol == Rol.DIRECCION || rol == Rol.COMUNICACION);

        // Moderar no es publicar: sin facultades, Calidad no publica nada aunque modere.
        when(facultadService.de(USUARIO)).thenReturn(EnumSet.noneOf(FacultadPublicacion.class));
        UsuarioAutenticado actor = new UsuarioAutenticado(USUARIO, "persona", rol, PROPIA);
        boolean publicaSinFacultades = rol == Rol.DIRECCION || rol == Rol.REFERENTE;
        assertThat(service.puedePublicarAlgo(actor)).isEqualTo(publicaSinFacultades);
    }

    // ---------- Casos con nombre (los del pedido) ----------

    @Test
    void administracionConLaFacultadPublicaCambiosDeHorarioATodoElCentroYNadaMas() {
        when(facultadService.de(USUARIO)).thenReturn(EnumSet.of(FacultadPublicacion.PUBLICA_CAMBIOS_HORARIO));
        UsuarioAutenticado admin = new UsuarioAutenticado(USUARIO, "administracion", Rol.ADMINISTRATIVO, PROPIA);

        assertThat(service.resolver(TipoPublicacion.CAMBIO_HORARIO, List.of(), admin)).isEmpty();
        assertThat(service.opciones(admin)).containsExactly(
                Map.entry(TipoPublicacion.CAMBIO_HORARIO, AlcancePublicacion.CENTRO));
        assertThatThrownBy(() -> service.resolver(TipoPublicacion.NOVEDAD, List.of(PROPIA), admin))
                .isInstanceOf(PublicacionNoPermitidaException.class);
    }

    @Test
    void elReferenteNoPublicaCambiosDeHorarioNiSiquieraParaSuArea() {
        when(facultadService.de(USUARIO)).thenReturn(EnumSet.noneOf(FacultadPublicacion.class));
        UsuarioAutenticado referente = new UsuarioAutenticado(USUARIO, "referente", Rol.REFERENTE, PROPIA);

        assertThatThrownBy(() -> service.resolver(TipoPublicacion.CAMBIO_HORARIO, List.of(PROPIA), referente))
                .isInstanceOf(PublicacionNoPermitidaException.class)
                .hasMessage("No podés publicar «Cambio de horario». Lo habilita la facultad «Publica cambios de horario», "
                        + "que asigna Gestión.");
        assertThat(service.opciones(referente)).containsOnly(
                Map.entry(TipoPublicacion.NOVEDAD, AlcancePublicacion.AREA),
                Map.entry(TipoPublicacion.URGENTE, AlcancePublicacion.AREA),
                Map.entry(TipoPublicacion.EVENTO, AlcancePublicacion.AREA),
                Map.entry(TipoPublicacion.REUNION, AlcancePublicacion.AREA),
                Map.entry(TipoPublicacion.ATENEO, AlcancePublicacion.AREA));
    }

    @Test
    void elReferenteConLaFacultadDeUrgentesLosPublicaATodoElCentro() {
        when(facultadService.de(USUARIO)).thenReturn(EnumSet.of(FacultadPublicacion.PUBLICA_URGENTES));
        UsuarioAutenticado referente = new UsuarioAutenticado(USUARIO, "referente", Rol.REFERENTE, PROPIA);

        assertThat(service.resolver(TipoPublicacion.URGENTE, List.of(OTRA), referente))
                .extracting(Sector::getId).containsExactly(OTRA);
        assertThat(service.opciones(referente)).containsEntry(TipoPublicacion.URGENTE, AlcancePublicacion.CENTRO)
                .containsEntry(TipoPublicacion.NOVEDAD, AlcancePublicacion.AREA);
    }

    @Test
    void sinSesionNoPuedePublicarNada() {
        assertThat(service.puedePublicarAlgo("anonymousUser")).isFalse();
    }

    private static Sector area(long id, String nombre) {
        Sector s = new Sector("AREA_" + id, nombre, null);
        ReflectionTestUtils.setField(s, "id", id);
        return s;
    }
}
