package com.centroconectado.api.puesto;

import java.time.Duration;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.AccesoDenegadoException;
import com.centroconectado.api.common.exception.CodigoAccesoInvalidoException;
import com.centroconectado.api.common.exception.DemasiadosIntentosException;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.config.DemoProperties;
import com.centroconectado.api.puesto.dto.DesbloqueoAreaDto;
import com.centroconectado.api.security.JwtService;
import com.centroconectado.api.security.LoginAttemptService;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.Permiso;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.SectorRepository;

import io.jsonwebtoken.JwtException;

/**
 * Quién puede ver las tareas y el avance de un área (solo lectura), y el desbloqueo de un área ajena con el código
 * de acceso de la demo.
 *
 * <ul>
 *   <li>Dirección y Calidad (GESTIONAR_TAREAS_GENERAL) ven cualquier área, sin código.</li>
 *   <li>El referente ve la suya sin código (GESTIONAR_TAREAS_SECTOR).</li>
 *   <li>Cualquier otra combinación necesita un desbloqueo vigente: un token firmado, atado a la persona y al área,
 *       de solo lectura y corto (app.demo.desbloqueo-minutos). Se valida acá en cada lectura, nunca en el frontend.
 *       Sin él, 403 antes de cualquier consulta: ni datos ni conteos del área ajena.</li>
 *   <li>El código se compara con BCrypt contra el hash del área. Los intentos fallidos se limitan por persona y
 *       por IP (LoginAttemptService): al llegar al tope, 429 con Retry-After, aunque el código sea el correcto.</li>
 *   <li>Desbloquear no da permisos de escritura: crear, editar y quitar tareas sigue siendo de la propia área.</li>
 * </ul>
 *
 * <p>Es una barrera de demo. En producción se reemplaza por una autorización real por rol y área.
 */
@Service
public class AccesoAreaService {

    static final String SIN_ACCESO = "Esa área no es la tuya. Para ver sus tareas ingresá el código de acceso.";
    static final String SIN_PERMISO = "Tu rol no tiene permiso para esta acción.";
    private static final String CLAVE_USUARIO = "acceso-area|usuario:";
    private static final String CLAVE_IP = "acceso-area|ip:";

    private final SectorRepository sectorRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService intentos;
    private final Duration duracion;
    /** Para comparar igual cuando el área no existe o no tiene código: el tiempo de respuesta no lo delata. */
    private final String hashDeRelleno;

    public AccesoAreaService(SectorRepository sectorRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                             LoginAttemptService intentos, DemoProperties demo) {
        this.sectorRepository = sectorRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.intentos = intentos;
        this.duracion = Duration.ofMinutes(demo.desbloqueoMinutos());
        this.hashDeRelleno = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Comprueba el código de acceso de un área ajena y, si es válido, devuelve el token de desbloqueo.
     *
     * @param ip dirección del cliente que hizo el pedido, para el límite de intentos por IP.
     */
    @Transactional(readOnly = true)
    public DesbloqueoAreaDto desbloquear(Long sectorId, String codigo, UsuarioAutenticado p, String ip) {
        if (p.tiene(Permiso.GESTIONAR_TAREAS_GENERAL)) {
            throw new ReglaNegocioException("Ya ves todas las áreas: no hace falta código");
        }
        if (sectorId.equals(p.sectorId())) {
            throw new ReglaNegocioException("Es tu área: no hace falta código");
        }
        Sector sector = verificarCodigo(sectorId, codigo, p.id(), ip);
        JwtService.TokenEmitido token = jwtService.emitirDesbloqueoArea(p.id(), sector.getId(), duracion);
        return new DesbloqueoAreaDto(sector.getId(), sector.getNombre(), token.token(), token.expiraEn());
    }

    /**
     * Comprueba el código de acceso de un área. Lo usan "Ver otra área" (desbloqueo de solo lectura) y "Cambiar de
     * área" (AreaService): el mismo hash por área y el mismo límite de intentos, con los mismos contadores, así
     * probar códigos por un camino también cuenta para el otro.
     *
     * <ul>
     *   <li>Con el tope de intentos alcanzado (por persona o por IP): 429 con Retry-After, sin comparar nada.</li>
     *   <li>Código incorrecto, o área inexistente o sin código: 403 con el mismo mensaje, y suma un fallo.</li>
     *   <li>Código correcto: limpia los fallos y devuelve el área.</li>
     * </ul>
     *
     * @param ip dirección del cliente que hizo el pedido, para el límite de intentos por IP.
     */
    public Sector verificarCodigo(Long sectorId, String codigo, Long usuarioId, String ip) {
        String claveUsuario = CLAVE_USUARIO + usuarioId;
        String claveIp = CLAVE_IP + (ip == null ? "" : ip);
        long espera = Math.max(intentos.segundosBloqueado(claveUsuario), intentos.segundosBloqueado(claveIp));
        if (espera > 0) {
            throw new DemasiadosIntentosException("Probaste demasiados códigos. Esperá "
                    + intentos.getBloqueoMinutos() + " minutos y volvé a intentar.", espera);
        }

        Sector sector = sectorRepository.findById(sectorId).orElse(null);
        String hash = sector == null ? null : sector.getCodigoAccesoHash();
        // Siempre una comparación BCrypt (tiempo parejo), y solo vale si el área tiene su propio hash.
        boolean coincide = passwordEncoder.matches(codigo == null ? "" : codigo, hash != null ? hash : hashDeRelleno);
        if (!coincide || hash == null) {
            intentos.registrarFallo(claveUsuario);
            intentos.registrarFallo(claveIp);
            throw new CodigoAccesoInvalidoException();
        }
        // También la IP: detrás del proxy de Next todos comparten la suya, y los fallos sueltos de varias personas no
        // tienen por qué terminar bloqueando a todos. El límite por persona sigue cortando a quien prueba códigos.
        intentos.registrarExito(claveUsuario);
        intentos.registrarExito(claveIp);
        return sector;
    }

    /**
     * El área cuyas tareas y avance puede leer la persona. Lanza 403 antes de cualquier consulta si no puede.
     *
     * @param sectorId    área pedida; null es la propia.
     * @param desbloqueo  token del encabezado X-Acceso-Area, o null.
     */
    public Long areaLegible(Long sectorId, UsuarioAutenticado p, String desbloqueo) {
        Long objetivo = sectorId != null ? sectorId : p.sectorId();
        if (p.tiene(Permiso.GESTIONAR_TAREAS_GENERAL)) {
            return objetivo;
        }
        if (objetivo.equals(p.sectorId())) {
            if (p.tiene(Permiso.GESTIONAR_TAREAS_SECTOR)) {
                return objetivo;
            }
            throw new AccesoDenegadoException(SIN_PERMISO);
        }
        if (desbloqueoVigente(desbloqueo, p.id(), objetivo)) {
            return objetivo;
        }
        throw new AccesoDenegadoException(SIN_ACCESO);
    }

    private boolean desbloqueoVigente(String token, Long usuarioId, Long sectorId) {
        if (token == null || token.isBlank()) {
            return false;
        }
        try {
            JwtService.DesbloqueoArea d = jwtService.validarDesbloqueoArea(token.strip());
            return d.usuarioId().equals(usuarioId) && d.sectorId().equals(sectorId);
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }
}
