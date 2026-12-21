package com.centroconectado.api.usuarios;

/**
 * Todo lo que se publica, avisos y eventos de la Agenda, en un solo enum: la regla de quién publica qué no depende
 * de los módulos. Los nombres coinciden con {@code TipoAviso} y {@code TipoEvento}.
 */
public enum TipoPublicacion {
    NOVEDAD("Novedad"),
    CAMBIO_HORARIO("Cambio de horario"),
    URGENTE("Urgente"),
    EVENTO("Evento"),
    CAPACITACION("Capacitación"),
    REUNION("Reunión"),
    ATENEO("Ateneo");

    private final String etiqueta;

    TipoPublicacion(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    public String getEtiqueta() {
        return etiqueta;
    }
}
