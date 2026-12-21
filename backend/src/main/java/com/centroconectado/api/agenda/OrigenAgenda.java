package com.centroconectado.api.agenda;

/** De dónde sale cada entrada de la Agenda. */
public enum OrigenAgenda {
    /** Un evento cargado en la Agenda. */
    EVENTO,
    /** Derivada de un aviso de cambio de horario el día que empieza a regir: de solo lectura, no se guarda aparte. */
    CAMBIO_HORARIO
}
