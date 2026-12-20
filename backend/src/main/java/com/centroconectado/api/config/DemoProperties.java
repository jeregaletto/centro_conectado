package com.centroconectado.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Modo demo del backend.
 *
 * <p>codigoAccesoArea: código para ver, en solo lectura, las tareas y el avance de un área ajena. Lo lee el
 * DataSeeder (solo con app.seed=true) y guarda su hash BCrypt en cada área; vacío, ningún área se puede
 * desbloquear. En producción no hay seed, así que tampoco hay código: ahí iría una autorización real por rol y
 * área. desbloqueoMinutos: cuánto dura el desbloqueo de un área.
 */
@ConfigurationProperties(prefix = "app.demo")
public record DemoProperties(String codigoAccesoArea, Integer desbloqueoMinutos) {

    public static final int MINUTOS_POR_DEFECTO = 30;
    public static final int MINUTOS_MAXIMO = 120;

    public DemoProperties {
        codigoAccesoArea = codigoAccesoArea == null ? "" : codigoAccesoArea.strip();
        if (desbloqueoMinutos == null) {
            desbloqueoMinutos = MINUTOS_POR_DEFECTO;
        }
        if (desbloqueoMinutos < 1 || desbloqueoMinutos > MINUTOS_MAXIMO) {
            throw new IllegalArgumentException(
                    "app.demo.desbloqueo-minutos tiene que estar entre 1 y " + MINUTOS_MAXIMO + ": " + desbloqueoMinutos);
        }
    }

    public boolean hayCodigoAccesoArea() {
        return !codigoAccesoArea.isEmpty();
    }

    /** Un record imprime todos sus campos: el código no se muestra. */
    @Override
    public String toString() {
        return "DemoProperties[codigoAccesoArea=" + (hayCodigoAccesoArea() ? "***" : "(vacío)")
                + ", desbloqueoMinutos=" + desbloqueoMinutos + "]";
    }
}
