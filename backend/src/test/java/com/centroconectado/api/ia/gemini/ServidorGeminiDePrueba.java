package com.centroconectado.api.ia.gemini;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Servidor HTTP local (del JDK) que hace de API de Gemini: guarda cada pedido y contesta, en orden, las respuestas
 * encoladas (sin respuestas encoladas, 500). Pedidos HTTP reales, sin red externa ni key real.
 */
final class ServidorGeminiDePrueba implements AutoCloseable {

    record Pedido(String ruta, String query, String key, JsonNode cuerpo) {
    }

    private record Respuesta(int status, String cuerpo, long demoraMs) {
    }

    private final HttpServer servidor;
    private final ObjectMapper json;
    private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
    private final ConcurrentLinkedDeque<Respuesta> respuestas = new ConcurrentLinkedDeque<>();

    private ServidorGeminiDePrueba(ObjectMapper json) throws IOException {
        this.json = json;
        this.servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.servidor.createContext("/", this::atender);
        this.servidor.start();
    }

    static ServidorGeminiDePrueba iniciar(ObjectMapper json) throws IOException {
        return new ServidorGeminiDePrueba(json);
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/v1beta";
    }

    void responder(int status, String cuerpo) {
        responder(status, cuerpo, 0);
    }

    void responder(int status, String cuerpo, long demoraMs) {
        respuestas.add(new Respuesta(status, cuerpo, demoraMs));
    }

    List<Pedido> pedidos() {
        return List.copyOf(pedidos);
    }

    @Override
    public void close() {
        servidor.stop(0);
    }

    private void atender(HttpExchange intercambio) throws IOException {
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        pedidos.add(new Pedido(intercambio.getRequestURI().getPath(), intercambio.getRequestURI().getQuery(),
                intercambio.getRequestHeaders().getFirst(GeminiHttp.HEADER_KEY), json.readTree(cuerpo)));
        Respuesta r = respuestas.poll();
        if (r == null) {
            r = new Respuesta(500, "{}", 0);
        }
        if (r.demoraMs() > 0) {
            try {
                Thread.sleep(r.demoraMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = r.cuerpo().getBytes(StandardCharsets.UTF_8);
        intercambio.getResponseHeaders().putAll(Map.of("Content-Type", List.of("application/json")));
        try {
            intercambio.sendResponseHeaders(r.status(), bytes.length);
            try (OutputStream out = intercambio.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException e) {
            // El cliente cortó por timeout: no hay a quién responder.
        }
    }
}
