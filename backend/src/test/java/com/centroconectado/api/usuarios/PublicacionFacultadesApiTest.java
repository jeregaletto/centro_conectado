package com.centroconectado.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.seed.DataSeeder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Quién publica qué, de punta a punta: facultades asignadas por Gestión, leídas de la base en cada pedido, y la
 * moderación de Calidad. Cada test corre en una transacción que se deshace al final: el seed no cambia.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PublicacionFacultadesApiTest {

    private static final String SIN_PERMISO_ROL = "Tu rol no tiene permiso para esta acción.";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UsuarioRepository usuarios;

    @Autowired
    private SectorRepository sectores;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private Clock clock;

    // ---------- 403 sin permiso ----------

    @Test
    void sinFacultadesUnProfesionalNoPublicaNadaYLaPrimeraBarreraLoFrena() throws Exception {
        Usuario profesional = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        String token = login(profesional.getUsuario());

        aviso(token, "NOVEDAD", List.of())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje").value(SIN_PERMISO_ROL));
        evento(token, "CAPACITACION")
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.facultades").isEmpty())
                .andExpect(jsonPath("$.publicacion").isEmpty());
    }

    @Test
    void elReferenteNoPublicaCambiosDeHorario403ConMensajeClaro() throws Exception {
        String token = login("referente.neuro");
        long neuro = sectores.findByCodigo("NEURO_ADULTOS").orElseThrow().getId();

        aviso(token, "CAMBIO_HORARIO", List.of(neuro))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.mensaje").value("No podés publicar «Cambio de horario». Lo habilita la facultad "
                        + "«Publica cambios de horario», que asigna Gestión."));
        // Una novedad para su área, sí.
        aviso(token, "NOVEDAD", List.of(neuro)).andExpect(status().isCreated());
    }

    @Test
    void calidadSinLaFacultadNoPublicaCambiosDeHorario() throws Exception {
        aviso(login("comunicacion"), "CAMBIO_HORARIO", List.of()).andExpect(status().isForbidden());
    }

    // ---------- 201 con facultad ----------

    @Test
    void administracionConSuFacultadPublicaUnCambioDeHorarioATodoElCentro() throws Exception {
        String token = login("administracion");
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.facultades[0]").value("PUBLICA_CAMBIOS_HORARIO"))
                .andExpect(jsonPath("$.publicacion.length()").value(1))
                .andExpect(jsonPath("$.publicacion[0].tipo").value("CAMBIO_HORARIO"))
                .andExpect(jsonPath("$.publicacion[0].alcance").value("CENTRO"));

        aviso(token, "CAMBIO_HORARIO", List.of())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("CAMBIO_HORARIO"))
                .andExpect(jsonPath("$.sectores").isEmpty());
        // Su facultad no alcanza para otro tipo.
        aviso(token, "NOVEDAD", List.of()).andExpect(status().isForbidden());
    }

    @Test
    void docenciaPublicaCapacitacionesPeroNoReuniones() throws Exception {
        String token = login("docencia");
        evento(token, "CAPACITACION").andExpect(status().isCreated());
        evento(token, "REUNION").andExpect(status().isForbidden());
    }

    // ---------- Asignar y quitar: solo Gestión, con auditoría ----------

    @Test
    void gestionAsignaYQuitaFacultadesYRigeEnseguidaSinVolverAEntrar() throws Exception {
        Usuario persona = crear(Rol.ADMINISTRATIVO, "ADMINISTRACION");
        String tokenPersona = login(persona.getUsuario());
        String tokenGestion = login("direccion");

        evento(tokenPersona, "CAPACITACION").andExpect(status().isForbidden());

        facultades(tokenGestion, persona.getId(), List.of("PUBLICA_CAPACITACIONES"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facultades[0]").value("PUBLICA_CAPACITACIONES"));
        // El mismo token de antes: las facultades no viajan en el JWT, se leen de la base.
        evento(tokenPersona, "CAPACITACION").andExpect(status().isCreated());

        facultades(tokenGestion, persona.getId(), List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facultades").isEmpty());
        evento(tokenPersona, "CAPACITACION").andExpect(status().isForbidden());

        // El listado de Gestión trae las facultades de cada persona.
        JsonNode listado = getJson("/api/admin/usuarios", tokenGestion);
        for (JsonNode u : listado) {
            if (u.get("usuario").asText().equals("administracion")) {
                assertThat(u.get("facultades").size()).isEqualTo(1);
                assertThat(u.get("facultades").get(0).asText()).isEqualTo("PUBLICA_CAMBIOS_HORARIO");
            }
        }

        // Auditoría: quién asignó o quitó cada facultad y cuándo, lo más reciente primero.
        JsonNode auditoria = getJson("/api/admin/usuarios/" + persona.getId() + "/facultades/auditoria", tokenGestion);
        assertThat(auditoria.size()).isEqualTo(2);
        assertThat(auditoria.get(0).get("accion").asText()).isEqualTo("QUITADA");
        assertThat(auditoria.get(1).get("accion").asText()).isEqualTo("ASIGNADA");
        assertThat(auditoria.findValuesAsText("facultad")).containsOnly("PUBLICA_CAPACITACIONES");
        assertThat(auditoria.findValuesAsText("actor")).containsOnly("Laura Méndez");
        assertThat(auditoria.get(0).get("fecha").isNull()).isFalse();
    }

    @Test
    void asignarLasMismasFacultadesNoDejaLineasDeAuditoria() throws Exception {
        String tokenGestion = login("comunicacion");
        long admin = usuarios.findByUsuarioIgnoreCase("administracion").orElseThrow().getId();
        int antes = getJson("/api/admin/usuarios/" + admin + "/facultades/auditoria", tokenGestion).size();

        facultades(tokenGestion, admin, List.of("PUBLICA_CAMBIOS_HORARIO")).andExpect(status().isOk());

        assertThat(getJson("/api/admin/usuarios/" + admin + "/facultades/auditoria", tokenGestion).size())
                .isEqualTo(antes);
    }

    @Test
    void quienNoEsGestionNoAsignaFacultadesNiSiquieraASiMismo() throws Exception {
        Usuario persona = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        String tokenPersona = login(persona.getUsuario());

        facultades(login("referente.neuro"), persona.getId(), List.of("PUBLICA_URGENTES"))
                .andExpect(status().isForbidden());
        facultades(tokenPersona, persona.getId(), List.of("PUBLICA_URGENTES"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/usuarios/" + persona.getId() + "/facultades/auditoria")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenPersona)))
                .andExpect(status().isForbidden());
        aviso(tokenPersona, "URGENTE", List.of()).andExpect(status().isForbidden());
    }

    @Test
    void lasFacultadesDeDireccionSoloLasCambiaDireccion() throws Exception {
        long direccion = usuarios.findByUsuarioIgnoreCase("direccion").orElseThrow().getId();
        facultades(login("comunicacion"), direccion, List.of("PUBLICA_URGENTES"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sinListaDeFacultadesEs400() throws Exception {
        Usuario persona = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        mvc.perform(put("/api/admin/usuarios/" + persona.getId() + "/facultades")
                        .header(HttpHeaders.AUTHORIZATION, bearer(login("direccion")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.facultades").exists());
    }

    // ---------- Moderación (MODERAR_AVISOS) ----------

    @Test
    void calidadModeraUnAvisoAjenoQueNoPodriaPublicarYElReferenteNo() throws Exception {
        String tokenAdmin = login("administracion");
        long avisoId = json.readTree(aviso(tokenAdmin, "CAMBIO_HORARIO", List.of())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        String tokenCalidad = login("comunicacion");

        // Lo ve entre lo publicado de todo el Centro y lo renueva, aunque no puede publicar ese tipo.
        assertThat(getJson("/api/avisos/publicados", tokenCalidad).findValuesAsText("id"))
                .contains(String.valueOf(avisoId));
        mvc.perform(post("/api/avisos/" + avisoId + "/renovar").header(HttpHeaders.AUTHORIZATION, bearer(tokenCalidad)))
                .andExpect(status().isOk());

        // El referente no modera lo ajeno.
        mvc.perform(delete("/api/avisos/" + avisoId).header(HttpHeaders.AUTHORIZATION, bearer(login("referente.neuro"))))
                .andExpect(status().isForbidden());

        // Calidad lo baja.
        mvc.perform(delete("/api/avisos/" + avisoId).header(HttpHeaders.AUTHORIZATION, bearer(tokenCalidad)))
                .andExpect(status().isNoContent());
    }

    @Test
    void quienPerdioLaFacultadNoRenuevaLoQuePublicoPeroLoPuedeBajar() throws Exception {
        Usuario persona = crear(Rol.ADMINISTRATIVO, "ADMINISTRACION");
        String tokenPersona = login(persona.getUsuario());
        String tokenGestion = login("direccion");
        facultades(tokenGestion, persona.getId(), List.of("PUBLICA_CAMBIOS_HORARIO", "PUBLICA_URGENTES"))
                .andExpect(status().isOk());
        long avisoId = json.readTree(aviso(tokenPersona, "CAMBIO_HORARIO", List.of())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asLong();

        // Le queda otra facultad (pasa la primera barrera), pero ya no la de cambios de horario.
        facultades(tokenGestion, persona.getId(), List.of("PUBLICA_URGENTES")).andExpect(status().isOk());
        mvc.perform(post("/api/avisos/" + avisoId + "/renovar").header(HttpHeaders.AUTHORIZATION, bearer(tokenPersona)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/avisos/" + avisoId).header(HttpHeaders.AUTHORIZATION, bearer(tokenPersona)))
                .andExpect(status().isNoContent());
    }

    // ---------- helpers ----------

    private ResultActions aviso(String token, String tipo, List<Long> sectorIds) throws Exception {
        return mvc.perform(post("/api/avisos").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("titulo", "Aviso de prueba", "cuerpo", "Texto de prueba",
                        "tipo", tipo, "sectorIds", sectorIds,
                        // Obligatorio en los cambios de horario; en los demás tipos se ignora.
                        "rigeDesde", LocalDate.now(clock).plusDays(1).toString()))));
    }

    private ResultActions evento(String token, String tipo) throws Exception {
        LocalDateTime inicio = LocalDateTime.now(clock).plusDays(3).withHour(10).withMinute(0).withSecond(0).withNano(0);
        return mvc.perform(post("/api/agenda").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("titulo", "Evento de prueba", "tipo", tipo,
                        "inicio", inicio.toString(), "fin", inicio.plusHours(1).toString(), "sectorIds", List.of()))));
    }

    private ResultActions facultades(String token, long usuarioId, List<String> facultades) throws Exception {
        return mvc.perform(put("/api/admin/usuarios/" + usuarioId + "/facultades")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("facultades", facultades))));
    }

    private Usuario crear(Rol rol, String codigoSector) {
        String nombre = "prueba." + UUID.randomUUID().toString().substring(0, 8);
        Usuario u = new Usuario(nombre, passwordEncoder.encode(DataSeeder.PASSWORD_DEMO), "Persona", "De prueba",
                "Puesto de prueba", rol, sectores.findByCodigo(codigoSector).orElseThrow(), LocalDateTime.now(clock));
        u.setDebeCambiarPassword(false);
        u.setAreaConfirmada(true);
        return usuarios.save(u);
    }

    private JsonNode getJson(String url, String token) throws Exception {
        return json.readTree(mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(token)))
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

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
