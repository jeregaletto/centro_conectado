package com.centroconectado.api.biblioteca.asistente.evals;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

/**
 * Lo común a las dos herramientas manuales que llaman a Gemini ({@link RegenerarEmbeddingsEvals} y
 * {@link EvalsGemini}). Las dos usan el perfil postgres, así que la key llega como en la demo: la variable de entorno
 * GEMINI_API_KEY o, si no está, backend/.env leído por Spring. Ninguna la imprime ni la escribe.
 */
final class SoporteEvalsGemini {

    static final String FALTA_KEY = "Falta GEMINI_API_KEY: definila en el entorno de la terminal que corre Maven o en "
            + "backend/.env (como para la demo). No se imprime ni se guarda en ningún archivo.";

    /** Para la máquina con antivirus que inspecciona HTTPS (ver el README, "Demo del asistente"). */
    static final String PISTA_TLS = "Si el motivo es TLS: agregá -DargLine=-Djavax.net.ssl.trustStoreType=Windows-ROOT.";

    private SoporteEvalsGemini() {
    }

    /**
     * Un secreto de JWT al azar para el contexto de la herramienta: backend/.env puede tener JWT_SECRET vacío o corto
     * (el lanzador de la demo genera uno por arranque) y el contexto no levantaría. La herramienta no emite tokens.
     */
    static String secretoJwtAlAzar() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    static void pausa(Duration duracion) {
        try {
            Thread.sleep(duracion.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido", e);
        }
    }

    static Duration pausaConfigurada(double segundosPorDefecto) {
        double segundos = Double.parseDouble(System.getProperty("evals.pausa-segundos", String.valueOf(segundosPorDefecto)));
        return Duration.ofMillis(Math.round(segundos * 1000));
    }
}
