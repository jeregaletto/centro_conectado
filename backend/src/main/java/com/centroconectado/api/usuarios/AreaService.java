package com.centroconectado.api.usuarios;

import com.centroconectado.api.common.exception.AccesoDenegadoException;
import com.centroconectado.api.common.exception.NoAutenticadoException;
import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.notificaciones.NotificacionService;
import com.centroconectado.api.notificaciones.TipoNotificacion;
import com.centroconectado.api.puesto.AccesoAreaService;
import com.centroconectado.api.security.JwtService;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.dto.ElegirAreaRequest;
import com.centroconectado.api.usuarios.dto.LoginResponse;
import com.centroconectado.api.usuarios.dto.UsuarioActualDto;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El área de cada persona: la elige ella misma (indicaciones de desarrollo) o la asigna Gestión.
 *
 * <p>Como el área define qué documentos, avisos, eventos y pedidos ve cada persona, la elección propia tiene
 * barreras, todas acá y no en la pantalla:
 * <ul>
 *   <li>solo se eligen áreas {@code seleccionable} (las de conducción y docencia las asigna Gestión);</li>
 *   <li>Dirección y Calidad no cambian su área solas: la suya la asigna Gestión;</li>
 *   <li>elegir un área no da rol ni permisos: un referente que se va de su área vuelve a ser profesional;</li>
 *   <li>un cambio cada 24 h; confirmar la misma área no cuenta;</li>
 *   <li>cambiar de área exige el código de acceso del área nueva (el mismo hash por área y el mismo límite de
 *       intentos que "Ver otra área", en AccesoAreaService). No lo piden la primera elección (areaConfirmada en
 *       false: la persona todavía no confirmó la que le cargaron) ni confirmar la misma área. Dirección y Calidad no
 *       llegan acá: su área la asigna Gestión;</li>
 *   <li>cada cambio queda registrado, le avisa al referente del área nueva e invalida los tokens anteriores.</li>
 * </ul>
 */
@Service
public class AreaService {

    static final Duration ESPERA_ENTRE_CAMBIOS = Duration.ofHours(24);
    static final String CODIGO_REQUERIDO = "Para cambiar de área ingresá el código de acceso del área nueva.";
    private static final Set<Rol> AREA_ASIGNADA_POR_GESTION = EnumSet.of(Rol.DIRECCION, Rol.COMUNICACION);
    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("dd/MM 'a las' HH:mm");

    private final UsuarioRepository usuarioRepository;
    private final SectorRepository sectorRepository;
    private final CambioAreaRepository cambioAreaRepository;
    private final NotificacionService notificacionService;
    private final JwtService jwtService;
    private final FacultadService facultadService;
    private final AccesoAreaService accesoArea;
    private final Clock clock;

    public AreaService(UsuarioRepository usuarioRepository, SectorRepository sectorRepository,
                       CambioAreaRepository cambioAreaRepository, NotificacionService notificacionService,
                       JwtService jwtService, FacultadService facultadService, AccesoAreaService accesoArea,
                       Clock clock) {
        this.usuarioRepository = usuarioRepository;
        this.sectorRepository = sectorRepository;
        this.cambioAreaRepository = cambioAreaRepository;
        this.notificacionService = notificacionService;
        this.jwtService = jwtService;
        this.facultadService = facultadService;
        this.accesoArea = accesoArea;
        this.clock = clock;
    }

