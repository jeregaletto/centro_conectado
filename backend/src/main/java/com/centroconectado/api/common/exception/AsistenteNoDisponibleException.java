package com.centroconectado.api.common.exception;

import org.springframework.http.HttpStatus;

/** El asistente no está configurado o su proveedor no responde: 503, y la app sigue funcionando. */
public class AsistenteNoDisponibleException extends ApiException {

    public static final String MENSAJE = "El asistente no está disponible, buscá en la biblioteca";

    public AsistenteNoDisponibleException() {
        this(MENSAJE);
    }

    public AsistenteNoDisponibleException(String mensaje) {
        super(HttpStatus.SERVICE_UNAVAILABLE, mensaje);
    }
}
