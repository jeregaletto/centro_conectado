package com.centroconectado.api.usuarios;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Facultades de publicación: se asignan a personas, no a roles. Cada una habilita uno o más tipos de aviso o de
 * evento para todo el Centro (o las áreas que elija quien publica).
 */
public enum FacultadPublicacion {

    PUBLICA_CAMBIOS_HORARIO("Publica cambios de horario",
            "Avisos de cambio de horario para todo el Centro o las áreas que elija.",
            EnumSet.of(TipoPublicacion.CAMBIO_HORARIO)),
    PUBLICA_NOVEDADES_Y_PROTOCOLOS("Publica novedades y protocolos",
            "Novedades, eventos, reuniones y ateneos de la Agenda para todo el Centro o las áreas que elija.",
            EnumSet.of(TipoPublicacion.NOVEDAD, TipoPublicacion.EVENTO, TipoPublicacion.REUNION,
                    TipoPublicacion.ATENEO)),
    PUBLICA_CAPACITACIONES("Publica capacitaciones",
            "Capacitaciones en la Agenda para todo el Centro o las áreas que elija.",
            EnumSet.of(TipoPublicacion.CAPACITACION)),
    PUBLICA_URGENTES("Publica urgentes",
            "Avisos urgentes, que notifican al momento, para todo el Centro o las áreas que elija.",
            EnumSet.of(TipoPublicacion.URGENTE));

    private final String etiqueta;
    private final String descripcion;
    private final Set<TipoPublicacion> tipos;

    FacultadPublicacion(String etiqueta, String descripcion, Set<TipoPublicacion> tipos) {
        this.etiqueta = etiqueta;
        this.descripcion = descripcion;
        this.tipos = Collections.unmodifiableSet(tipos);
    }

    public String getEtiqueta() {
        return etiqueta;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public Set<TipoPublicacion> getTipos() {
        return tipos;
    }

    public boolean habilita(TipoPublicacion tipo) {
        return tipos.contains(tipo);
    }
}
