package com.centroconectado.api.biblioteca.asistente.evals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Embeddings reales de Gemini, precalculados y versionados, para que el nivel 1 de los evals corra en CI sin red ni
 * key: un vector por fragmento del seed (tal como lo corta el Fragmentador) y uno por pregunta del set que llega a la
 * búsqueda. Se buscan por SHA-256 del texto exacto: si cambia el seed, el fragmentador o una pregunta, el vector no
 * aparece y el test falla pidiendo regenerar, en vez de comparar contra vectores de otro texto.
 * <p>
 * Los vectores van en base64 (float32 little-endian), exactos y compactos. No hay texto de los documentos: solo
 * títulos, números de fragmento y hashes.
 */
public record FixtureEmbeddings(String modelo, int dimensiones, String generado, String comoRegenerar,
                                List<VectorDeFragmento> fragmentos, List<VectorDeConsulta> consultas) {

    public static final String RECURSO = "evals/embeddings-gemini.json";
    /** El archivo versionado, relativo a backend/ (donde corre Maven). */
    public static final Path ARCHIVO = Path.of("src", "test", "resources", "evals", "embeddings-gemini.json");

    public static final String COMANDO_REGENERAR = "cd backend && mvn test -Dtest=RegenerarEmbeddingsEvals "
            + "-Devals.regenerar=true -Dsurefire.failIfNoSpecifiedTests=false";
    public static final String REGENERAR = "El fixture de embeddings no coincide con el seed o con los casos. "
            + "Regeneralo con Gemini real (necesita GEMINI_API_KEY): " + COMANDO_REGENERAR
            + " (en una máquina con antivirus que inspecciona HTTPS, agregá "
            + "-DargLine=-Djavax.net.ssl.trustStoreType=Windows-ROOT).";

    /** Vector de un fragmento indexado ({@code fragmento} empieza en 0, como documento_fragmentos.orden). */
    public record VectorDeFragmento(String titulo, int fragmento, String sha256, String vector) {
    }

    /** Vector de la pregunta de un caso. */
    public record VectorDeConsulta(String caso, String sha256, String vector) {
    }

    public FixtureEmbeddings {
        Objects.requireNonNull(modelo, "modelo");
        fragmentos = List.copyOf(fragmentos);
        consultas = List.copyOf(consultas);
    }

    public static String claveFragmento(String titulo, String texto) {
        return sha256("fragmento\u0000" + titulo + "\u0000" + texto);
    }

    public static String claveConsulta(String texto) {
        return sha256("consulta\u0000" + texto);
    }

    public static String codificar(float[] vector) {
        ByteBuffer bytes = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float x : vector) {
            bytes.putFloat(x);
        }
        return Base64.getEncoder().encodeToString(bytes.array());
    }

    public float[] decodificar(String base64) {
        ByteBuffer bytes = ByteBuffer.wrap(Base64.getDecoder().decode(base64)).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.remaining() != dimensiones * Float.BYTES) {
            throw new IllegalStateException("Vector de " + bytes.remaining() / Float.BYTES + " dimensiones; se esperaban "
                    + dimensiones + ". " + REGENERAR);
        }
        float[] v = new float[dimensiones];
        for (int i = 0; i < v.length; i++) {
            v[i] = bytes.getFloat();
        }
        return v;
    }

    public static FixtureEmbeddings cargar() {
        try (InputStream in = FixtureEmbeddings.class.getClassLoader().getResourceAsStream(RECURSO)) {
            if (in == null) {
                throw new IllegalStateException("No está " + RECURSO + ". " + REGENERAR);
            }
            return json().readValue(in, FixtureEmbeddings.class);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + RECURSO + ": " + e.getMessage(), e);
        }
    }

    public void escribir(Path archivo) {
        try {
            Files.createDirectories(archivo.toAbsolutePath().getParent());
            json().writeValue(archivo.toFile(), this);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo escribir " + archivo + ": " + e.getMessage(), e);
        }
    }

    private static ObjectMapper json() {
        return new ObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    private static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
