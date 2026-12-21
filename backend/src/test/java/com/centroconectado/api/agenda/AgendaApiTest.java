package com.centroconectado.api.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.avisos.AvisoService;
import com.centroconectado.api.seed.DataSeeder;
import com.centroconectado.api.usuarios.SectorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * La Agenda de punta a punta sobre H2 y el seed: filtro «Mi sector» / «Todo el Centro» aplicado en el backend,
 * ateneos con las reglas de quién publica qué, cambios de horario derivados del aviso y la reunión semanal del
 * equipo de gestión. Cada test corre en una transacción que se deshace al final: el seed no cambia.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AgendaApiTest {

    private static final String REUNION_NEURO = "Reunión de equipo de Neurorehabilitación Adultos";
    private static final String ATENEO_NEURO = "Ateneo: novedades en rehabilitación de la marcha";
    private static final String CAMBIO_NEURO = "Cambio de horario en Neurorehabilitación Adultos";
    private static final String CAPACITACION_GENERAL = "Capacitación: lavado de manos";
    private static final String DESAYUNO_GENERAL = "Desayuno de bienvenida";
    private static final String CAMBIO_GENERAL = "Recepción abre a las 7:00";
    private static final String REUNION_GESTION = "Reunión del equipo de gestión";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private SectorRepository sectores;

    @Autowired
    private EventoRepository eventos;

    @Autowired
    private Clock clock;

    // ---------- Filtro: Mi sector (por defecto) y Todo el Centro ----------

    @Test
    void sinAlcanceEsMiSectorYSoloTraeLoDirigidoAMiArea() throws Exception {
        List<String> titulos = titulos(agenda(login("terapista"), null, null, null));

        assertThat(titulos).contains(REUNION_NEURO, ATENEO_NEURO, CAMBIO_NEURO)
                .doesNotContain(CAPACITACION_GENERAL, DESAYUNO_GENERAL, CAMBIO_GENERAL, REUNION_GESTION);
    }

    @Test
    void todoElCentroSumaLoGeneralPeroNuncaLoDeOtrasAreas() throws Exception {
        long trauma = sectorId("TRAUMATOLOGIA");
        LocalDate manana = hoy().plusDays(1);
        evento(login("referente.trauma"), "REUNION", "Reunión de Traumatología", List.of(trauma))
                .andExpect(status().isCreated());
        aviso(login("administracion"), "CAMBIO_HORARIO", "Traumatología cambia de turno", List.of(trauma), manana)
                .andExpect(status().isCreated());

        String terapista = login("terapista");
        List<String> centro = titulos(agenda(terapista, "CENTRO", null, null));
        assertThat(centro).contains(REUNION_NEURO, ATENEO_NEURO, CAMBIO_NEURO, CAPACITACION_GENERAL, DESAYUNO_GENERAL,
                CAMBIO_GENERAL);
        assertThat(centro).doesNotContain("Reunión de Traumatología", "Traumatología cambia de turno", REUNION_GESTION);
        assertThat(titulos(agenda(terapista, "SECTOR", null, null)))
                .doesNotContain("Reunión de Traumatología", "Traumatología cambia de turno");

        List<String> kinesio = titulos(agenda(login("kinesio"), "SECTOR", null, null));
        assertThat(kinesio).contains("Reunión de Traumatología", "Traumatología cambia de turno")
                .doesNotContain(REUNION_NEURO, ATENEO_NEURO, CAMBIO_NEURO, CAPACITACION_GENERAL);
    }

    @Test
    void unAlcanceInvalidoEs400() throws Exception {
        mvc.perform(get("/api/agenda").param("alcance", "OTRO_SECTOR")
                        .header(HttpHeaders.AUTHORIZATION, bearer(login("terapista"))))
                .andExpect(status().isBadRequest());
    }

    // ---------- Ateneo: igual que eventos y reuniones ----------

    @Test
    void elReferentePublicaUnAteneoParaSuAreaYOtraAreaNoLoVe() throws Exception {
        long neuro = sectorId("NEURO_ADULTOS");
        evento(login("referente.neuro"), "ATENEO", "Ateneo de prueba", List.of(neuro))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("ATENEO"))
                .andExpect(jsonPath("$.origen").value("EVENTO"));

        assertThat(titulos(agenda(login("terapista"), "SECTOR", null, null))).contains("Ateneo de prueba");
        assertThat(titulos(agenda(login("kinesio"), "CENTRO", null, null))).doesNotContain("Ateneo de prueba");
    }

    @Test
    void elAteneoLoHabilitaLaFacultadDeNovedadesYUnProfesionalNoLoPublica() throws Exception {
        evento(login("comunicacion"), "ATENEO", "Ateneo general", List.of()).andExpect(status().isCreated());
        evento(login("terapista"), "ATENEO", "Ateneo no permitido", List.of()).andExpect(status().isForbidden());
        evento(login("administracion"), "ATENEO", "Ateneo no permitido", List.of())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje").value("No podés publicar «Ateneo». Lo habilita la facultad "
                        + "«Publica novedades y protocolos», que asigna Gestión."));
    }

    // ---------- Cambio de horario: derivado del aviso, sin duplicar ----------

    @Test
    void unCambioDeHorarioSinFechaDeInicioEs400() throws Exception {
        aviso(login("administracion"), "CAMBIO_HORARIO", "Sin fecha", List.of(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos.rigeDesde").value(AvisoService.MENSAJE_RIGE_DESDE));
    }

    @Test
    void elCambioDeHorarioApareceElDiaQueRigeYSeVaConElAviso() throws Exception {
        String admin = login("administracion");
        LocalDate dia = hoy().plusDays(5);
        long eventosAntes = eventos.count();
        JsonNode aviso = json.readTree(aviso(admin, "CAMBIO_HORARIO", "Nuevo horario de la tarde", List.of(), dia)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rigeDesde").value(dia.toString()))
                .andReturn().getResponse().getContentAsString());
        long avisoId = aviso.get("id").asLong();

        JsonNode entrada = buscar(agenda(login("kinesio"), "CENTRO", dia, dia), "Nuevo horario de la tarde");
        assertThat(entrada.get("origen").asText()).isEqualTo("CAMBIO_HORARIO");
        assertThat(entrada.get("avisoId").asLong()).isEqualTo(avisoId);
        assertThat(entrada.get("id").isNull()).isTrue();
        assertThat(entrada.get("soloLectura").asBoolean()).isTrue();
        assertThat(entrada.get("todoElDia").asBoolean()).isTrue();
        assertThat(entrada.get("enlace").asText()).isEqualTo(AvisoService.linkDe(avisoId));
        assertThat(entrada.get("inicio").asText()).startsWith(dia.toString());
        // Ni el día anterior ni en la tabla de eventos: se deriva del aviso, no se copia.
        assertThat(titulos(agenda(login("kinesio"), "CENTRO", dia.minusDays(1), dia.minusDays(1))))
                .doesNotContain("Nuevo horario de la tarde");
        assertThat(eventos.count()).isEqualTo(eventosAntes);

        mvc.perform(delete("/api/avisos/" + avisoId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());
        assertThat(titulos(agenda(login("kinesio"), "CENTRO", dia, dia))).doesNotContain("Nuevo horario de la tarde");
    }

    @Test
    void enOtrosTiposLaFechaDeInicioSeIgnora() throws Exception {
        aviso(login("direccion"), "NOVEDAD", "Novedad con fecha", List.of(), hoy().plusDays(2))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rigeDesde").isEmpty());
        assertThat(titulos(agenda(login("direccion"), "CENTRO", hoy().plusDays(2), hoy().plusDays(2))))
                .doesNotContain("Novedad con fecha");
    }

    // ---------- Reunión semanal del equipo de gestión ----------

    @Test
    void laReunionDeLosMiercolesLaVenLosReferentesYDireccionEnMiSector() throws Exception {
        LocalDate hasta = hoy().plusWeeks(DataSeeder.SEMANAS_REUNION_GESTION);
        for (String usuario : List.of("referente.trauma", "referente.neuro", "referente.mae", "direccion")) {
            JsonNode agenda = agenda(login(usuario), "SECTOR", hoy(), hasta);
            List<JsonNode> reuniones = new ArrayList<>();
            agenda.forEach(e -> {
                if (REUNION_GESTION.equals(e.get("titulo").asText())) {
                    reuniones.add(e);
                }
            });
            assertThat(reuniones).as(usuario).hasSize(DataSeeder.SEMANAS_REUNION_GESTION);
            for (JsonNode r : reuniones) {
                assertThat(LocalDateTime.parse(r.get("inicio").asText()).getDayOfWeek())
                        .as(usuario).isEqualTo(DayOfWeek.WEDNESDAY);
                assertThat(r.get("soloReferentes").asBoolean()).isTrue();
            }
        }
    }

    @Test
    void nadieFueraDelEquipoDeGestionVeLaReunionNiPorId() throws Exception {
        String referente = login("referente.trauma");
        long id = buscar(agenda(referente, "SECTOR", null, null), REUNION_GESTION).get("id").asLong();

        for (String usuario : List.of("terapista", "kinesio", "comunicacion", "administracion", "maestranza",
                "docencia")) {
            String token = login(usuario);
            assertThat(titulos(agenda(token, "CENTRO", null, null))).as(usuario).doesNotContain(REUNION_GESTION);
            mvc.perform(get("/api/agenda/" + id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isNotFound());
            mvc.perform(get("/api/agenda/" + id + "/ics").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/api/agenda/" + id).header(HttpHeaders.AUTHORIZATION, bearer(referente)))
                .andExpect(status().isOk());
    }

    // ---------- Ayudas ----------

    private JsonNode agenda(String token, String alcance, LocalDate desde, LocalDate hasta) throws Exception {
        var pedido = get("/api/agenda").header(HttpHeaders.AUTHORIZATION, bearer(token));
        if (alcance != null) {
            pedido.param("alcance", alcance);
        }
        if (desde != null) {
            pedido.param("desde", desde.toString());
        }
        if (hasta != null) {
            pedido.param("hasta", hasta.toString());
        }
        return json.readTree(mvc.perform(pedido).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static List<String> titulos(JsonNode agenda) {
        List<String> titulos = new ArrayList<>();
        agenda.forEach(e -> titulos.add(e.get("titulo").asText()));
        return titulos;
    }

    private static JsonNode buscar(JsonNode agenda, String titulo) {
        for (JsonNode e : agenda) {
            if (titulo.equals(e.get("titulo").asText())) {
                return e;
            }
        }
        throw new AssertionError("No está en la agenda: " + titulo);
    }

    private ResultActions evento(String token, String tipo, String titulo, List<Long> sectorIds) throws Exception {
        LocalDateTime inicio = hoy().plusDays(2).atTime(11, 0);
        return mvc.perform(post("/api/agenda").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("titulo", titulo, "tipo", tipo,
                        "inicio", inicio.toString(), "fin", inicio.plusHours(1).toString(), "sectorIds", sectorIds))));
    }

    private ResultActions aviso(String token, String tipo, String titulo, List<Long> sectorIds, LocalDate rigeDesde)
            throws Exception {
        Map<String, Object> cuerpo = new HashMap<>(Map.of("titulo", titulo, "cuerpo", "Texto de prueba",
                "tipo", tipo, "sectorIds", sectorIds));
        if (rigeDesde != null) {
            cuerpo.put("rigeDesde", rigeDesde.toString());
        }
        return mvc.perform(post("/api/avisos").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(cuerpo)));
    }

    private long sectorId(String codigo) {
        return sectores.findByCodigo(codigo).orElseThrow().getId();
    }

    private LocalDate hoy() {
        return LocalDate.now(clock);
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
