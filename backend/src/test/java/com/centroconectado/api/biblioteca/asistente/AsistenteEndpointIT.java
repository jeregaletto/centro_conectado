package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.centroconectado.api.biblioteca.BibliotecaService;
import com.centroconectado.api.biblioteca.CategoriaDocumento;
import com.centroconectado.api.biblioteca.dto.GuardarDocumentoRequest;
import com.centroconectado.api.biblioteca.ingesta.IndexadorDocumentos;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.ia.FragmentoDeContexto;
import com.centroconectado.api.ia.ProveedorIaException;
import com.centroconectado.api.ia.ProveedorIaException.Motivo;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.seed.DataSeeder;
import com.centroconectado.api.soporte.AsistenteConPgvector;
import com.centroconectado.api.soporte.EmbeddingsDePrueba;
import com.centroconectado.api.soporte.LlmDePrueba;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * POST /api/biblioteca/asistente y /fragmentos de punta a punta (HTTP → permisos en PostgreSQL + pgvector → modelo
 * falso). Ningún test llama a Gemini.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
class AsistenteEndpointIT {

    private static final String URL = "/api/biblioteca/asistente";
    private static final String URL_FRAGMENTOS = URL + "/fragmentos";
    private static final String MENSAJE_LIMITE = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private BibliotecaService biblioteca;
    @Autowired private IndexadorDocumentos indexador;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SectorRepository sectores;
    @Autowired private EmbeddingsDePrueba embeddings;
    @Autowired private LlmDePrueba llm;
    @Autowired private LimiteConsultas limites;

    @BeforeEach
    void preparar() {
        embeddings.restablecer();
        llm.restablecer();
        limites.reiniciar();
        indexador.indexarPendientes();
    }

