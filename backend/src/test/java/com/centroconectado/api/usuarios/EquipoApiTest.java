package com.centroconectado.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.centroconectado.api.seed.DataSeeder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Pantallas del paso 3 que sirve el backend: «A quién acudir» de Equipo, los contadores de los accesos de Inicio y
 * el documento «Valores del Centro» de la Biblioteca. Solo lecturas: el seed no cambia.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EquipoApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void aQuienAcudirTieneLasSeisFilasDelPdfEnOrden() throws Exception {
        JsonNode filas = getJson("/api/a-quien-acudir", login("terapista"));

        List<String> temas = new ArrayList<>();
        filas.forEach(f -> temas.add(f.get("tema").asText()));
        assertThat(temas).containsExactly("Cambio de horario o de turno", "Duda sobre un protocolo",
                "Capacitación o docencia", "Una sala o un equipo que no funciona", "Una inquietud sobre el trabajo",
                "Una queja o sugerencia");
        assertThat(filas.get(0).get("sector").get("codigo").asText()).isEqualTo("ADMINISTRACION");
        assertThat(filas.get(1).get("sector").get("codigo").asText()).isEqualTo("CALIDAD");
        assertThat(filas.get(2).get("sector").get("codigo").asText()).isEqualTo("DICAD");
        assertThat(filas.get(2).get("contacto").get("nombre").asText()).isEqualTo("Lucía Herrera");
        assertThat(filas.get(3).get("sector").get("codigo").asText()).isEqualTo("MANTENIMIENTO");

        JsonNode queja = filas.get(5);
        assertThat(queja.get("destino").asText()).isEqualTo("Buzón");
        assertThat(queja.get("enlace").asText()).isEqualTo("/buzon");
        assertThat(queja.get("sector").isNull()).isTrue();
    }

    @Test
    void laInquietudVaAlReferenteDelAreaDeQuienConsulta() throws Exception {
        JsonNode deTerapista = getJson("/api/a-quien-acudir", login("terapista")).get(4);
        assertThat(deTerapista.get("areaPropia").asBoolean()).isTrue();
        assertThat(deTerapista.get("sector").get("codigo").asText()).isEqualTo("NEURO_ADULTOS");
        assertThat(deTerapista.get("contacto").get("nombre").asText()).isEqualTo("Marta Gómez");

        JsonNode deKinesio = getJson("/api/a-quien-acudir", login("kinesio")).get(4);
        assertThat(deKinesio.get("sector").get("codigo").asText()).isEqualTo("TRAUMATOLOGIA");
        assertThat(deKinesio.get("contacto").get("nombre").asText()).isEqualTo("Sergio Paz");
    }

    @Test
    void inicioTraeElBuzonSinResponderSoloParaQuienLoGestiona() throws Exception {
        assertThat(getJson("/api/inicio", login("direccion")).get("buzonSinResponder").isNumber()).isTrue();
        assertThat(getJson("/api/inicio", login("terapista")).get("buzonSinResponder").isNull()).isTrue();
        assertThat(getJson("/api/inicio", login("maestranza")).get("buzonSinResponder").isNull()).isTrue();
    }

    @Test
    void losValoresDelCentroLosVenTodosYNoSeIndexan() throws Exception {
        for (String usuario : List.of("maestranza", "terapista", "kinesio", "direccion", "docencia")) {
            JsonNode valores = null;
            for (JsonNode d : getJson("/api/biblioteca", login(usuario))) {
                if ("Valores del Centro".equals(d.get("titulo").asText())) {
                    valores = d;
                }
            }
            assertThat(valores).as(usuario).isNotNull();
            assertThat(valores.get("categoria").asText()).isEqualTo("INSTITUCIONAL");
            assertThat(valores.get("sector").isNull()).isTrue();
            assertThat(valores.get("tieneContenido").asBoolean()).isFalse();
            // Entre 4 y 5 valores, de una o dos líneas cada uno, en la descripción.
            String[] lineas = valores.get("descripcion").asText().split("\n");
            assertThat(lineas.length).isBetween(4, 5);
            assertThat(valores.get("descripcion").asText().length()).isLessThanOrEqualTo(500);

            // Tiene PDF propio, como el resto de los documentos institucionales: «Abrir» no puede dar 404.
            assertThat(valores.get("tienePdf").asBoolean()).isTrue();
            mvc.perform(get("/api/biblioteca/documentos/" + valores.get("id").asLong() + "/pdf")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(usuario)))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF));
        }
    }

    private JsonNode getJson(String url, String token) throws Exception {
        return json.readTree(mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private String login(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("token").asText();
    }
}
