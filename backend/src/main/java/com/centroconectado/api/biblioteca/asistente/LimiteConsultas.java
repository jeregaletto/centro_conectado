package com.centroconectado.api.biblioteca.asistente;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.config.AppProperties;

/**
 * Preguntas por usuario: N por minuto (ventana deslizante) y M por día calendario (zona del centro). Cuida la cuota
 * gratuita de Gemini, que es por proyecto: un usuario no puede gastarla entera.
 * <p>
 * En memoria y por instancia: alcanza para la demo (una instancia). Con varias instancias haría falta un contador
 * compartido (por ejemplo en la base o en Redis).
 */
@Component
public class LimiteConsultas {

    static final Duration VENTANA = Duration.ofMinutes(1);

    private final Clock clock;
    private final int porMinuto;
    private final int porDia;
    private final Map<Long, Registro> registros = new ConcurrentHashMap<>();

    @Autowired
    public LimiteConsultas(AppProperties props, Clock clock) {
        this(props.asistente().limites(), clock);
    }

    LimiteConsultas(AppProperties.Limites limites, Clock clock) {
        this.clock = clock;
        this.porMinuto = limites.porMinuto();
        this.porDia = limites.porDia();
    }

    /**
     * Anota una pregunta del usuario o, si ya llegó a un límite, responde 429 sin anotarla, con los segundos que
     * faltan para poder volver a preguntar (Retry-After).
     */
    public void registrar(long usuarioId) {
        Instant ahora = clock.instant();
        LocalDate hoy = LocalDate.now(clock);
        Registro r = registros.computeIfAbsent(usuarioId, id -> new Registro());
        synchronized (r) {
            Instant desde = ahora.minus(VENTANA);
            while (!r.ultimoMinuto.isEmpty() && !r.ultimoMinuto.peekFirst().isAfter(desde)) {
                r.ultimoMinuto.pollFirst();
            }
            if (!hoy.equals(r.dia)) {
                r.dia = hoy;
                r.delDia = 0;
            }
            if (r.delDia >= porDia) {
                // El cupo diario vuelve a la medianoche del centro.
                Instant manana = hoy.plusDays(1).atStartOfDay(clock.getZone()).toInstant();
                throw new DemasiadosIntentosException("Llegaste a las " + porDia + " preguntas de hoy al asistente. "
                        + "Mañana podés seguir; mientras tanto, buscá en la biblioteca.", segundosHasta(manana, ahora));
            }
            if (r.ultimoMinuto.size() >= porMinuto) {
                // Se libera un lugar cuando la pregunta más vieja de la ventana cumple un minuto.
                Instant libre = r.ultimoMinuto.peekFirst().plus(VENTANA);
                throw new DemasiadosIntentosException(
                        "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.", segundosHasta(libre, ahora));
            }
            r.ultimoMinuto.addLast(ahora);
            r.delDia++;
        }
    }

    /** Segundos enteros hasta ese instante para Retry-After: redondea para arriba y nunca da menos de 1. */
    static long segundosHasta(Instant cuando, Instant ahora) {
        long milisegundos = Duration.between(ahora, cuando).toMillis();
        return Math.max(1, Math.ceilDiv(milisegundos, 1000));
    }

    /** Solo para tests: empieza de cero. */
    public void reiniciar() {
        registros.clear();
    }

    private static final class Registro {
        private final ArrayDeque<Instant> ultimoMinuto = new ArrayDeque<>();
        private LocalDate dia;
        private int delDia;
    }
}
