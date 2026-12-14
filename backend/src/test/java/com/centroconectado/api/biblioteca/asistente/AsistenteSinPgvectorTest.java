package com.centroconectado.api.biblioteca.asistente;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.fasterxml.jackson.databind.ObjectMapper;

/** Sobre H2 (sin pgvector ni key) el asistente queda deshabilitado y la app sigue funcionando. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AsistenteSinPgvectorTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;

    @Test
    void elEstadoDiceDeshabilitadoYPreguntarResponde503ConMensajeClaro() throws Exception {
        String token = token("enfermero");

        mvc.perform(get("/api/biblioteca/asistente/estado").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.habilitado").value(false));

        mvc.perform(post("/api/biblioteca/asistente").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("pregunta", "¿Qué hago si falta personal?"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(AsistenteNoDisponibleException.MENSAJE));
    }

    @Test
    void laBusquedaDeFragmentosTambienResponde503ConMensajeClaro() throws Exception {
        mvc.perform(post("/api/biblioteca/asistente/fragmentos").header(HttpHeaders.AUTHORIZATION, token("enfermero"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("pregunta", "¿Qué hago si falta personal?"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value(AsistenteNoDisponibleException.MENSAJE));
    }

    private String token(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("token").asText();
    }
}
