package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.seed.DataSeeder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Endpoints de texto para el asistente sobre H2: acá no hay pgvector, así que el asistente está
 * deshabilitado y el texto queda PENDIENTE. El resto de la biblioteca funciona igual.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BibliotecaContenidoTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void quienGestionaCargaTextoQuedaPendienteSinAsistenteYPuedeQuitarlo() throws Exception {
        String token = login("comunicacion");
        long id = crearDocumento(token, "Contenido de prueba H2");

        mvc.perform(put("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("texto", "  Paso 1. Avisar al referente.  "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.texto").value("Paso 1. Avisar al referente."))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.fragmentos").value(0))
                .andExpect(jsonPath("$.asistenteHabilitado").value(false));

        mvc.perform(get("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.titulo").value("Contenido de prueba H2"))
                .andExpect(jsonPath("$.texto").value("Paso 1. Avisar al referente."));

        mvc.perform(put("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.texto").isEmpty())
                .andExpect(jsonPath("$.estado").value("SIN_CONTENIDO"));
    }

    @Test
    void quienNoGestionaLaBibliotecaNoVeNiCargaTexto() throws Exception {
        long id = crearDocumento(login("direccion"), "Solo para gestores");

        for (String usuario : new String[] {"terapista", "referente.neuro", "maestranza"}) {
            String token = login(usuario);
            mvc.perform(get("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isForbidden());
            mvc.perform(put("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"texto\":\"intento\"}"))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/biblioteca/" + id + "/contenido/reindexar")
                            .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/biblioteca/" + id + "/contenido")).andExpect(status().isUnauthorized());
    }

    @Test
    void unTextoDemasiadoLargoSeRechazaEnSuCampo() throws Exception {
        String token = login("comunicacion");
        long id = crearDocumento(token, "Texto largo");

        // MockMvc usa Locale.ENGLISH por defecto; un navegador en castellano manda es-AR.
        mvc.perform(put("/api/biblioteca/" + id + "/contenido").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("texto", "a".repeat(200_001)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.texto").value("el tamaño debe estar entre 0 y 200000"));
    }

    @Test
    void reindexarSinAsistenteResponde503ConMensajeClaro() throws Exception {
        String token = login("comunicacion");
        long id = crearDocumento(token, "Reindexar en H2");

        String mensaje = json.readTree(mvc.perform(post("/api/biblioteca/" + id + "/contenido/reindexar")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString()).get("mensaje").asText();
        assertThat(mensaje).startsWith("El asistente no está disponible").isNotEqualTo(AsistenteNoDisponibleException.MENSAJE);
    }

    @Test
    void elListadoIndicaSiCadaDocumentoTieneTextoYElEstadoDeSuIndice() throws Exception {
        JsonNode docs = getJson("/api/biblioteca", login("direccion"));

        JsonNode reglamento = porTitulo(docs, "Reglamento interno básico");
        assertThat(reglamento.get("tieneContenido").asBoolean()).isTrue();
        assertThat(reglamento.get("indexacion").asText()).isEqualTo("PENDIENTE");
        assertThat(reglamento.get("version").asText()).isEqualTo("3.2");

        JsonNode mision = porTitulo(docs, "Misión, visión y valores");
        assertThat(mision.get("tieneContenido").asBoolean()).isFalse();
        assertThat(mision.get("indexacion").asText()).isEqualTo("SIN_CONTENIDO");

        // El vencido y el dado de baja del seed no se listan.
        for (JsonNode d : docs) {
            assertThat(d.get("titulo").asText())
                    .isNotIn("Guardia de fin de semana 2025", "Manual del sistema de turnos anterior");
        }
    }

    // --- Ayudas ---

    private long crearDocumento(String token, String titulo) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("titulo", titulo);
        body.put("descripcion", null);
        body.put("categoria", "PROTOCOLO");
        body.put("url", "/docs/prueba.pdf");
        body.put("sectorId", null);
        body.put("version", "1.0");
        body.put("vigenteHasta", null);
        String res = mvc.perform(post("/api/biblioteca").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    private static JsonNode porTitulo(JsonNode docs, String titulo) {
        for (JsonNode d : docs) {
            if (d.get("titulo").asText().equals(titulo)) {
                return d;
            }
        }
        throw new AssertionError("No está el documento " + titulo);
    }

    private String login(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("token").asText();
    }

    private JsonNode getJson(String url, String token) throws Exception {
        return json.readTree(mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
