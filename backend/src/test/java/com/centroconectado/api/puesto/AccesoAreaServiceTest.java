package com.centroconectado.api.puesto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.centroconectado.api.common.exception.AccesoDenegadoException;
import com.centroconectado.api.common.exception.CodigoAccesoInvalidoException;
import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.config.DemoProperties;
import com.centroconectado.api.puesto.dto.DesbloqueoAreaDto;
import com.centroconectado.api.security.JwtService;
import com.centroconectado.api.security.LoginAttemptService;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.Usuario;

/** Reglas del código de acceso por área, sin Spring ni base: el repositorio de áreas es un doble. */
class AccesoAreaServiceTest {

    private static final String CODIGO = "codigo-de-prueba";
    private static final String SECRETO = "dGVzdC1zZWNyZXRvLWRlLTMyLWJ5dGVzLXBhcmEtand0LWRlLXBydWViYQ==";
    private static final int MAX_INTENTOS = 5;
    private static final String IP = "10.0.0.1";

    private static final long NEURO = 1L;
    private static final long TRAUMA = 2L;
    private static final long SIN_CODIGO = 3L;

    private final RelojMovil reloj = new RelojMovil(Instant.parse("2026-12-20T13:00:00Z"));
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private JwtService jwt;
    private AccesoAreaService service;

    private final UsuarioAutenticado referenteNeuro = new UsuarioAutenticado(10L, "ref", Rol.REFERENTE, NEURO);
    private final UsuarioAutenticado profesionalNeuro = new UsuarioAutenticado(11L, "pro", Rol.PROFESIONAL, NEURO);
    private final UsuarioAutenticado otroProfesional = new UsuarioAutenticado(12L, "otro", Rol.PROFESIONAL, NEURO);
    private final UsuarioAutenticado direccion = new UsuarioAutenticado(20L, "dir", Rol.DIRECCION, 9L);
    private final UsuarioAutenticado calidad = new UsuarioAutenticado(21L, "cal", Rol.COMUNICACION, 8L);

    @BeforeEach
    void preparar() {
        AppProperties props = new AppProperties(null, false, new AppProperties.Jwt(SECRETO, 12), null, null, null,
                new AppProperties.Login(MAX_INTENTOS, 10), null, null);
        jwt = new JwtService(props, reloj);
        SectorRepository sectores = mock(SectorRepository.class);
        String hash = encoder.encode(CODIGO);
        Map<Long, Sector> areas = Map.of(
                NEURO, area(NEURO, "Neurorehabilitación · Adultos", hash),
                TRAUMA, area(TRAUMA, "Traumatología", hash),
                SIN_CODIGO, area(SIN_CODIGO, "Área sin código", null));
        when(sectores.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(areas.get(i.<Long>getArgument(0))));
        service = new AccesoAreaService(sectores, encoder, jwt, new LoginAttemptService(props, reloj),
                new DemoProperties(CODIGO, 30));
    }

    // ---------- Código válido ----------

    @Test
    void conElCodigoValidoDevuelveUnDesbloqueoDeEsaAreaParaEsaPersona() {
        DesbloqueoAreaDto d = service.desbloquear(TRAUMA, CODIGO, referenteNeuro, IP);

        assertThat(d.sectorId()).isEqualTo(TRAUMA);
        assertThat(d.sectorNombre()).isEqualTo("Traumatología");
        assertThat(d.expiraEn()).isEqualTo(reloj.instant().plus(Duration.ofMinutes(30)));
        assertThat(service.areaLegible(TRAUMA, referenteNeuro, d.token())).isEqualTo(TRAUMA);
    }

    @Test
    void unProfesionalTambienPuedeLeerUnAreaAjenaConDesbloqueo() {
        String token = service.desbloquear(TRAUMA, CODIGO, profesionalNeuro, IP).token();
        assertThat(service.areaLegible(TRAUMA, profesionalNeuro, token)).isEqualTo(TRAUMA);
    }

    @Test
    void elDesbloqueoVenceALos30Minutos() {
        String token = service.desbloquear(TRAUMA, CODIGO, referenteNeuro, IP).token();
        reloj.avanzar(Duration.ofMinutes(31));
        assertThatThrownBy(() -> service.areaLegible(TRAUMA, referenteNeuro, token))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessage(AccesoAreaService.SIN_ACCESO);
    }

    @Test
    void elDesbloqueoNoSirveParaOtraAreaNiParaOtraPersona() {
        String token = service.desbloquear(TRAUMA, CODIGO, referenteNeuro, IP).token();
        assertThatThrownBy(() -> service.areaLegible(SIN_CODIGO, referenteNeuro, token))
                .isInstanceOf(AccesoDenegadoException.class);
        assertThatThrownBy(() -> service.areaLegible(TRAUMA, otroProfesional, token))
                .isInstanceOf(AccesoDenegadoException.class);
    }