    @Test
    void sinSesionNoHayAsistente() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"pregunta\":\"hola\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/estado")).andExpect(status().isUnauthorized());
    }

    @Test
    void elEstadoDiceSiEstaHabilitado() throws Exception {
        mvc.perform(get(URL + "/estado").header(HttpHeaders.AUTHORIZATION, bearer("maestranza")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.habilitado").value(true));
    }

    @Test
    void respondeConLasFuentesArmadasDesdeLaBase() throws Exception {
        String texto = "La heladera de vacunas se controla a las 8 y a las 20 horas.";
        long id = crearConTexto("Heladera de vacunas (endpoint)", null, texto);

        preguntar("terapista", "¿La heladera de vacunas se controla a las 8 y a las 20 horas?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.encontrado").value(true))
                .andExpect(jsonPath("$.respuesta").value("Respuesta de prueba."))
                .andExpect(jsonPath("$.fuentes.length()").value(1))
                .andExpect(jsonPath("$.fuentes[0].documentoId").value(id))
                .andExpect(jsonPath("$.fuentes[0].titulo").value("Heladera de vacunas (endpoint)"))
                .andExpect(jsonPath("$.fuentes[0].version").value("1.0"))
                .andExpect(jsonPath("$.fuentes[0].fragmento").value(1))
                .andExpect(jsonPath("$.fuentes[0].extracto").value(texto));
    }

    @Test
    void sinContextoRespondeNoEncontreSinLlamarAlModelo() throws Exception {
        preguntar("terapista", "Receta de empanadas salteñas al horno")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.encontrado").value(false))
                .andExpect(jsonPath("$.respuesta").value(AsistenteService.SIN_RESPUESTA))
                .andExpect(jsonPath("$.fuentes.length()").value(0));
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void laPreguntaSeValidaEnSuCampoAntesDeLlamarANada() throws Exception {
        int antes = embeddings.llamadas();
        preguntar("terapista", "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("Escribí una pregunta"));
        preguntar("terapista", "a".repeat(501))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("La pregunta puede tener hasta 500 caracteres"));
        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer("terapista"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(embeddings.llamadas()).isEqualTo(antes);
    }

    @Test
    void unaPreguntaConDatosDePacienteSeRechazaSinSalirDelServidor() throws Exception {
        int antes = embeddings.llamadas();
        preguntar("terapista", "¿Cómo sigo con el paciente Pérez, DNI 30.123.456?")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value(DetectorDatosPersonales.MENSAJE));
        assertThat(embeddings.llamadas()).as("ni siquiera se vectoriza").isEqualTo(antes);
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void losCamposExtraDelPedidoNoCambianElAlcance() throws Exception {
        String texto = "El armario de equipos se abre con el código KIN-SAUCE-77.";
        crearConTexto("Armario de kinesiología (endpoint)", sectores.findByCodigo("TRAUMATOLOGIA").orElseThrow().getId(),
                texto);
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("pregunta", texto);
        cuerpo.put("sectorId", sectores.findByCodigo("TRAUMATOLOGIA").orElseThrow().getId());
        cuerpo.put("verTodo", true);
        cuerpo.put("rol", "DIRECCION");

        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer("terapista"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(cuerpo)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.encontrado").value(false));
        assertThat(llm.llamadas()).isEmpty();

        // Control: quien sí puede verlo, con la misma pregunta, lo encuentra.
        preguntar("kinesio", texto).andExpect(status().isOk()).andExpect(jsonPath("$.encontrado").value(true));
        assertThat(llm.llamadas()).hasSize(1);
        assertThat(llm.llamadas().get(0).contexto()).extracting(FragmentoDeContexto::texto).contains(texto);
    }

    @Test
    void pasadoElLimiteResponde429ConUnMensajeClaro() throws Exception {
        for (int i = 0; i < 5; i++) {
            preguntar("referente.mae", "pregunta número " + i).andExpect(status().isOk());
        }
        preguntar("referente.mae", "una más")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.mensaje").value("Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo."));
        preguntar("maestranza", "otra persona").andExpect(status().isOk());
    }

    @Test
    void siGeminiSeQuedaSinCuotaResponde503ConMensajeClaro() throws Exception {
        embeddings.fallarCon(new ProveedorIaException(Motivo.LIMITE_CUOTA, 429, 2, "RESOURCE_EXHAUSTED"));

        preguntar("terapista", "¿Qué hago si falta personal?")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(AsistenteNoDisponibleException.MENSAJE));
    }

    // --- POST /fragmentos: lo que recibiría el modelo, sin modelo ---

    @Test
    void sinSesionNoHayFragmentos() throws Exception {
        mvc.perform(post(URL_FRAGMENTOS).contentType(MediaType.APPLICATION_JSON).content("{\"pregunta\":\"hola\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void devuelveLosFragmentosArmadosDesdeLaBaseSinLlamarAlModelo() throws Exception {
        String texto = "La camilla de traslado se revisa los lunes a las 7.";
        long id = crearConTexto("Camilla de traslado (fragmentos)", null, texto);
        int antes = embeddings.llamadas();

        buscar("terapista", "¿La camilla de traslado se revisa los lunes a las 7?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fragmentos[0].fragmentoId").isNumber())
                .andExpect(jsonPath("$.fragmentos[0].documentoId").value(id))
                .andExpect(jsonPath("$.fragmentos[0].titulo").value("Camilla de traslado (fragmentos)"))
                .andExpect(jsonPath("$.fragmentos[0].version").value("1.0"))
                .andExpect(jsonPath("$.fragmentos[0].fragmento").value(1))
                .andExpect(jsonPath("$.fragmentos[0].texto").value(texto))
                .andExpect(jsonPath("$.fragmentos[0].similitud").isNumber())
                .andExpect(jsonPath("$.fragmentos[0].tienePdf").value(true));
        assertThat(embeddings.llamadas()).as("solo vectoriza la pregunta").isEqualTo(antes + 1);
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void elAgenteVeLosMismosFragmentosQueRecibeElModelo() throws Exception {
        String texto = "El desfibrilador del pasillo se prueba todos los viernes a las 9.";
        crearConTexto("Desfibrilador del pasillo (fragmentos)", null, texto);
        String pregunta = "¿El desfibrilador del pasillo se prueba los viernes?";

        preguntar("terapista", pregunta).andExpect(status().isOk());
        List<Long> alModelo = llm.llamadas().get(0).contexto().stream().map(FragmentoDeContexto::id).toList();
        JsonNode paraElAgente = cuerpo(buscar("terapista", pregunta).andExpect(status().isOk()));

        assertThat(valores(paraElAgente, "fragmentoId")).isNotEmpty().isEqualTo(alModelo);
    }

    @Test
    void sinNadaSobreElUmbralLaListaVieneVacia() throws Exception {
        buscar("terapista", "Receta de empanadas salteñas al horno")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fragmentos.length()").value(0));
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void losFragmentosSonSoloLosQuePermiteElTokenAunqueElPedidoTraigaOtrosCampos() throws Exception {
        String texto = "La llave del gimnasio de kinesiología tiene el código KIN-ROMERO-31.";
        long kinesiologia = sectores.findByCodigo("TRAUMATOLOGIA").orElseThrow().getId();
        long id = crearConTexto("Llave del gimnasio (fragmentos)", kinesiologia, texto);
        Map<String, Object> pedido = new HashMap<>();
        pedido.put("pregunta", texto);
        pedido.put("sectorId", kinesiologia);
        pedido.put("verTodo", true);
        pedido.put("rol", "DIRECCION");

        JsonNode delTerapista = cuerpo(mvc.perform(post(URL_FRAGMENTOS).header(HttpHeaders.AUTHORIZATION, bearer("terapista"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(pedido)))
                .andExpect(status().isOk()));
        assertThat(valores(delTerapista, "documentoId")).doesNotContain(id);

        // Control: quien sí puede verlo, con la misma pregunta, lo recibe.
        assertThat(valores(cuerpo(buscar("kinesio", texto).andExpect(status().isOk())), "documentoId")).contains(id);
    }

    @Test
    void laBusquedaSeValidaYRechazaDatosDePacienteSinVectorizar() throws Exception {
        int antes = embeddings.llamadas();
        buscar("terapista", "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("Escribí una pregunta"));
        buscar("terapista", "a".repeat(501))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("La pregunta puede tener hasta 500 caracteres"));
        buscar("terapista", "¿Cómo sigo con el paciente Pérez, DNI 30.123.456?")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value(DetectorDatosPersonales.MENSAJE));
        assertThat(embeddings.llamadas()).as("ni siquiera se vectoriza").isEqualTo(antes);
    }

    @Test
    void preguntasYBusquedasGastanElMismoLimiteYResponden429Igual() throws Exception {
        for (int i = 0; i < 3; i++) {
            preguntar("referente.mae", "pregunta número " + i).andExpect(status().isOk());
        }
        for (int i = 0; i < 2; i++) {
            buscar("referente.mae", "búsqueda número " + i).andExpect(status().isOk());
        }

        MockHttpServletResponse porBusqueda = buscar("referente.mae", "una más")
                .andExpect(status().isTooManyRequests()).andReturn().getResponse();
        MockHttpServletResponse porPregunta = preguntar("referente.mae", "una más")
                .andExpect(status().isTooManyRequests()).andReturn().getResponse();

        assertThat(mensaje(porBusqueda)).isEqualTo(MENSAJE_LIMITE).isEqualTo(mensaje(porPregunta));
        // Los dos traen Retry-After: segundos enteros y positivos, a lo sumo el minuto de la ventana.
        for (MockHttpServletResponse r : List.of(porBusqueda, porPregunta)) {
            assertThat(r.getHeader(HttpHeaders.RETRY_AFTER)).as("Retry-After").isNotNull().matches("[1-9][0-9]*");
            assertThat(Long.parseLong(r.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 60L);
        }
        // El límite es por usuario.
        buscar("maestranza", "otra persona").andExpect(status().isOk());
    }

    @Test
    void siGeminiSeQuedaSinCuotaLaBusquedaResponde503ConMensajeClaro() throws Exception {
        embeddings.fallarCon(new ProveedorIaException(Motivo.LIMITE_CUOTA, 429, 2, "RESOURCE_EXHAUSTED"));

        buscar("terapista", "¿Qué hago si falta personal?")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(AsistenteNoDisponibleException.MENSAJE));
    }

    // --- Ayudas ---

    private ResultActions buscar(String usuario, String pregunta) throws Exception {
        return mvc.perform(post(URL_FRAGMENTOS).header(HttpHeaders.AUTHORIZATION, bearer(usuario))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("pregunta", pregunta))));
    }

    private JsonNode cuerpo(ResultActions resultado) throws Exception {
        return json.readTree(resultado.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** El campo numérico de cada fragmento, en orden. */
    private static List<Long> valores(JsonNode cuerpo, String campo) {
        List<Long> valores = new ArrayList<>();
        cuerpo.get("fragmentos").forEach(f -> valores.add(f.get(campo).asLong()));
        return valores;
    }

    private String mensaje(MockHttpServletResponse respuesta) throws Exception {
        return json.readTree(respuesta.getContentAsString(StandardCharsets.UTF_8)).get("mensaje").asText();
    }

    private ResultActions preguntar(String usuario, String pregunta) throws Exception {
        return mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer(usuario))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("pregunta", pregunta))));
    }

    private long crearConTexto(String titulo, Long sectorId, String texto) {
        UsuarioAutenticado comunicacion = UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase("comunicacion").orElseThrow());
        long id = biblioteca.crear(new GuardarDocumentoRequest(titulo, null, CategoriaDocumento.PROTOCOLO,
                "/docs/prueba.pdf", sectorId, "1.0", null), comunicacion).id();
        biblioteca.guardarContenido(id, texto);
        return id;
    }

    private String bearer(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("token").asText();
    }
}
