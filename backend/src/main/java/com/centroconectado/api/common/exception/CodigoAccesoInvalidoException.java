package com.centroconectado.api.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 403: el código de acceso a un área ajena no es válido. El mismo mensaje si el área no existe o no tiene código,
 * así la respuesta no dice qué áreas existen ni cuáles se pueden desbloquear.
 */
public class CodigoAccesoInvalidoException extends ApiException {

    public static final String MENSAJE = "El código de acceso no es válido. Pedíselo a tu referente.";

    public CodigoAccesoInvalidoException() {
        super(HttpStatus.FORBIDDEN, MENSAJE);
    }
}
