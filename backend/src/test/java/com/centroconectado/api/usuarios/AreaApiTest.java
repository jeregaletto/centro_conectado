package com.centroconectado.api.usuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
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

import com.centroconectado.api.notificaciones.NotificacionRepository;
import com.centroconectado.api.notificaciones.TipoNotificacion;
import com.centroconectado.api.seed.DataSeeder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Elección del área por la propia persona y sus barreras. Cada test crea sus propias personas y corre en una
 * transacción que se deshace al final: no cambia el seed que usan los demás tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AreaApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UsuarioRepository usuarios;

    @Autowired
    private SectorRepository sectores;

    @Autowired
    private CambioAreaRepository cambios;

    @Autowired
    private NotificacionRepository notificaciones;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private Clock clock;

    @Test
    void elIngresanteConfirmaSuAreaYEsoNoCuentaComoCambio() throws Exception {
        String token = login("ingresante");
        long pediatrica = sector("NEURO_PEDIATRICA").getId();
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.areaConfirmada").value(false));

        JsonNode confirmado = json.readTree(elegir(token, pediatrica)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(confirmado.get("usuario").get("areaConfirmada").asBoolean()).isTrue();
        assertThat(confirmado.get("usuario").get("sector").get("codigo").asText()).isEqualTo("NEURO_PEDIATRICA");

        // Confirmar no gasta el cambio del día: puede elegir otra área enseguida.
        elegir(confirmado.get("token").asText(), sector("CENTRO_DE_DIA").getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.sector.codigo").value("CENTRO_DE_DIA"));
    }

    @Test
    void cambiarDeAreaInvalidaElTokenViejoYDevuelveUnoConElAreaNueva() throws Exception {
        Usuario u = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        String viejo = login(u.getUsuario());

        String nuevo = json.readTree(elegir(viejo, sector("TRAUMATOLOGIA").getId())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("token").asText();

        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(viejo)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(nuevo)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sector.codigo").value("TRAUMATOLOGIA"));

        assertThat(cambios.findByUsuarioIdOrderByCambiadoEnDesc(u.getId()))
                .singleElement()
                .satisfies(c -> {
                    assertThat(c.getSectorAnterior().getCodigo()).isEqualTo("NEURO_ADULTOS");
                    assertThat(c.getSectorNuevo().getCodigo()).isEqualTo("TRAUMATOLOGIA");
                    assertThat(c.getOrigen()).isEqualTo(OrigenCambioArea.PERSONA);
                });
    }

    @Test
    void lasAreasDeConduccionNoSeEligen() throws Exception {
        String token = login(crear(Rol.PROFESIONAL, "NEURO_ADULTOS").getUsuario());
        for (String codigo : new String[] {"DIRECCION", "SUBGERENCIA", "CALIDAD", "DICAD"}) {
            elegir(token, sector(codigo).getId())
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.mensaje").value(sector(codigo).getNombre()
                            + " la asigna Gestión. Pedile el cambio a Dirección o a Calidad"));
        }
    }

    @Test
    void direccionYCalidadNoCambianSuAreaSolas() throws Exception {
        long trauma = sector("TRAUMATOLOGIA").getId();
        elegir(login("direccion"), trauma).andExpect(status().isForbidden());
        elegir(login("comunicacion"), trauma).andExpect(status().isForbidden());
    }

    @Test
    void soloUnCambioCada24Horas() throws Exception {
        Usuario u = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        u.setAreaCambiadaEn(LocalDateTime.now(clock).minusHours(23));
        String token = login(u.getUsuario());

        elegir(token, sector("CARDIOLOGIA").getId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.mensaje").value(org.hamcrest.Matchers.startsWith("Ya cambiaste de área hace poco")));

        u.setAreaCambiadaEn(LocalDateTime.now(clock).minusHours(25));
        elegir(token, sector("CARDIOLOGIA").getId()).andExpect(status().isOk());
    }

    @Test
    void unReferenteQueSeVaDeSuAreaDejaDeSerReferenteYSeAvisaAlReferenteDelAreaNueva() throws Exception {
        Usuario ref = crear(Rol.REFERENTE, "SUELO_PELVICO");
        Sector suelo = sector("SUELO_PELVICO");
        suelo.setReferente(ref);
        String token = login(ref.getUsuario());

        elegir(token, sector("TRAUMATOLOGIA").getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.rol").value("PROFESIONAL"))
                .andExpect(jsonPath("$.usuario.permisos").isEmpty());

        assertThat(sector("SUELO_PELVICO").getReferente()).isNull();
        Usuario refTrauma = usuarios.findByUsuarioIgnoreCase("referente.trauma").orElseThrow();
        assertThat(notificaciones.findAll())
                .anySatisfy(n -> {
                    assertThat(n.getUsuario().getId()).isEqualTo(refTrauma.getId());
                    assertThat(n.getTipo()).isEqualTo(TipoNotificacion.CAMBIO_AREA);
                    assertThat(n.getTitulo()).contains(ref.getNombreCompleto());
                });
    }

    @Test
    void yaEstaEnEsaArea() throws Exception {
        String token = login(crear(Rol.PROFESIONAL, "NEURO_ADULTOS").getUsuario());
        elegir(token, sector("NEURO_ADULTOS").getId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.mensaje").value("Ya estás en Neurorehabilitación · Adultos"));
    }

    @Test
    void sinAreaElegidaEs400() throws Exception {
        String token = login(crear(Rol.PROFESIONAL, "NEURO_ADULTOS").getUsuario());
        mvc.perform(put("/api/auth/area").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.sectorId").value("Elegí tu área"));
    }

    @Test
    void cuandoGestionCambiaElAreaElTokenViejoDejaDeValer() throws Exception {
        Usuario u = crear(Rol.PROFESIONAL, "NEURO_ADULTOS");
        String viejo = login(u.getUsuario());
        Map<String, Object> cuerpo = Map.of("nombre", u.getNombre(), "apellido", u.getApellido(),
                "puesto", u.getPuesto(), "rol", "PROFESIONAL", "sectorId", sector("CET").getId(), "activo", true);

        mvc.perform(put("/api/admin/usuarios/" + u.getId()).header(HttpHeaders.AUTHORIZATION, bearer(login("direccion")))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(cuerpo)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(viejo)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(login(u.getUsuario()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sector.codigo").value("CET"));
        assertThat(cambios.findByUsuarioIdOrderByCambiadoEnDesc(u.getId()))
                .singleElement()
                .satisfies(c -> assertThat(c.getOrigen()).isEqualTo(OrigenCambioArea.GESTION));
    }

    @Test
    void elDirectorioListaLasVeinteAreasConSuTipoYGrupo() throws Exception {
        JsonNode lista = json.readTree(mvc.perform(get("/api/sectores")
                        .header(HttpHeaders.AUTHORIZATION, bearer(login("maestranza"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(lista).hasSize(20);
        assertThat(lista.get(0).get("codigo").asText()).isEqualTo("NEURO_ADULTOS");
        long asistenciales = 0;
        long seleccionables = 0;
        for (JsonNode s : lista) {
            if (s.get("tipo").asText().equals("ASISTENCIAL")) asistenciales++;
            if (s.get("seleccionable").asBoolean()) seleccionables++;
            if (s.get("codigo").asText().equals("TRAUMATOLOGIA")) {
                assertThat(s.get("grupo").asText()).isEqualTo("Reh. física y consultorios");
            }
        }
        assertThat(asistenciales).isEqualTo(13);
        assertThat(seleccionables).isEqualTo(16);
    }

    private Usuario crear(Rol rol, String codigoSector) {
        String nombre = "prueba." + UUID.randomUUID().toString().substring(0, 8);
        Usuario u = new Usuario(nombre, passwordEncoder.encode(DataSeeder.PASSWORD_DEMO), "Persona", "De prueba",
                "Profesional", rol, sector(codigoSector), LocalDateTime.now(clock));
        u.setDebeCambiarPassword(false);
        u.setAreaConfirmada(true);
        return usuarios.save(u);
    }

    private Sector sector(String codigo) {
        return sectores.findByCodigo(codigo).orElseThrow();
    }

    private ResultActions elegir(String token, long sectorId) throws Exception {
        return mvc.perform(put("/api/auth/area").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("sectorId", sectorId))));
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
