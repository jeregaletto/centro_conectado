package com.centroconectado.api.biblioteca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.seed.DataSeeder;
import com.centroconectado.api.soporte.CanariosDemo;
import com.centroconectado.api.soporte.OraculoPermisos;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * GET /api/biblioteca con el predicado de permisos en el SQL (sobre H2; el mismo predicado contra PostgreSQL se
 * prueba en PermisosAsistenteIT). Cada usuario ve lo general y lo de su sector; Dirección y Calidad, todo; nadie
 * ve lo vencido ni lo dado de baja.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BibliotecaListadoPermisosTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private DocumentoRepository documentos;
    @Autowired private UsuarioRepository usuarios;
    @Autowired private SectorRepository sectores;
    @Autowired private Clock clock;

    /** Título del documento restringido del seed → su canario, para comparar con el mapa escrito a mano. */
    private static final Map<String, String> RESTRINGIDOS = Map.of(
            "Protocolo de cobertura de ausencias en turno noche", CanariosDemo.COBERTURA_NOCHE_ENF,
            "Protocolo de pase de guardia", CanariosDemo.PASE_GUARDIA_ENF,
            "Préstamo de equipos de rehabilitación", CanariosDemo.PRESTAMO_KIN,
            "Circuito de admisión y turnos", CanariosDemo.ADMISION_ADM,
            "Protocolo de residuos patogénicos", CanariosDemo.RESIDUOS_MAE);

    @Test
    void cadaUsuarioDelSeedVeLoGeneralYLoDeSuSectorYNadaMas() throws Exception {
        for (String usuario : CanariosDemo.usuarios()) {
            Set<String> titulos = titulos(listar(usuario, ""));

            assertThat(titulos).as(usuario).containsAll(CanariosDemo.DOCUMENTOS_GENERALES);
            Set<String> restringidosVistos = titulos.stream()
                    .filter(RESTRINGIDOS::containsKey).map(RESTRINGIDOS::get).collect(Collectors.toSet());
            assertThat(restringidosVistos).as(usuario).isEqualTo(CanariosDemo.VISIBLES_POR_USUARIO.get(usuario));
            assertThat(titulos).as(usuario)
                    .doesNotContain("Guardia de fin de semana 2025", "Manual del sistema de turnos anterior");
        }
    }

    @Test
    void elListadoCoincideConLaReglaDePermisosEnTodosLosDocumentosDeLaBase() throws Exception {
        LocalDateTime ahora = LocalDateTime.now(clock);
        List<Documento> todos = documentos.findAll();

        for (String usuario : CanariosDemo.usuarios()) {
            UsuarioAutenticado u = UsuarioAutenticado.de(usuarios.findByUsuarioIgnoreCase(usuario).orElseThrow());
            Set<Long> esperados = todos.stream()
                    .filter(d -> OraculoPermisos.puedeVer(u, d, ahora))
                    .map(Documento::getId)
                    .collect(Collectors.toSet());

            assertThat(ids(listar(usuario, ""))).as(usuario).isEqualTo(esperados);
        }
    }

    @Test
    void pedirOtroSectorPorParametroSoloAchicaNuncaAmplia() throws Exception {
        long kinesiologia = sectores.findByCodigo("TRAUMATOLOGIA").orElseThrow().getId();

        JsonNode delEnfermero = listar("terapista", "?sectorId=" + kinesiologia);
        assertThat(titulos(delEnfermero)).isNotEmpty().doesNotContainAnyElementsOf(RESTRINGIDOS.keySet());
        for (JsonNode d : delEnfermero) {
            assertThat(d.get("sector").isNull()).as(d.get("titulo").asText()).isTrue();
        }

        assertThat(titulos(listar("kinesio", "?sectorId=" + kinesiologia)))
                .contains("Préstamo de equipos de rehabilitación");
    }

    @Test
    void sinSesionNoHayListado() throws Exception {
        mvc.perform(get("/api/biblioteca")).andExpect(status().isUnauthorized());
    }

    // --- Ayudas ---

    private JsonNode listar(String usuario, String parametros) throws Exception {
        return json.readTree(mvc.perform(get("/api/biblioteca" + parametros)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(usuario)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static Set<String> titulos(JsonNode docs) {
        Set<String> titulos = new HashSet<>();
        docs.forEach(d -> titulos.add(d.get("titulo").asText()));
        return titulos;
    }

    private static Set<Long> ids(JsonNode docs) {
        Set<Long> ids = new HashSet<>();
        docs.forEach(d -> ids.add(d.get("id").asLong()));
        return ids;
    }

    private String login(String usuario) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("usuario", usuario, "password", DataSeeder.PASSWORD_DEMO))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("token").asText();
    }
}
