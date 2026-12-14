package com.centroconectado.api.common.exception;

import java.util.OptionalLong;

import org.springframework.http.HttpStatus;

/**
 * 429. Si se sabe cuándo se puede volver a probar, {@link GlobalExceptionHandler} lo manda en el encabezado
 * Retry-After, en segundos enteros y positivos.
 */
public class DemasiadosIntentosException extends ApiException {

    private final Long reintentarEnSegundos;

    /** Sin Retry-After. */
    public DemasiadosIntentosException(String mensaje) {
        super(HttpStatus.TOO_MANY_REQUESTS, mensaje);
        this.reintentarEnSegundos = null;
    }

    /** Con Retry-After: segundos hasta que se pueda volver a probar (al menos 1). */
    public DemasiadosIntentosException(String mensaje, long reintentarEnSegundos) {
        super(HttpStatus.TOO_MANY_REQUESTS, mensaje);
        if (reintentarEnSegundos < 1) {
            throw new IllegalArgumentException("Retry-After tiene que ser de al menos 1 segundo");
        }
        this.reintentarEnSegundos = reintentarEnSegundos;
    }

    public OptionalLong getReintentarEnSegundos() {
        return reintentarEnSegundos == null ? OptionalLong.empty() : OptionalLong.of(reintentarEnSegundos);
    }
}
