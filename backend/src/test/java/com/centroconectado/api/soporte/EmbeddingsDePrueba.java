package com.centroconectado.api.soporte;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;

/**
 * Embeddings deterministas para tests, sin red: "feature hashing" de las palabras del texto (sin tildes, sin
 * palabras vacías, recortadas a 6 letras). Dos textos con palabras en común quedan cerca; sin palabras en
 * común, la similitud coseno ronda 0. Alcanza para probar permisos, umbral e indexación contra pgvector real.
 */
public class EmbeddingsDePrueba implements ProveedorEmbeddings {

    public static final String MODELO = "embeddings-de-prueba-v1";

    private static final Set<String> VACIAS = Set.of("que", "los", "las", "del", "por", "con", "para", "una",
            "uno", "como", "hay", "son", "sus", "este", "esta", "eso", "esa", "hace", "hago", "tiene", "cual",
            "cuales", "donde", "cuando", "quien", "mas", "pero", "sin", "sobre", "entre", "todo", "toda", "cada");

    private final AtomicInteger llamadas = new AtomicInteger();
    private final AtomicInteger textos = new AtomicInteger();
    private volatile ProveedorIaException falla;
    private volatile Runnable alVectorizar;

    @Override
    public String modelo() {
        return MODELO;
    }

    @Override
    public List<float[]> vectorizarDocumentos(String titulo, List<String> lote) {
        llamadas.incrementAndGet();
        lanzarSiFalla();
        Runnable hook = alVectorizar;
        if (hook != null) {
            hook.run();
        }
        List<float[]> vectores = new ArrayList<>(lote.size());
        for (String t : lote) {
            textos.incrementAndGet();
            vectores.add(vectorizar(t));
        }
        return vectores;
    }

    @Override
    public float[] vectorizarConsulta(String texto) {
        llamadas.incrementAndGet();
        lanzarSiFalla();
        return vectorizar(texto);
    }

    /** Público para que los tests armen consultas con el mismo espacio vectorial. */
    public static float[] vectorizar(String texto) {
        float[] v = new float[DIMENSIONES];
        for (String token : tokens(texto)) {
            int h = token.hashCode();
            v[Math.floorMod(h, DIMENSIONES)] += ((h >>> 16) & 1) == 0 ? 1f : -1f;
        }
        double norma = 0;
        for (float x : v) {
            norma += (double) x * x;
        }
        if (norma == 0) {
            v[DIMENSIONES - 1] = 1f;
            return v;
        }
        double n = Math.sqrt(norma);
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) (v[i] / n);
        }
        return v;
    }

    static List<String> tokens(String texto) {
        String limpio = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        for (String palabra : limpio.split("[^a-z0-9]+")) {
            if (palabra.length() < 3 || VACIAS.contains(palabra)) {
                continue;
            }
            tokens.add(palabra.length() > 6 ? palabra.substring(0, 6) : palabra);
        }
        return tokens;
    }

    // --- Control desde los tests ---

    public int llamadas() {
        return llamadas.get();
    }

    public int textosVectorizados() {
        return textos.get();
    }

    /** A partir de ahora toda llamada falla con esta excepción (hasta {@link #restablecer()}). */
    public void fallarCon(ProveedorIaException excepcion) {
        this.falla = excepcion;
    }

    /** Se ejecuta en medio de la vectorización: simula que alguien edita el documento mientras tanto. */
    public void alVectorizar(Runnable hook) {
        this.alVectorizar = hook;
    }

    public void restablecer() {
        this.falla = null;
        this.alVectorizar = null;
    }

    private void lanzarSiFalla() {
        ProveedorIaException e = falla;
        if (e != null) {
            throw e;
        }
    }
}
