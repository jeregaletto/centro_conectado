package com.centroconectado.api.ia.gemini;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Embeddings con Gemini (por defecto gemini-embedding-001) a 768 dimensiones.
 * <ul>
 *   <li>Ingesta por lote con batchEmbedContents (hasta {@value #MAX_POR_LOTE} textos por llamada) y tarea
 *       RETRIEVAL_DOCUMENT con el título del documento, que mejora la calidad para búsqueda.</li>
 *   <li>Consulta con embedContent y tarea RETRIEVAL_QUERY, con su propia política: menos reintentos y plazo
 *       total, porque alguien está esperando la respuesta.</li>
 *   <li>Por debajo de 3072 dimensiones gemini-embedding-001 no normaliza: se normaliza acá (norma L2 = 1),
 *       así la distancia coseno de pgvector y el producto interno coinciden.</li>
 * </ul>
 */
public class GeminiEmbeddings implements ProveedorEmbeddings {

    static final int MAX_POR_LOTE = 100;
    private static final Pattern MODELO_VALIDO = Pattern.compile("[A-Za-z0-9._-]+");

    private final GeminiHttp http;
    private final ObjectMapper json;
    private final String modelo;
    private final GeminiHttp.Politica politicaConsulta;
    private final Duration plazoConsulta;
    private final Clock reloj;

    /** Pregunta y documentos con la misma política (la general). */
    public GeminiEmbeddings(GeminiHttp http, ObjectMapper json, String modelo) {
        this(http, json, modelo, null, null, Clock.systemUTC());
    }

    /**
     * @param politicaConsulta reintentos y timeout para vectorizar una pregunta (null = la política general)
     * @param plazoConsulta    tiempo máximo para vectorizar una pregunta, reintentos incluidos (null = sin plazo)
     */
    public GeminiEmbeddings(GeminiHttp http, ObjectMapper json, String modelo, GeminiHttp.Politica politicaConsulta,
                            Duration plazoConsulta, Clock reloj) {
        if (modelo == null || !MODELO_VALIDO.matcher(modelo).matches()) {
            throw new IllegalArgumentException("Nombre de modelo de embeddings inválido: " + modelo);
        }
        this.http = http;
        this.json = json;
        this.modelo = modelo;
        this.politicaConsulta = politicaConsulta;
        this.plazoConsulta = plazoConsulta;
        this.reloj = reloj;
    }

    @Override
    public String modelo() {
        return modelo;
    }

    @Override
    public List<float[]> vectorizarDocumentos(String titulo, List<String> textos) {
        List<float[]> vectores = new ArrayList<>(textos.size());
        for (int desde = 0; desde < textos.size(); desde += MAX_POR_LOTE) {
            List<String> lote = textos.subList(desde, Math.min(textos.size(), desde + MAX_POR_LOTE));
            ObjectNode cuerpo = json.createObjectNode();
            ArrayNode requests = cuerpo.putArray("requests");
            for (String texto : lote) {
                ObjectNode r = pedido(texto, "RETRIEVAL_DOCUMENT");
                if (titulo != null && !titulo.isBlank()) {
                    r.put("title", titulo);
                }
                requests.add(r);
            }
            JsonNode res = http.post("/models/" + modelo + ":batchEmbedContents", cuerpo);
            JsonNode embeddings = res.path("embeddings");
            if (!embeddings.isArray() || embeddings.size() != lote.size()) {
                throw new ProveedorIaException(Motivo.RESPUESTA_INVALIDA);
            }
            for (JsonNode e : embeddings) {
                vectores.add(vector(e.path("values")));
            }
        }
        return vectores;
    }

    @Override
    public float[] vectorizarConsulta(String texto) {
        GeminiHttp.Politica base = politicaConsulta == null ? http.politicaPorDefecto() : politicaConsulta;
        GeminiHttp.Politica politica = plazoConsulta == null ? base : base.conLimite(reloj.instant().plus(plazoConsulta));
        JsonNode res = http.post("/models/" + modelo + ":embedContent", pedido(texto, "RETRIEVAL_QUERY"), politica);
        return vector(res.path("embedding").path("values"));
    }

    private ObjectNode pedido(String texto, String tarea) {
        ObjectNode r = json.createObjectNode();
        r.put("model", "models/" + modelo);
        r.putObject("content").putArray("parts").addObject().put("text", texto);
        r.put("taskType", tarea);
        r.put("outputDimensionality", DIMENSIONES);
        return r;
    }

    /** Valida dimensión y valores, y normaliza a norma 1. */
    static float[] vector(JsonNode valores) {
        if (!valores.isArray() || valores.size() != DIMENSIONES) {
            throw new ProveedorIaException(Motivo.RESPUESTA_INVALIDA);
        }
        float[] v = new float[DIMENSIONES];
        double suma = 0;
        for (int i = 0; i < DIMENSIONES; i++) {
            JsonNode x = valores.get(i);
            if (!x.isNumber() || !Double.isFinite(x.asDouble())) {
                throw new ProveedorIaException(Motivo.RESPUESTA_INVALIDA);
            }
            v[i] = (float) x.asDouble();
            suma += (double) v[i] * v[i];
        }
        double norma = Math.sqrt(suma);
        if (norma == 0) {
            throw new ProveedorIaException(Motivo.RESPUESTA_INVALIDA);
        }
        for (int i = 0; i < DIMENSIONES; i++) {
            v[i] = (float) (v[i] / norma);
        }
        return v;
    }
}
