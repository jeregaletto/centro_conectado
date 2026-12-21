package com.centroconectado.api.avisos;

import com.centroconectado.api.usuarios.TipoPublicacion;

public enum TipoAviso {
    NOVEDAD,
    CAMBIO_HORARIO,
    URGENTE;

    /** El mismo tipo en la regla de quién publica qué (los nombres coinciden). */
    public TipoPublicacion publicacion() {
        return TipoPublicacion.valueOf(name());
    }
}
