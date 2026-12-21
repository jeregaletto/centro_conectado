package com.centroconectado.api.usuarios;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Quién publica qué, sin base ni Spring: rol + facultades + tipo dan el alcance permitido (o ninguno).
 * <ul>
 *   <li>Rol con PUBLICAR_GENERAL (Dirección; Subgerencia lleva ese rol): todo, a todo el Centro.</li>
 *   <li>Con la facultad que habilita el tipo: ese tipo, a todo el Centro o a las áreas que elija.</li>
 *   <li>Rol con PUBLICAR_SECTOR (referente) sin facultad: novedades, urgentes, eventos, reuniones y ateneos, solo para su
 *       área. Nunca cambios de horario ni capacitaciones.</li>
 *   <li>Cualquier otro caso: no publica.</li>
 * </ul>
 */
public final class ReglasPublicacion {

    /** Lo que un referente publica para su área sin ninguna facultad. */
    public static final Set<TipoPublicacion> TIPOS_DEL_REFERENTE = Collections.unmodifiableSet(EnumSet.of(
            TipoPublicacion.NOVEDAD, TipoPublicacion.URGENTE, TipoPublicacion.EVENTO, TipoPublicacion.REUNION,
            TipoPublicacion.ATENEO));

    private ReglasPublicacion() {
    }

    public static Optional<AlcancePublicacion> alcance(Rol rol, Set<FacultadPublicacion> facultades,
                                                       TipoPublicacion tipo) {
        if (rol.getPermisos().contains(Permiso.PUBLICAR_GENERAL)) {
            return Optional.of(AlcancePublicacion.CENTRO);
        }
        if (facultades.stream().anyMatch(f -> f.habilita(tipo))) {
            return Optional.of(AlcancePublicacion.CENTRO);
        }
        if (rol.getPermisos().contains(Permiso.PUBLICAR_SECTOR) && TIPOS_DEL_REFERENTE.contains(tipo)) {
            return Optional.of(AlcancePublicacion.AREA);
        }
        return Optional.empty();
    }

    /** Cada tipo que la persona puede publicar, con su alcance, en el orden del enum. */
    public static Map<TipoPublicacion, AlcancePublicacion> opciones(Rol rol, Set<FacultadPublicacion> facultades) {
        Map<TipoPublicacion, AlcancePublicacion> opciones = new LinkedHashMap<>();
        for (TipoPublicacion tipo : TipoPublicacion.values()) {
            alcance(rol, facultades, tipo).ifPresent(a -> opciones.put(tipo, a));
        }
        return opciones;
    }

    public static boolean puedePublicarAlgo(Rol rol, Set<FacultadPublicacion> facultades) {
        return !opciones(rol, facultades).isEmpty();
    }

    /** La facultad que habilita un tipo: la que se nombra en el mensaje del 403. */
    public static FacultadPublicacion facultadPara(TipoPublicacion tipo) {
        for (FacultadPublicacion f : FacultadPublicacion.values()) {
            if (f.habilita(tipo)) {
                return f;
            }
        }
        throw new IllegalStateException("Ninguna facultad habilita " + tipo);
    }

    public static String mensajeNoPermitido(TipoPublicacion tipo) {
        return "No podés publicar «" + tipo.getEtiqueta() + "». Lo habilita la facultad «"
                + facultadPara(tipo).getEtiqueta() + "», que asigna Gestión.";
    }
}
