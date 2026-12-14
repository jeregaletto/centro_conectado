package com.centroconectado.api.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

/** El 429 lleva Retry-After cuando la excepción sabe cuándo se puede volver a probar. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest pedido = new MockHttpServletRequest("POST", "/api/biblioteca/asistente");

    @Test
    void conSegundosElRetryAfterVaEnElEncabezadoYElCuerpoSigueSiendoElDeSiempre() {
        ResponseEntity<ErrorResponse> r = handler.handleDemasiadosIntentos(
                new DemasiadosIntentosException("Esperá un minuto y probá de nuevo.", 42), pedido);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(r.getHeaders().get(HttpHeaders.RETRY_AFTER)).containsExactly("42");
        assertThat(r.getBody()).isNotNull();
        assertThat(r.getBody().status()).isEqualTo(429);
        assertThat(r.getBody().mensaje()).isEqualTo("Esperá un minuto y probá de nuevo.");
        assertThat(r.getBody().path()).isEqualTo("/api/biblioteca/asistente");
    }

    @Test
    void sinSegundosNoHayRetryAfter() {
        // Por ejemplo, el bloqueo del login, que ya dice en el mensaje cuántos minutos esperar.
        ResponseEntity<ErrorResponse> r = handler.handleDemasiadosIntentos(
                new DemasiadosIntentosException("Demasiados intentos fallidos."), pedido);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(r.getHeaders().containsKey(HttpHeaders.RETRY_AFTER)).isFalse();
    }

    @Test
    void elRetryAfterEsUnEnteroPositivo() {
        assertThatThrownBy(() -> new DemasiadosIntentosException("x", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DemasiadosIntentosException("x", -3)).isInstanceOf(IllegalArgumentException.class);
    }
}
