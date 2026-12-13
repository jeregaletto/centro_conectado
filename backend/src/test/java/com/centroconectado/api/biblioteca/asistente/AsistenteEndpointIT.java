package com.centroconectado.api.biblioteca.asistente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * POST /api/biblioteca/asistente de punta a punta (HTTP → permisos en PostgreSQL + pgvector → modelo falso).
 * Ningún test llama a Gemini.
 */
@SpringBootTest(properties = {AsistenteConPgvector.ALMACEN, AsistenteConPgvector.KEY_FICTICIA})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AsistenteConPgvector.class)
class AsistenteEndpointIT {

    private static final String URL = "/api/biblioteca/asistente";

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

        preguntar("enfermero", "¿La heladera de vacunas se controla a las 8 y a las 20 horas?")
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
        preguntar("enfermero", "Receta de empanadas salteñas al horno")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.encontrado").value(false))
                .andExpect(jsonPath("$.respuesta").value(AsistenteService.SIN_RESPUESTA))
                .andExpect(jsonPath("$.fuentes.length()").value(0));
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void laPreguntaSeValidaEnSuCampoAntesDeLlamarANada() throws Exception {
        int antes = embeddings.llamadas();
        preguntar("enfermero", "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("Escribí una pregunta"));
        preguntar("enfermero", "a".repeat(501))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value("La pregunta puede tener hasta 500 caracteres"));
        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer("enfermero"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(embeddings.llamadas()).isEqualTo(antes);
    }

    @Test
    void unaPreguntaConDatosDePacienteSeRechazaSinSalirDelServidor() throws Exception {
        int antes = embeddings.llamadas();
        preguntar("enfermero", "¿Cómo sigo con el paciente Pérez, DNI 30.123.456?")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.pregunta").value(DetectorDatosPersonales.MENSAJE));
        assertThat(embeddings.llamadas()).as("ni siquiera se vectoriza").isEqualTo(antes);
        assertThat(llm.llamadas()).isEmpty();
    }

    @Test
    void losCamposExtraDelPedidoNoCambianElAlcance() throws Exception {
        String texto = "El armario de equipos se abre con el código KIN-SAUCE-77.";
        crearConTexto("Armario de kinesiología (endpoint)", sectores.findByCodigo("KINESIOLOGIA").orElseThrow().getId(),
                texto);
        Map<String, Object> cuerpo = new HashMap<>();
        cuerpo.put("pregunta", texto);
        cuerpo.put("sectorId", sectores.findByCodigo("KINESIOLOGIA").orElseThrow().getId());
        cuerpo.put("verTodo", true);
        cuerpo.put("rol", "DIRECCION");

        mvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, bearer("enfermero"))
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

        preguntar("enfermero", "¿Qué hago si falta personal?")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(AsistenteNoDisponibleException.MENSAJE));
    }

    // --- Ayudas ---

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
