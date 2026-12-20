package com.centroconectado.api.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.centroconectado.api.config.AppProperties;

/**
 * Bloqueo temporal tras N intentos fallidos por usuario. En memoria: alcanza para una instancia.
 * Si escalás a varias instancias, moverlo a Redis.
 *
 * <p>La clave es un texto libre: el login usa el nombre de usuario y el código de acceso por área usa claves con
 * prefijo propio (por persona y por IP), así no se mezclan con los intentos de login.
 */
@Service
public class LoginAttemptService {

    private final Map<String, Intentos> intentos = new ConcurrentHashMap<>();
    private final int maxIntentos;
    private final int bloqueoMinutos;
    private final Clock clock;

    public LoginAttemptService(AppProperties props, Clock clock) {
        this.maxIntentos = props.login().maxIntentos();
        this.bloqueoMinutos = props.login().bloqueoMinutos();
        this.clock = clock;
    }

    public boolean estaBloqueado(String usuario) {
        return segundosBloqueado(usuario) > 0;
    }

    /** Segundos que faltan para que se levante el bloqueo (redondeado hacia arriba), o 0 si no está bloqueado. */
    public long segundosBloqueado(String usuario) {
        Intentos i = intentos.get(clave(usuario));
        if (i == null || i.bloqueadoHasta() == null) {
            return 0;
        }
        long ms = Duration.between(clock.instant(), i.bloqueadoHasta()).toMillis();
        if (ms <= 0) {
            intentos.remove(clave(usuario));
            return 0;
        }
        return (ms + 999) / 1000;
    }

    public void registrarFallo(String usuario) {
        intentos.compute(clave(usuario), (k, actual) -> {
            int cantidad = actual == null ? 1 : actual.cantidad() + 1;
            Instant bloqueo = cantidad >= maxIntentos
                    ? clock.instant().plus(bloqueoMinutos, ChronoUnit.MINUTES)
                    : null;
            return new Intentos(cantidad, bloqueo);
        });
    }

    public void registrarExito(String usuario) {
        intentos.remove(clave(usuario));
    }

    public int getBloqueoMinutos() {
        return bloqueoMinutos;
    }

    private String clave(String usuario) {
        return usuario == null ? "" : usuario.trim().toLowerCase();
    }

    private record Intentos(int cantidad, Instant bloqueadoHasta) {
    }
}
