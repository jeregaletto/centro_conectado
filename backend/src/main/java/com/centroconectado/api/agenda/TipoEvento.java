package com.centroconectado.api.agenda;

import com.centroconectado.api.usuarios.TipoPublicacion;

public enum TipoEvento {
    EVENTO,
    CAPACITACION,
    REUNION,
    /** Presentación y discusión de casos o temas clínicos entre profesionales. */
    ATENEO;

    /** El mismo tipo en la regla de quién publica qué (los nombres coinciden). */
    public TipoPublicacion publicacion() {
        return TipoPublicacion.valueOf(name());
    }
}
