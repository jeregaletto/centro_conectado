package com.centroconectado.api.common.exception;

import org.springframework.http.HttpStatus;

/** 403: la persona no puede publicar ese tipo de aviso o de evento. El mensaje dice qué facultad lo habilita. */
public class PublicacionNoPermitidaException extends ApiException {

    public PublicacionNoPermitidaException(String mensaje) {
        super(HttpStatus.FORBIDDEN, mensaje);
    }
}
