package com.centroconectado.api.ia.gemini;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import javax.net.ssl.SSLException;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.Espera;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Transporte HTTP hacia la API REST de Gemini, con el HttpClient del JDK (sin SDK).
 * <ul>
 *   <li>La key va en el header {@code x-goog-api-key}, nunca en la URL: las excepciones de red incluyen la
 *       URL en su mensaje y terminarían en los logs.</li>
 *   <li>Timeout por llamada y, si la política lo pide, un plazo total que nunca se pasa (ni esperando).</li>
 *   <li>429 (cuota) y 5xx/timeout/sin conexión: reintento con espera exponencial y tope de intentos. Nunca
 *       un loop infinito. El resto de los 4xx no se reintenta: fallaría igual.</li>
 *   <li>Los errores no copian el cuerpo de la respuesta: solo motivo, código HTTP y el código de estado de
 *       Google (por ejemplo RESOURCE_EXHAUSTED), que no trae datos del pedido.</li>
 * </ul>
 */
public class GeminiHttp {

    static final String HEADER_KEY = "x-goog-api-key";

    /**
     * Cuántas veces intentar, cuánto esperar antes del primer reintento (después se duplica), timeout de cada
     * llamada y, opcional, el instante límite para todo (null = sin plazo total).
     */
    public record Politica(int intentosMaximos, Duration esperaInicial, Duration timeout, Instant limite) {

        public Politica {
            intentosMaximos = Math.max(1, intentosMaximos);
        }

        public Politica conLimite(Instant nuevoLimite) {
            return new Politica(intentosMaximos, esperaInicial, timeout, nuevoLimite);
        }
    }

    private final HttpClient cliente;
    private final ObjectMapper json;
    private final String urlBase;
    private final String apiKey;
    private final Politica porDefecto;
    private final Espera espera;
    private final Clock reloj;

    public GeminiHttp(AppProperties.Gemini config, ObjectMapper json, Espera espera) {
        this(config, json, espera, Clock.systemUTC());
    }

    public GeminiHttp(AppProperties.Gemini config, ObjectMapper json, Espera espera, Clock reloj) {
        this.json = json;
        this.urlBase = config.urlBase().endsWith("/")
                ? config.urlBase().substring(0, config.urlBase().length() - 1)
                : config.urlBase();
        this.apiKey = config.apiKey();
        Duration timeout = Duration.ofSeconds(Math.max(1, config.timeoutSegundos()));
        this.porDefecto = new Politica(1 + Math.max(0, config.reintentos()),
                Duration.ofMillis(Math.max(0, config.esperaInicialMs())), timeout, null);
        this.espera = espera;
        this.reloj = reloj;
        this.cliente = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build();
    }

    /** La política de la configuración general (la de la ingesta): reintentos sin plazo total. */
    public Politica politicaPorDefecto() {
        return porDefecto;
    }

    /** POST con cuerpo JSON. {@code ruta} es relativa a la URL base, por ejemplo "/models/x:embedContent". */
    public JsonNode post(String ruta, JsonNode cuerpo) {
        return post(ruta, cuerpo, porDefecto);
    }

    public JsonNode post(String ruta, JsonNode cuerpo, Politica politica) {
        if (apiKey.isEmpty()) {
            throw new ProveedorIaException(Motivo.NO_CONFIGURADO);
        }
        String cuerpoTexto = escribir(cuerpo);
        Duration esperaActual = politica.esperaInicial();
        for (int intento = 1; ; intento++) {
            Duration timeout = timeoutDelIntento(politica, intento);
            HttpRequest request = HttpRequest.newBuilder(URI.create(urlBase + ruta))
                    .timeout(timeout)
                    .header(HEADER_KEY, apiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(cuerpoTexto))
                    .build();

            Motivo motivo;
            int status = 0;
            String causa = null;
            try {
                HttpResponse<String> res = cliente.send(request, HttpResponse.BodyHandlers.ofString());
                status = res.statusCode();
                if (status >= 200 && status < 300) {
                    return leer(res.body(), intento);
                }
                motivo = status == 429 ? Motivo.LIMITE_CUOTA : Motivo.ERROR_HTTP;
                causa = estadoDeGoogle(res.body());
            } catch (HttpTimeoutException e) {
                motivo = Motivo.TIMEOUT;
            } catch (IOException e) {
                // Error TLS (certificado no confiable): reintentar no sirve. Solo el tipo, nunca el mensaje.
                SSLException tls = errorTls(e);
                motivo = tls != null ? Motivo.TLS : Motivo.SIN_CONEXION;
                causa = (tls != null ? tls : e).getClass().getSimpleName();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProveedorIaException(Motivo.SIN_CONEXION, 0, intento);
            }

            if (!reintentable(motivo, status) || intento >= politica.intentosMaximos()
                    || noLlegaAEsperar(politica, esperaActual)) {
                throw new ProveedorIaException(motivo, status, intento, causa);
            }
            try {
                espera.esperar(esperaActual);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProveedorIaException(motivo, status, intento, causa);
            }
            esperaActual = esperaActual.multipliedBy(2);
        }
    }

    /** El timeout de la política, recortado a lo que queda del plazo total. Sin tiempo: TIMEOUT sin llamar. */
    private Duration timeoutDelIntento(Politica politica, int intento) {
        if (politica.limite() == null) {
            return politica.timeout();
        }
        Duration resta = Duration.between(reloj.instant(), politica.limite());
        if (resta.toMillis() < 1) {
            throw new ProveedorIaException(Motivo.TIMEOUT, 0, intento - 1, "PLAZO_AGOTADO");
        }
        return resta.compareTo(politica.timeout()) < 0 ? resta : politica.timeout();
    }

    /** Si esperar antes del reintento ya pasa el plazo total, no tiene sentido esperar. */
    private boolean noLlegaAEsperar(Politica politica, Duration esperaActual) {
        return politica.limite() != null && !reloj.instant().plus(esperaActual).isBefore(politica.limite());
    }

    /** El HttpClient a veces envuelve la SSLException en una IOException: se busca en la cadena de causas. */
    private static SSLException errorTls(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLException ssl) {
                return ssl;
            }
        }
        return null;
    }

    /**
     * El campo error.status de Google (RESOURCE_EXHAUSTED, PERMISSION_DENIED...): un código fijo, sin datos del
     * pedido. Ayuda a distinguir "sin cuota" de "modelo no disponible en el nivel gratuito". El mensaje no se lee.
     */
    private String estadoDeGoogle(String cuerpo) {
        try {
            String estado = json.readTree(cuerpo).path("error").path("status").asText("");
            return estado.matches("[A-Z_]{3,40}") ? estado : null;
        } catch (JsonProcessingException | IllegalArgumentException e) {
            return null;
        }
    }

    static boolean reintentable(Motivo motivo, int status) {
        return switch (motivo) {
            case LIMITE_CUOTA, TIMEOUT, SIN_CONEXION -> true;
            case ERROR_HTTP -> status == 500 || status == 502 || status == 503 || status == 504;
            default -> false;
        };
    }

    private String escribir(JsonNode cuerpo) {
        try {
            return json.writeValueAsString(cuerpo);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el pedido a Gemini", e);
        }
    }

    private JsonNode leer(String cuerpo, int intento) {
        try {
            return json.readTree(cuerpo);
        } catch (JsonProcessingException e) {
            throw new ProveedorIaException(Motivo.RESPUESTA_INVALIDA, 200, intento);
        }
    }
}
