package com.centroconectado.api.usuarios;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.AccesoDenegadoException;
import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.dto.ActualizarUsuarioRequest;
import com.centroconectado.api.usuarios.dto.CrearUsuarioRequest;
import com.centroconectado.api.usuarios.dto.SectorDto;
import com.centroconectado.api.usuarios.dto.UsuarioAdminDto;

@Service
public class UsuarioAdminService {

    private final UsuarioRepository usuarioRepository;
    private final SectorRepository sectorRepository;
    private final PasswordEncoder passwordEncoder;
    private final AreaService areaService;
    private final FacultadService facultadService;
    private final Clock clock;

    public UsuarioAdminService(UsuarioRepository usuarioRepository, SectorRepository sectorRepository,
                               PasswordEncoder passwordEncoder, AreaService areaService,
                               FacultadService facultadService, Clock clock) {
        this.usuarioRepository = usuarioRepository;
        this.sectorRepository = sectorRepository;
        this.passwordEncoder = passwordEncoder;
        this.areaService = areaService;
        this.facultadService = facultadService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<UsuarioAdminDto> listar() {
        Map<Long, Set<FacultadPublicacion>> facultades = facultadService.porUsuario();
        return usuarioRepository.findAllConSector().stream()
                .map(u -> UsuarioAdminDto.de(u, facultades.getOrDefault(u.getId(), Set.of())))
                .toList();
    }

    @Transactional
    public UsuarioAdminDto crear(CrearUsuarioRequest req, UsuarioAutenticado actor) {
        validarAsignacionDeRol(req.rol(), actor);
        String usuario = req.usuario().trim();
        if (usuarioRepository.existsByUsuarioIgnoreCase(usuario)) {
            throw new ReglaNegocioException("Ya existe un usuario con " + usuario);
        }
        Sector sector = sector(req.sectorId());
        Usuario u = new Usuario(usuario, passwordEncoder.encode(req.passwordInicial()), req.nombre().trim(),
                req.apellido().trim(), req.puesto().trim(), req.rol(), sector, LocalDateTime.now(clock));
        u.setEmail(req.email());
        u.setTelefono(req.telefono());
        u.setInterno(req.interno());
        u.setDebeCambiarPassword(true);
        return UsuarioAdminDto.de(usuarioRepository.save(u), Set.of());
    }

    @Transactional
    public UsuarioAdminDto actualizar(Long id, ActualizarUsuarioRequest req, UsuarioAutenticado actor) {
        Usuario u = usuario(id);
        validarAsignacionDeRol(req.rol(), actor);
        if (u.getRol() == Rol.DIRECCION && actor.rol() != Rol.DIRECCION) {
            throw new AccesoDenegadoException("Solo Dirección puede modificar usuarios de Dirección");
        }
        if (u.getId().equals(actor.id()) && !req.activo()) {
            throw new ReglaNegocioException("No podés desactivar tu propio usuario");
        }
        u.setNombre(req.nombre().trim());
        u.setApellido(req.apellido().trim());
        u.setEmail(req.email());
        u.setTelefono(req.telefono());
        u.setInterno(req.interno());
        u.setPuesto(req.puesto().trim());
        Sector sectorAnterior = u.getSector();
        Rol rolAnterior = u.getRol();
        u.setRol(req.rol());
        u.setSector(sector(req.sectorId()));
        u.setActivo(req.activo());
        areaService.registrarCambioPorGestion(u, sectorAnterior, rolAnterior,
                usuarioRepository.getReferenceById(actor.id()));
        return UsuarioAdminDto.de(u, facultadService.de(u.getId()));
    }

    @Transactional
    public void resetPassword(Long id, String passwordTemporal, UsuarioAutenticado actor) {
        Usuario u = usuario(id);
        if (u.getRol() == Rol.DIRECCION && actor.rol() != Rol.DIRECCION) {
            throw new AccesoDenegadoException("Solo Dirección puede blanquear claves de Dirección");
        }
        u.setPasswordHash(passwordEncoder.encode(passwordTemporal));
        u.setDebeCambiarPassword(true);
    }

    @Transactional
    public SectorDto asignarReferente(Long sectorId, Long usuarioId) {
        Sector sector = sector(sectorId);
        Usuario u = usuario(usuarioId);
        if (!u.getSector().getId().equals(sectorId)) {
            throw new ReglaNegocioException("El referente tiene que pertenecer al sector " + sector.getNombre());
        }
        if (u.getRol() != Rol.REFERENTE && u.getRol() != Rol.DIRECCION && u.getRol() != Rol.COMUNICACION) {
            u.setRol(Rol.REFERENTE);
        }
        sector.setReferente(u);
        return SectorDto.de(sector, usuarioRepository.countByActivoTrueAndSectorId(sectorId));
    }

    private void validarAsignacionDeRol(Rol rol, UsuarioAutenticado actor) {
        if (rol == Rol.DIRECCION && actor.rol() != Rol.DIRECCION) {
            throw new AccesoDenegadoException("Solo Dirección puede asignar el rol Dirección");
        }
    }

    private Usuario usuario(Long id) {
        return usuarioRepository.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Usuario", id));
    }

    private Sector sector(Long id) {
        return sectorRepository.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Sector", id));
    }
}
