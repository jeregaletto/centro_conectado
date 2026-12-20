package com.centroconectado.api.puesto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.CodigoAccesoInvalidoException;
import com.centroconectado.api.seed.DataSeeder;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.Usuario;
import com.centroconectado.api.usuarios.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Endpoint del código de acceso por área y lecturas de tareas y avance de un área ajena, con todo el contexto
 * (seguridad, manejador de errores, seed con el código de la demo en H2). Cada test crea sus propias personas y
 * usa su propia IP: los intentos fallidos de uno no bloquean a otro.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AccesoAreaApiTest {

    /** El de application.yml (app.demo.codigo-acceso-area), que el seed guarda hasheado en cada área. */
    private static final String CODIGO_DEMO = "123CENTRO";
    private static final String ENCABEZADO = "X-Acceso-Area";
    private static final AtomicInteger IPS = new AtomicInteger(1);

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

    private final String ip = "10.1.0." + IPS.getAndIncrement();

    @Test
    void sinCodigoEs403YNoDevuelveNadaDelAreaAjena() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        long pediatrica = sector("NEURO_PEDIATRICA").getId();

        for (String ruta : new String[] {"/api/puesto/tareas", "/api/puesto/avance"}) {
            String cuerpo = mvc.perform(get(ruta).param("sectorId", String.valueOf(pediatrica))
                            .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.mensaje").value(AccesoAreaService.SIN_ACCESO))
                    .andReturn().getResponse().getContentAsString();
            // Solo el error: ni tareas, ni personas, ni conteos.
            assertThat(json.readTree(cuerpo).fieldNames()).toIterable()
                    .containsExactlyInAnyOrder("timestamp", "status", "error", "mensaje", "path", "campos");
            assertThat(cuerpo).doesNotContain("material de juego");
        }
    }

    @Test
    void conElCodigoDeLaDemoEs200YDevuelveLasTareasYElAvanceDeEsaArea() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        long pediatrica = sector("NEURO_PEDIATRICA").getId();

        JsonNode desbloqueo = leer(desbloquear(token, pediatrica, CODIGO_DEMO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sectorId").value(pediatrica))
                .andExpect(jsonPath("$.sectorNombre").value("Neurorehabilitación · Pediátrica"))
                .andExpect(jsonPath("$.expiraEn").exists()));
        String acceso = desbloqueo.get("token").asText();

        JsonNode tareas = leer(mvc.perform(get("/api/puesto/tareas").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso))
                .andExpect(status().isOk()));
        assertThat(tareas.size()).isEqualTo(3);
        tareas.forEach(t -> assertThat(t.get("sector").get("id").asLong()).isEqualTo(pediatrica));

        mvc.perform(get("/api/puesto/avance").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void unProfesionalConElCodigoTambienVeElAreaAjena() throws Exception {
        String token = login(crear(Rol.PROFESIONAL, "NEURO_ADULTOS"));
        long pediatrica = sector("NEURO_PEDIATRICA").getId();
        mvc.perform(get("/api/puesto/tareas").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());

        String acceso = leer(desbloquear(token, pediatrica, CODIGO_DEMO).andExpect(status().isOk())).get("token").asText();

        mvc.perform(get("/api/puesto/tareas").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/api/puesto/avance").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        // Con el desbloqueo de otra persona, no: el token está atado a quien lo pidió.
        String otro = login(crear(Rol.PROFESIONAL, "NEURO_ADULTOS"));
        mvc.perform(get("/api/puesto/avance").param("sectorId", String.valueOf(pediatrica))
                        .header(HttpHeaders.AUTHORIZATION, bearer(otro)).header(ENCABEZADO, acceso))
                .andExpect(status().isForbidden());
    }

    @Test
    void conUnCodigoInvalidoEs403ConMensajeClaro() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        desbloquear(token, sector("NEURO_PEDIATRICA").getId(), "otro-codigo")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje").value(CodigoAccesoInvalidoException.MENSAJE))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void elDesbloqueoEsDeUnaSolaAreaYNoHabilitaEscribir() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        long pediatrica = sector("NEURO_PEDIATRICA").getId();
        String acceso = leer(desbloquear(token, pediatrica, CODIGO_DEMO).andExpect(status().isOk())).get("token").asText();

        mvc.perform(get("/api/puesto/tareas").param("sectorId", String.valueOf(sector("TRAUMATOLOGIA").getId()))
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso))
                .andExpect(status().isForbidden());

        Map<String, Object> tarea = new LinkedHashMap<>();
        tarea.put("sectorId", pediatrica);
        tarea.put("titulo", "Tarea que no se tiene que crear");
        tarea.put("icono", "check");
        tarea.put("frecuencia", "DIARIA");
        tarea.put("orden", 1);
        mvc.perform(post("/api/puesto/tareas").header(HttpHeaders.AUTHORIZATION, bearer(token)).header(ENCABEZADO, acceso)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(tarea)))
                .andExpect(status().isForbidden());
    }

    @Test
    void elDesbloqueoNoSirveComoTokenDeSesion() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        String acceso = leer(desbloquear(token, sector("NEURO_PEDIATRICA").getId(), CODIGO_DEMO)
                .andExpect(status().isOk())).get("token").asText();
        mvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(acceso)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void direccionYCalidadVenCualquierAreaSinCodigo() throws Exception {
        long pediatrica = sector("NEURO_PEDIATRICA").getId();
        for (String usuario : new String[] {"direccion", "comunicacion"}) {
            String token = login(usuario);
            mvc.perform(get("/api/puesto/tareas").param("sectorId", String.valueOf(pediatrica))
                            .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isOk());
            mvc.perform(get("/api/puesto/avance").param("sectorId", String.valueOf(pediatrica))
                            .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void elReferenteVeSuAreaSinCodigo() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_PEDIATRICA"));
        mvc.perform(get("/api/puesto/tareas").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void despuesDeCincoCodigosMalEs429ConRetryAfterPorElManejadorCentral() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        long pediatrica = sector("NEURO_PEDIATRICA").getId();
        for (int i = 0; i < 5; i++) {
            desbloquear(token, pediatrica, "mal-" + i).andExpect(status().isForbidden());
        }
        desbloquear(token, pediatrica, CODIGO_DEMO)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "600"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void sinCodigoEnElPedidoEs400() throws Exception {
        String token = login(crear(Rol.REFERENTE, "NEURO_ADULTOS"));
        mvc.perform(conIp(post("/api/puesto/acceso-area")).header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("sectorId", sector("NEURO_PEDIATRICA").getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.codigo").value("Ingresá el código de acceso"));
    }

    @Test
    void elHashDelCodigoNoSaleEnElDirectorioDeAreas() throws Exception {
        String cuerpo = mvc.perform(get("/api/sectores").header(HttpHeaders.AUTHORIZATION, bearer(login("direccion"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("codigoAcceso").doesNotContain("$2a$");
        assertThat(sector("NEURO_PEDIATRICA").getCodigoAccesoHash()).startsWith("$2a$");
    }

    private ResultActions desbloquear(String token, long sectorId, String codigo) throws Exception {
        return mvc.perform(conIp(post("/api/puesto/acceso-area")).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("sectorId", sectorId, "codigo", codigo))));
    }

    private MockHttpServletRequestBuilder conIp(MockHttpServletRequestBuilder pedido) {
        return pedido.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String crear(Rol rol, String codigoSector) {
        String nombre = "prueba." + UUID.randomUUID().toString().substring(0, 8);
        Usuario u = new Usuario(nombre, passwordEncoder.encode(DataSeeder.PASSWORD_DEMO), "Persona", "De prueba",
                "Profesional", rol, sector(codigoSector), LocalDateTime.now(clock));
        u.setDebeCambiarPassword(false);
        u.setAreaConfirmada(true);
        usuarios.save(u);
        return nombre;
    }

    private Sector sector(String codigo) {
        return sectores.findByCodigo(codigo).orElseThrow();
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