    @Test
    void elDesbloqueoNoAutenticaYUnTokenDeSesionNoDesbloquea() {
        String desbloqueo = service.desbloquear(TRAUMA, CODIGO, referenteNeuro, IP).token();
        assertThatThrownBy(() -> jwt.validar(desbloqueo)).isInstanceOf(io.jsonwebtoken.JwtException.class);

        // Un token de sesión, firmado con la misma clave, no sirve como desbloqueo.
        Usuario u = new Usuario("ref", "x", "Persona", "De prueba", "Coordinadora", Rol.REFERENTE,
                area(TRAUMA, "Traumatología", null), LocalDateTime.now(reloj));
        ReflectionTestUtils.setField(u, "id", referenteNeuro.id());
        String sesion = jwt.emitir(u).token();
        assertThatThrownBy(() -> service.areaLegible(TRAUMA, referenteNeuro, sesion))
                .isInstanceOf(AccesoDenegadoException.class);

        // Ni uno alterado.
        String alterado = desbloqueo.substring(0, desbloqueo.length() - 2) + "xx";
        assertThatThrownBy(() -> service.areaLegible(TRAUMA, referenteNeuro, alterado))
                .isInstanceOf(AccesoDenegadoException.class);
    }

    // ---------- Código inválido ----------

    @Test
    void conUnCodigoInvalidoEs403YNoHayDesbloqueo() {
        assertThatThrownBy(() -> service.desbloquear(TRAUMA, "otro-codigo", referenteNeuro, IP))
                .isInstanceOf(CodigoAccesoInvalidoException.class)
                .hasMessage(CodigoAccesoInvalidoException.MENSAJE);
        assertThatThrownBy(() -> service.areaLegible(TRAUMA, referenteNeuro, null))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessage(AccesoAreaService.SIN_ACCESO);
    }

    @Test
    void unAreaSinCodigoOInexistenteDaElMismo403() {
        assertThatThrownBy(() -> service.desbloquear(SIN_CODIGO, CODIGO, referenteNeuro, IP))
                .isInstanceOf(CodigoAccesoInvalidoException.class);
        assertThatThrownBy(() -> service.desbloquear(999L, CODIGO, referenteNeuro, IP))
                .isInstanceOf(CodigoAccesoInvalidoException.class);
    }

    @Test
    void despuesDelTopeDeIntentosEs429AunqueElCodigoSeaElCorrecto() {
        for (int i = 0; i < MAX_INTENTOS; i++) {
            assertThatThrownBy(() -> service.desbloquear(TRAUMA, "mal", referenteNeuro, IP))
                    .isInstanceOf(CodigoAccesoInvalidoException.class);
        }
        assertThatThrownBy(() -> service.desbloquear(TRAUMA, CODIGO, referenteNeuro, IP))
                .isInstanceOfSatisfying(DemasiadosIntentosException.class,
                        e -> assertThat(e.getReintentarEnSegundos().getAsLong()).isEqualTo(600));

        // La misma persona desde otra IP sigue bloqueada (límite por persona).
        assertThatThrownBy(() -> service.desbloquear(TRAUMA, CODIGO, referenteNeuro, "10.0.0.2"))
                .isInstanceOf(DemasiadosIntentosException.class);

        // Pasado el bloqueo, vuelve a poder probar.
        reloj.avanzar(Duration.ofMinutes(11));
        assertThat(service.desbloquear(TRAUMA, CODIGO, referenteNeuro, "10.0.0.2").token()).isNotBlank();
    }

    @Test
    void elLimitePorIpCortaAunqueCadaIntentoSeaDeOtraPersona() {
        for (int i = 0; i < MAX_INTENTOS; i++) {
            UsuarioAutenticado p = new UsuarioAutenticado(100L + i, "p" + i, Rol.PROFESIONAL, NEURO);
            assertThatThrownBy(() -> service.desbloquear(TRAUMA, "mal", p, IP))
                    .isInstanceOf(CodigoAccesoInvalidoException.class);
        }
        assertThatThrownBy(() -> service.desbloquear(TRAUMA, CODIGO, otroProfesional, IP))
                .isInstanceOf(DemasiadosIntentosException.class);
    }

    // ---------- Área propia ----------

    @Test
    void elReferenteLeeSuAreaSinCodigo() {
        assertThat(service.areaLegible(NEURO, referenteNeuro, null)).isEqualTo(NEURO);
        assertThat(service.areaLegible(null, referenteNeuro, null)).isEqualTo(NEURO);
        assertThatThrownBy(() -> service.desbloquear(NEURO, CODIGO, referenteNeuro, IP))
                .isInstanceOf(ReglaNegocioException.class);
    }

    @Test
    void unProfesionalSigueSinVerElTableroDeSuArea() {
        assertThatThrownBy(() -> service.areaLegible(NEURO, profesionalNeuro, null))
                .isInstanceOf(AccesoDenegadoException.class)
                .hasMessage(AccesoAreaService.SIN_PERMISO);
    }

    // ---------- Dirección y Calidad ----------

    @Test
    void direccionYCalidadVenCualquierAreaSinCodigo() {
        for (UsuarioAutenticado gestor : new UsuarioAutenticado[] {direccion, calidad}) {
            assertThat(service.areaLegible(TRAUMA, gestor, null)).isEqualTo(TRAUMA);
            assertThat(service.areaLegible(NEURO, gestor, null)).isEqualTo(NEURO);
            assertThatThrownBy(() -> service.desbloquear(TRAUMA, CODIGO, gestor, IP))
                    .isInstanceOf(ReglaNegocioException.class);
        }
    }

    private static Sector area(long id, String nombre, String hash) {
        Sector s = new Sector("AREA_" + id, nombre, null);
        ReflectionTestUtils.setField(s, "id", id);
        s.setCodigoAccesoHash(hash);
        return s;
    }

    private static final class RelojMovil extends Clock {

        private Instant ahora;

        RelojMovil(Instant ahora) {
            this.ahora = ahora;
        }

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("America/Argentina/Buenos_Aires");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ahora;
        }
    }
}
