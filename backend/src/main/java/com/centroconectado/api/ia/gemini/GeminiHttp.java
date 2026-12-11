package com.centroconectado.api.ia.gemini;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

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
 *   <li>Timeout por llamada.</li>
 *   <li>429 (cuota) y 5xx/timeout/sin conexión: reintento con espera exponencial y tope de intentos. Nunca
 *       un loop infinito. El resto de los 4xx no se reintenta: fallaría igual.</li>
 *   <li>Los errores no copian el cuerpo de la respuesta: solo motivo y código HTTP.</li>
 * </ul>
 */
public class GeminiHttp {

    static final String HEADER_KEY = "x-goog-api-key";

    private final HttpClient cliente;
    private final ObjectMapper json;
    private final String urlBase;
    private final String apiKey;
    private final Duration timeout;
    private final int intentosMaximos;
    private final Duration esperaInicial;
    private final Espera espera;

    public GeminiHttp(AppProperties.Gemini config, ObjectMapper json, Espera espera) {
        this.json = json;
        this.urlBase = config.urlBase().endsWith("/")
                ? config.urlBase().substring(0, config.urlBase().length() - 1)
                : config.urlBase();
        this.apiKey = config.apiKey();
        this.timeout = Duration.ofSeconds(Math.max(1, config.timeoutSegundos()));
        this.intentosMaximos = 1 + Math.max(0, config.reintentos());
        this.esperaInicial = Duration.ofMillis(Math.max(0, config.esperaInicialMs()));
        this.espera = espera;
        this.cliente = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(timeout)
                .build();
    }

    /** POST con cuerpo JSON. {@code ruta} es relativa a la URL base, por ejemplo "/models/x:embedContent". */
    public JsonNode post(String ruta, JsonNode cuerpo) {
        if (apiKey.isEmpty()) {
            throw new ProveedorIaException(Motivo.NO_CONFIGURADO);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(urlBase + ruta))
                .timeout(timeout)
                .header(HEADER_KEY, apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(escribir(cuerpo)))
                .build();

        Duration esperaActual = esperaInicial;
        for (int intento = 1; ; intento++) {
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

            if (!reintentable(motivo, status) || intento >= intentosMaximos) {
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

    /** El HttpClient a veces envuelve la SSLException en una IOException: se busca en la cadena de causas. */
    private static SSLException errorTls(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLException ssl) {
                return ssl;
            }
        }
        return null;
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
