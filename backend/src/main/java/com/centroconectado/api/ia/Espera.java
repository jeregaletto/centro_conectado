package com.centroconectado.api.ia;

import java.time.Duration;

/** Pausa entre reintentos. Inyectable para que los tests no esperen de verdad. */
@FunctionalInterface
public interface Espera {

    void esperar(Duration duracion) throws InterruptedException;

    static Espera real() {
        return duracion -> Thread.sleep(duracion.toMillis());
    }
}
