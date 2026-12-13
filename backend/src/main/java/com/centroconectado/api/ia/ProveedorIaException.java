package com.centroconectado.api.ia;

/**
 * Falla de un proveedor de IA. El mensaje nunca incluye el cuerpo de la respuesta, los headers ni la key:
 * solo el motivo, el código HTTP, el tipo de la excepción de red (sin su mensaje) y cuántos intentos se hicieron.
 */
public class ProveedorIaException extends RuntimeException {

    public enum Motivo {
        /** No hay API key configurada. */
        NO_CONFIGURADO,
        /** 429: se agotó la cuota o el límite por minuto, aun después de reintentar. */
        LIMITE_CUOTA,
        /** La llamada superó el tiempo máximo. */
        TIMEOUT,
        /**
         * No se pudo validar el certificado HTTPS. En Windows suele ser un antivirus o un proxy que intercepta
         * HTTPS: la JVM no confía en su certificado raíz (ver -Djavax.net.ssl.trustStoreType=Windows-ROOT).
         */
        TLS,
        /** No se pudo conectar. */
        SIN_CONEXION,
        /** Respuesta HTTP de error (4xx o 5xx). */
        ERROR_HTTP,
        /** Respuesta 2xx con un formato inesperado. */
        RESPUESTA_INVALIDA
    }

    private final Motivo motivo;
    private final int statusHttp;
    private final int intentos;
    private final String causa;

    public ProveedorIaException(Motivo motivo, int statusHttp, int intentos, String causa) {
        super("Proveedor de IA: " + motivo + (statusHttp > 0 ? " (HTTP " + statusHttp + ")" : "")
                + (causa != null ? " (" + causa + ")" : "")
                + (intentos > 1 ? " después de " + intentos + " intentos" : ""));
        this.motivo = motivo;
        this.statusHttp = statusHttp;
        this.intentos = intentos;
        this.causa = causa;
    }

    public ProveedorIaException(Motivo motivo, int statusHttp, int intentos) {
        this(motivo, statusHttp, intentos, null);
    }

    public ProveedorIaException(Motivo motivo) {
        this(motivo, 0, 1, null);
    }

    public Motivo getMotivo() {
        return motivo;
    }

    /** 0 si no hubo respuesta HTTP. */
    public int getStatusHttp() {
        return statusHttp;
    }

    public int getIntentos() {
        return intentos;
    }

    /** Nombre simple de la excepción de red (por ejemplo, SSLHandshakeException) o null. */
    public String getCausa() {
        return causa;
    }
}
