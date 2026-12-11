package com.centroconectado.api.ia.gemini;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.ia.ProveedorEmbeddings;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Prueba el cliente de Gemini contra un servidor HTTP local del JDK: pedidos reales por HTTP, sin red externa
 * y sin la key real.
 */
class GeminiEmbeddingsTest {

    private static final String KEY = "clave-de-prueba-que-no-debe-filtrarse";
    private static final String MODELO = "gemini-embedding-001";

    private final ObjectMapper json = new ObjectMapper();
    private final List<PedidoRecibido> pedidos = new CopyOnWriteArrayList<>();
    private final ConcurrentLinkedDeque<Respuesta> respuestas = new ConcurrentLinkedDeque<>();
    private final List<Duration> esperas = Collections.synchronizedList(new ArrayList<>());
    private HttpServer servidor;

    private record PedidoRecibido(String ruta, String query, String key, JsonNode cuerpo) {
    }

    private record Respuesta(int status, String cuerpo, long demoraMs) {
    }

    @BeforeEach
    void iniciarServidor() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/", this::atender);
        servidor.start();
    }

    @AfterEach
    void detenerServidor() {
        servidor.stop(0);
    }

    @Test
    void mandaLaKeyEnElHeaderNuncaEnLaUrlYPideRetrievalDocumentConTitulo() {
        responder(200, lote(2, 1.0));

        List<float[]> vectores = cliente(3).vectorizarDocumentos("Protocolo de prueba", List.of("uno", "dos"));

        assertThat(vectores).hasSize(2);
        assertThat(pedidos).hasSize(1);
        PedidoRecibido p = pedidos.get(0);
        assertThat(p.ruta()).isEqualTo("/v1beta/models/" + MODELO + ":batchEmbedContents");
        assertThat(p.query()).isNull();
        assertThat(p.key()).isEqualTo(KEY);
        assertThat(p.ruta()).doesNotContain(KEY);
        JsonNode requests = p.cuerpo().get("requests");
        assertThat(requests).hasSize(2);
        for (JsonNode r : requests) {
            assertThat(r.get("model").asText()).isEqualTo("models/" + MODELO);
            assertThat(r.get("taskType").asText()).isEqualTo("RETRIEVAL_DOCUMENT");
            assertThat(r.get("title").asText()).isEqualTo("Protocolo de prueba");
            assertThat(r.get("outputDimensionality").asInt()).isEqualTo(768);
        }
        assertThat(requests.get(1).at("/content/parts/0/text").asText()).isEqualTo("dos");
    }

    @Test
    void laConsultaUsaRetrievalQueryConEmbedContent() {
        responder(200, "{\"embedding\":{\"values\":" + valores(0.5) + "}}");

        float[] v = cliente(0).vectorizarConsulta("¿qué hago si falta personal?");

        assertThat(v).hasSize(768);
        PedidoRecibido p = pedidos.get(0);
        assertThat(p.ruta()).isEqualTo("/v1beta/models/" + MODELO + ":embedContent");
        assertThat(p.cuerpo().get("taskType").asText()).isEqualTo("RETRIEVAL_QUERY");
        assertThat(p.cuerpo().has("title")).isFalse();
    }

    @Test
    void normalizaLosVectoresANormaUno() {
        responder(200, lote(1, 2.0));

        float[] v = cliente(0).vectorizarDocumentos("t", List.of("a")).get(0);

        double norma = 0;
        for (float x : v) {
            norma += (double) x * x;
        }
        assertThat(Math.sqrt(norma)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-5));
    }

    @Test
    void parteLaIngestaEnLotesDeCien() {
        responder(200, lote(100, 1.0));
        responder(200, lote(50, 1.0));

        List<String> textos = IntStream.range(0, 150).mapToObj(i -> "texto " + i).toList();
        assertThat(cliente(0).vectorizarDocumentos("t", textos)).hasSize(150);

        assertThat(pedidos).hasSize(2);
        assertThat(pedidos.get(0).cuerpo().get("requests")).hasSize(100);
        assertThat(pedidos.get(1).cuerpo().get("requests")).hasSize(50);
    }

    @Test
    void ante429ReintentaConEsperaExponencialYSiguieConLaRespuesta() {
        responder(429, "{\"error\":{\"code\":429}}");
        responder(429, "{\"error\":{\"code\":429}}");
        responder(200, lote(1, 1.0));

        assertThat(cliente(3).vectorizarDocumentos("t", List.of("a"))).hasSize(1);

        assertThat(pedidos).hasSize(3);
        assertThat(esperas).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(4));
    }

    @Test
    void con429PersistenteCortaEnElTopeDeIntentosSinLoopInfinito() {
        for (int i = 0; i < 10; i++) {
            responder(429, "{}");
        }

        assertThatThrownBy(() -> cliente(3).vectorizarDocumentos("t", List.of("a")))
                .isInstanceOfSatisfying(ProveedorIaException.class, e -> {
                    assertThat(e.getMotivo()).isEqualTo(Motivo.LIMITE_CUOTA);
                    assertThat(e.getIntentos()).isEqualTo(4);
                });
        assertThat(pedidos).hasSize(4);
        assertThat(esperas).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(4), Duration.ofSeconds(8));
    }

    @Test
    void reintentaUn503() {
        responder(503, "{}");
        responder(200, lote(1, 1.0));

        assertThat(cliente(2).vectorizarDocumentos("t", List.of("a"))).hasSize(1);
        assertThat(pedidos).hasSize(2);
    }

    @Test
    void unErrorDelPedidoNoSeReintentaYElMensajeNoTraeNiLaKeyNiElCuerpo() {
        responder(403, "{\"error\":{\"message\":\"detalle-interno-del-proveedor\"}}");

        assertThatThrownBy(() -> cliente(3).vectorizarDocumentos("t", List.of("a")))
                .isInstanceOfSatisfying(ProveedorIaException.class, e -> {
                    assertThat(e.getMotivo()).isEqualTo(Motivo.ERROR_HTTP);
                    assertThat(e.getStatusHttp()).isEqualTo(403);
                    assertThat(e.getMessage()).doesNotContain(KEY).doesNotContain("detalle-interno-del-proveedor");
                });
        assertThat(pedidos).hasSize(1);
        assertThat(esperas).isEmpty();
    }

    @Test
    void elCodigoDeEstadoDeGoogleQuedaComoCausaPeroNuncaElMensaje() {
        responder(429, "{\"error\":{\"code\":429,\"message\":\"Quota exceeded secreto-del-pedido\",\"status\":\"RESOURCE_EXHAUSTED\"}}");

        assertThatThrownBy(() -> cliente(0).vectorizarConsulta("hola"))
                .isInstanceOfSatisfying(ProveedorIaException.class, e -> {
                    assertThat(e.getMotivo()).isEqualTo(Motivo.LIMITE_CUOTA);
                    assertThat(e.getCausa()).isEqualTo("RESOURCE_EXHAUSTED");
                    assertThat(e.getMessage()).doesNotContain("secreto-del-pedido");
                });
    }

    @Test
    void unaPreguntaNoEsperaMasAllaDeSuPlazoAunqueQuedenReintentos() {
        responder(429, "{}");
        AppProperties.Gemini config = new AppProperties.Gemini(KEY, url(), MODELO, "modelo-respuestas", "", 5, 3, 2000, null);
        GeminiHttp http = new GeminiHttp(config, json, esperas::add);
        // Pregunta: 3 intentos con 5 s de espera, pero solo 3 s de plazo total.
        GeminiHttp.Politica politica = new GeminiHttp.Politica(3, Duration.ofSeconds(5), Duration.ofSeconds(5), null);
        GeminiEmbeddings cliente = new GeminiEmbeddings(http, json, MODELO, politica, Duration.ofSeconds(3),
                java.time.Clock.systemUTC());

        assertThatThrownBy(() -> cliente.vectorizarConsulta("hola"))
                .isInstanceOfSatisfying(ProveedorIaException.class, e -> {
                    assertThat(e.getMotivo()).isEqualTo(Motivo.LIMITE_CUOTA);
                    assertThat(e.getIntentos()).isEqualTo(1);
                });
        assertThat(esperas).as("esperar 5 s ya pasaba el plazo").isEmpty();
        assertThat(pedidos).hasSize(1);
    }

    @Test
    void rechazaUnaRespuestaConOtraDimension() {
        responder(200, "{\"embeddings\":[{\"values\":[0.1,0.2,0.3]}]}");

        assertThatThrownBy(() -> cliente(0).vectorizarDocumentos("t", List.of("a")))
                .isInstanceOfSatisfying(ProveedorIaException.class,
                        e -> assertThat(e.getMotivo()).isEqualTo(Motivo.RESPUESTA_INVALIDA));
    }

    @Test
    void rechazaUnLoteConMenosVectoresQueTextos() {
        responder(200, lote(1, 1.0));

        assertThatThrownBy(() -> cliente(0).vectorizarDocumentos("t", List.of("a", "b")))
                .isInstanceOfSatisfying(ProveedorIaException.class,
                        e -> assertThat(e.getMotivo()).isEqualTo(Motivo.RESPUESTA_INVALIDA));
    }

    @Test
    void cortaPorTimeout() {
        respuestas.add(new Respuesta(200, lote(1, 1.0), 2500));

        assertThatThrownBy(() -> cliente(0, 1).vectorizarDocumentos("t", List.of("a")))
                .isInstanceOfSatisfying(ProveedorIaException.class,
                        e -> assertThat(e.getMotivo()).isEqualTo(Motivo.TIMEOUT));
    }

    @Test
    void unErrorTlsNoSeReintentaYDiceLaCausaSinElMensaje() throws Exception {
        // El cliente habla HTTPS y el "servidor" contesta texto plano: falla el handshake TLS. Es la misma
        // categoría de error que un antivirus que intercepta HTTPS con un certificado raíz que la JVM no conoce.
        try (ServerSocket falso = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread atender = new Thread(() -> {
                try (Socket s = falso.accept()) {
                    s.getOutputStream().write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                    Thread.sleep(300);
                } catch (IOException | InterruptedException ignorada) {
                    // fin de la prueba
                }
            });
            atender.start();
            String https = "https://127.0.0.1:" + falso.getLocalPort() + "/v1beta";
            AppProperties.Gemini config = new AppProperties.Gemini(KEY, https, MODELO, "modelo-respuestas", "", 5, 3, 2000, null);
            GeminiEmbeddings cliente = new GeminiEmbeddings(new GeminiHttp(config, json, esperas::add), json, MODELO);

            assertThatThrownBy(() -> cliente.vectorizarConsulta("hola"))
                    .isInstanceOfSatisfying(ProveedorIaException.class, e -> {
                        assertThat(e.getMotivo()).isEqualTo(Motivo.TLS);
                        assertThat(e.getIntentos()).isEqualTo(1);
                        assertThat(e.getCausa()).endsWith("Exception");
                        assertThat(e.getMessage()).doesNotContain(KEY);
                    });
            assertThat(esperas).isEmpty();
            atender.join(2000);
        }
    }

    @Test
    void sinKeyNoTocaLaRed() {
        AppProperties.Gemini sinKey = new AppProperties.Gemini("", url(), MODELO, "modelo-respuestas", "", 5, 3, 2000, null);
        GeminiEmbeddings cliente = new GeminiEmbeddings(new GeminiHttp(sinKey, json, esperas::add), json, MODELO);

        assertThatThrownBy(() -> cliente.vectorizarConsulta("hola"))
                .isInstanceOfSatisfying(ProveedorIaException.class,
                        e -> assertThat(e.getMotivo()).isEqualTo(Motivo.NO_CONFIGURADO));
        assertThat(pedidos).isEmpty();
    }

    @Test
    void rechazaNombresDeModeloQuePodrianAlterarLaRuta() {
        assertThatThrownBy(() -> new GeminiEmbeddings(null, json, "../otra-cosa?x=1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Ayudas ---

    private GeminiEmbeddings cliente(int reintentos) {
        return cliente(reintentos, 5);
    }

    private GeminiEmbeddings cliente(int reintentos, int timeoutSegundos) {
        AppProperties.Gemini config = new AppProperties.Gemini(KEY, url(), MODELO, "modelo-respuestas", "", timeoutSegundos, reintentos, 2000, null);
        return new GeminiEmbeddings(new GeminiHttp(config, json, esperas::add), json, MODELO);
    }

    private String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/v1beta";
    }

    private void responder(int status, String cuerpo) {
        respuestas.add(new Respuesta(status, cuerpo, 0));
    }

    private static String valores(double valor) {
        return "[" + String.join(",", Collections.nCopies(ProveedorEmbeddings.DIMENSIONES, Double.toString(valor))) + "]";
    }

    private static String lote(int cantidad, double valor) {
        return "{\"embeddings\":[" + String.join(",",
                Collections.nCopies(cantidad, "{\"values\":" + valores(valor) + "}")) + "]}";
    }

    private void atender(HttpExchange intercambio) throws IOException {
        String cuerpo = new String(intercambio.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        pedidos.add(new PedidoRecibido(intercambio.getRequestURI().getPath(), intercambio.getRequestURI().getQuery(),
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