    /**
     * La persona confirma su área o elige otra. Devuelve un token nuevo con el área elegida: los anteriores
     * dejan de valer.
     *
     * @param ip dirección del cliente, para el límite de intentos del código por IP.
     */
    @Transactional
    public LoginResponse elegir(UsuarioAutenticado principal, ElegirAreaRequest request, String ip) {
        Usuario u = usuarioRepository.findById(principal.id())
                .filter(Usuario::isActivo)
                .orElseThrow(() -> new NoAutenticadoException("Tu usuario ya no está activo"));
        Sector nuevo = sectorRepository.findById(request.sectorId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Área", request.sectorId()));
        Sector anterior = u.getSector();
        LocalDateTime ahora = LocalDateTime.now(clock);

        if (anterior.getId().equals(nuevo.getId())) {
            if (u.isAreaConfirmada()) {
                throw new ReglaNegocioException("Ya estás en " + nuevo.getNombre());
            }
            u.setAreaConfirmada(true);
            return respuesta(u);
        }
        if (AREA_ASIGNADA_POR_GESTION.contains(u.getRol())) {
            throw new AccesoDenegadoException("Tu área la asigna Gestión. Pedile el cambio a Dirección o a Calidad");
        }
        if (!nuevo.isSeleccionable()) {
            throw new AccesoDenegadoException(nuevo.getNombre() + " la asigna Gestión. Pedile el cambio a Dirección o a Calidad");
        }
        if (u.getAreaCambiadaEn() != null) {
            LocalDateTime habilitado = u.getAreaCambiadaEn().plus(ESPERA_ENTRE_CAMBIOS);
            if (ahora.isBefore(habilitado)) {
                throw new ReglaNegocioException("Ya cambiaste de área hace poco. Vas a poder cambiarla de nuevo el "
                        + habilitado.format(FORMATO) + ". Si es urgente, pedíselo a tu referente");
            }
        }
        // Al final de las reglas: un pedido que igual se rechazaría no gasta intentos del código.
        if (u.isAreaConfirmada()) {
            if (request.codigo() == null || request.codigo().isBlank()) {
                throw new AccesoDenegadoException(CODIGO_REQUERIDO);
            }
            accesoArea.verificarCodigo(nuevo.getId(), request.codigo().strip(), u.getId(), ip);
        }

        if (u.getRol() == Rol.REFERENTE) {
            u.setRol(Rol.PROFESIONAL);
        }
        if (anterior.getReferente() != null && anterior.getReferente().getId().equals(u.getId())) {
            anterior.setReferente(null);
        }
        u.setSector(nuevo);
        u.setAreaConfirmada(true);
        u.setAreaCambiadaEn(ahora);
        invalidarTokens(u, ahora);
        cambioAreaRepository.save(new CambioArea(u, anterior, nuevo, u, OrigenCambioArea.PERSONA, ahora));
        avisarAlReferente(u, nuevo);
        return respuesta(u);
    }

    /**
     * Gestión cambió el área o el rol de alguien: queda registrado (si cambió el área) y sus tokens dejan de
     * valer, para que no siga entrando con el área o el rol viejos hasta 12 h.
     */
    @Transactional
    public void registrarCambioPorGestion(Usuario u, Sector anterior, Rol rolAnterior, Usuario actor) {
        LocalDateTime ahora = LocalDateTime.now(clock);
        boolean cambioArea = !anterior.getId().equals(u.getSector().getId());
        if (cambioArea) {
            if (anterior.getReferente() != null && anterior.getReferente().getId().equals(u.getId())) {
                anterior.setReferente(null);
            }
            u.setAreaConfirmada(true);
            cambioAreaRepository.save(new CambioArea(u, anterior, u.getSector(), actor, OrigenCambioArea.GESTION, ahora));
        }
        if (cambioArea || rolAnterior != u.getRol()) {
            invalidarTokens(u, ahora);
        }
    }

    /**
     * Los JWT llevan la fecha de emisión en segundos: los tokens valen desde el segundo siguiente, así ninguno
     * emitido en este mismo segundo (con el área vieja) sigue sirviendo. JwtService emite el nuevo con esa fecha.
     */
    private static void invalidarTokens(Usuario u, LocalDateTime ahora) {
        u.setTokensValidosDesde(ahora.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1));
    }

    private void avisarAlReferente(Usuario u, Sector nuevo) {
        Usuario referente = nuevo.getReferente();
        if (referente == null || referente.getId().equals(u.getId())) {
            return;
        }
        notificacionService.notificar(referente, TipoNotificacion.CAMBIO_AREA,
                u.getNombreCompleto() + " se sumó a " + nuevo.getNombre(),
                u.getNombreCompleto() + " (" + u.getPuesto() + ") eligió " + nuevo.getNombre()
                        + " como su área. Si no corresponde, avisale a Gestión.",
                "/quien-es-quien");
    }

    private LoginResponse respuesta(Usuario u) {
        JwtService.TokenEmitido token = jwtService.emitir(u);
        return new LoginResponse(token.token(), token.expiraEn(),
                UsuarioActualDto.de(u, facultadService.de(u.getId())));
    }
}
