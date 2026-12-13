package com.centroconectado.api.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String zonaHoraria,
        boolean seed,
        Jwt jwt,
        Cors cors,
        Buzon buzon,
        Contenido contenido,
        Login login,
        Asistente asistente,
        Biblioteca biblioteca) {

    public record Jwt(String secret, int expiracionHoras) {
    }

    /**
     * Biblioteca. carpetaPdf: carpeta del servidor con los PDF de los documentos (fuera del classpath y de lo que
     * sirve el frontend). Relativa al directorio desde donde corre el backend, o absoluta.
     */
    public record Biblioteca(String carpetaPdf) {

        public static final String CARPETA_POR_DEFECTO = "biblioteca-pdf";

        public Biblioteca {
            if (carpetaPdf == null || carpetaPdf.isBlank()) {
                carpetaPdf = CARPETA_POR_DEFECTO;
            }
        }
    }

    public record Cors(List<String> allowedOrigins) {
    }

    public record Buzon(int plazoRespuestaHoras) {
    }

    public record Contenido(int vigenciaPorDefectoDias, int vigenciaMaximaDias, int avisoVencimientoDias) {
    }

    public record Login(int maxIntentos, int bloqueoMinutos) {
    }

    /** Asistente de la Biblioteca (RAG). */
    public record Asistente(
            AlmacenVectorial almacen,
            boolean indexarAlGuardar,
            boolean indexarAlArrancar,
            boolean indexacionSincronica,
            Fragmentos fragmentos,
            Recuperacion recuperacion,
            Limites limites,
            Gemini gemini) {
    }

    /** Preguntas por usuario al asistente: por minuto (ventana deslizante) y por día calendario. */
    public record Limites(int porMinuto, int porDia) {

        public Limites {
            if (porMinuto < 1 || porDia < porMinuto) {
                throw new IllegalArgumentException(
                        "app.asistente.limites: hace falta por-minuto ≥ 1 y por-dia ≥ por-minuto");
            }
        }
    }

    public enum AlmacenVectorial {
        /** Sin vectores (H2): el asistente queda deshabilitado. */
        NINGUNO,
        /** PostgreSQL con la extensión pgvector. */
        PGVECTOR
    }

    public record Fragmentos(int tamano, int solapamiento) {
    }

    /**
     * Búsqueda del asistente: se traen los topK fragmentos más parecidos que el usuario puede ver y solo los que
     * llegan al umbral de similitud coseno pasan al modelo. Si ninguno llega, no se llama al modelo.
     * Un valor fuera de rango corta el arranque: mejor eso que un asistente que responde con cualquier cosa.
     */
    public record Recuperacion(double umbralSimilitud, int topK) {

        public static final int TOP_K_MAXIMO = 20;

        public Recuperacion {
            if (Double.isNaN(umbralSimilitud) || umbralSimilitud < 0 || umbralSimilitud > 1) {
                throw new IllegalArgumentException(
                        "app.asistente.recuperacion.umbral-similitud tiene que estar entre 0 y 1: " + umbralSimilitud);
            }
            if (topK < 1 || topK > TOP_K_MAXIMO) {
                throw new IllegalArgumentException(
                        "app.asistente.recuperacion.top-k tiene que estar entre 1 y " + TOP_K_MAXIMO + ": " + topK);
            }
        }
    }

    /**
     * Configuración de Gemini. La key llega solo desde el entorno (GEMINI_API_KEY) y nunca se imprime:
     * {@link #toString()} la enmascara, porque un record imprime todos sus campos.
     */
    public record Gemini(
            String apiKey,
            String urlBase,
            String modeloEmbeddings,
            String modeloRespuestas,
            String modeloRespuestasRespaldo,
            int timeoutSegundos,
            int reintentos,
            long esperaInicialMs,
            Consulta consulta) {

        public Gemini {
            apiKey = normalizarKey(apiKey);
            modeloRespuestasRespaldo = modeloRespuestasRespaldo == null ? "" : modeloRespuestasRespaldo.strip();
            if (consulta == null) {
                consulta = Consulta.POR_DEFECTO;
            }
        }

        public boolean tieneApiKey() {
            return !apiKey.isEmpty();
        }

        @Override
        public String toString() {
            return "Gemini[apiKey=" + (tieneApiKey() ? "***" : "(vacía)") + ", urlBase=" + urlBase
                    + ", modeloEmbeddings=" + modeloEmbeddings + ", modeloRespuestas=" + modeloRespuestas
                    + ", modeloRespuestasRespaldo=" + modeloRespuestasRespaldo + ", timeoutSegundos=" + timeoutSegundos
                    + ", reintentos=" + reintentos + ", esperaInicialMs=" + esperaInicialMs + ", consulta=" + consulta + "]";
        }

        /**
         * Llamadas mientras alguien espera la respuesta (vectorizar la pregunta y generar): timeout corto, pocos
         * reintentos y un plazo total por paso que nunca se pasa. La ingesta usa la configuración general.
         */
        public record Consulta(int timeoutSegundos, int reintentos, long esperaInicialMs, int plazoTotalSegundos) {

            public static final Consulta POR_DEFECTO = new Consulta(10, 1, 1000, 25);

            public Consulta {
                if (timeoutSegundos < 1 || plazoTotalSegundos < timeoutSegundos || reintentos < 0 || esperaInicialMs < 0) {
                    throw new IllegalArgumentException("app.asistente.gemini.consulta: hace falta timeout ≥ 1 s, "
                            + "plazo total ≥ timeout, reintentos ≥ 0 y espera ≥ 0");
                }
            }
        }

        /** Tolera espacios y comillas alrededor (un .env escrito como GEMINI_API_KEY="..."). */
        static String normalizarKey(String key) {
            if (key == null) {
                return "";
            }
            String k = key.strip();
            if (k.length() >= 2 && (k.startsWith("\"") && k.endsWith("\"") || k.startsWith("'") && k.endsWith("'"))) {
                k = k.substring(1, k.length() - 1).strip();
            }
            return k;
        }
    }
}
