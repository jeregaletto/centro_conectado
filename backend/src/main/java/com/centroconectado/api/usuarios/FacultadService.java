package com.centroconectado.api.usuarios;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.AccesoDenegadoException;
import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.dto.FacultadAuditoriaDto;
import com.centroconectado.api.usuarios.dto.UsuarioAdminDto;

/** Lee, asigna y quita facultades de publicación. Cada alta y cada baja quedan en la auditoría. */
@Service
public class FacultadService {

    private final UsuarioFacultadRepository facultadRepository;
    private final FacultadAuditoriaRepository auditoriaRepository;
    private final UsuarioRepository usuarioRepository;
    private final Clock clock;

    public FacultadService(UsuarioFacultadRepository facultadRepository, FacultadAuditoriaRepository auditoriaRepository,
                           UsuarioRepository usuarioRepository, Clock clock) {
        this.facultadRepository = facultadRepository;
        this.auditoriaRepository = auditoriaRepository;
        this.usuarioRepository = usuarioRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Set<FacultadPublicacion> de(Long usuarioId) {
        Set<FacultadPublicacion> facultades = EnumSet.noneOf(FacultadPublicacion.class);
        facultadRepository.findByIdUsuarioId(usuarioId).forEach(f -> facultades.add(f.getFacultad()));
        return facultades;
    }

    /** Las facultades de todas las personas en una sola consulta, para el listado de Gestión. */
    @Transactional(readOnly = true)
    public Map<Long, Set<FacultadPublicacion>> porUsuario() {
        Map<Long, Set<FacultadPublicacion>> mapa = new HashMap<>();
        facultadRepository.findAll().forEach(f -> mapa
                .computeIfAbsent(f.getUsuarioId(), id -> EnumSet.noneOf(FacultadPublicacion.class))
                .add(f.getFacultad()));
        return mapa;
    }

    /**
     * Deja a la persona con exactamente esas facultades: asigna las que faltan y quita las que sobran, con una línea
     * de auditoría por cada cambio. Las de alguien de Dirección solo las cambia Dirección (como el resto de sus datos).
     */
    @Transactional
    public UsuarioAdminDto asignar(Long usuarioId, Set<FacultadPublicacion> pedidas, UsuarioAutenticado actor) {
        Usuario u = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario", usuarioId));
        if (u.getRol() == Rol.DIRECCION && actor.rol() != Rol.DIRECCION) {
            throw new AccesoDenegadoException("Solo Dirección puede modificar usuarios de Dirección");
        }
        Usuario quien = usuarioRepository.getReferenceById(actor.id());
        LocalDateTime ahora = LocalDateTime.now(clock);
        Set<FacultadPublicacion> objetivo = pedidas.isEmpty()
                ? EnumSet.noneOf(FacultadPublicacion.class)
                : EnumSet.copyOf(pedidas);
        Set<FacultadPublicacion> actuales = de(usuarioId);
        for (FacultadPublicacion f : FacultadPublicacion.values()) {
            if (objetivo.contains(f) && !actuales.contains(f)) {
                facultadRepository.save(new UsuarioFacultad(usuarioId, f, quien, ahora));
                auditoriaRepository.save(new FacultadAuditoria(u, f, AccionFacultad.ASIGNADA, quien, ahora));
            } else if (!objetivo.contains(f) && actuales.contains(f)) {
                facultadRepository.deleteById(new UsuarioFacultad.Id(usuarioId, f));
                auditoriaRepository.save(new FacultadAuditoria(u, f, AccionFacultad.QUITADA, quien, ahora));
            }
        }
        return UsuarioAdminDto.de(u, objetivo);
    }

    @Transactional(readOnly = true)
    public List<FacultadAuditoriaDto> auditoria(Long usuarioId) {
        if (!usuarioRepository.existsById(usuarioId)) {
            throw new RecursoNoEncontradoException("Usuario", usuarioId);
        }
        return auditoriaRepository.findByUsuarioIdOrderByFechaDescIdDesc(usuarioId).stream()
                .map(FacultadAuditoriaDto::de)
                .toList();
    }
}
