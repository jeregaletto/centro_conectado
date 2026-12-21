package com.centroconectado.api.usuarios;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.CampoInvalidoException;
import com.centroconectado.api.common.exception.PublicacionNoPermitidaException;
import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.security.UsuarioAutenticado;

/**
 * Decide si quien publica puede publicar ese tipo y a qué áreas puede dirigirlo (ver {@link ReglasPublicacion}).
 * Las facultades se leen de la base en cada pedido, no del JWT: un cambio hecho por Gestión rige enseguida.
 */
@Service
public class AlcancePublicacionService {

    private final SectorRepository sectorRepository;
    private final FacultadService facultadService;

    public AlcancePublicacionService(SectorRepository sectorRepository, FacultadService facultadService) {
        this.sectorRepository = sectorRepository;
        this.facultadService = facultadService;
    }

    /**
     * Las áreas destino ya validadas. Lista vacía con alcance CENTRO: todo el Centro. Con alcance AREA, la lista
     * vacía o con el área propia dan el área propia; otra área es un dato mal elegido (400 en el campo sectorIds).
     */
    @Transactional(readOnly = true)
    public Set<Sector> resolver(TipoPublicacion tipo, List<Long> sectorIds, UsuarioAutenticado actor) {
        AlcancePublicacion alcance = ReglasPublicacion.alcance(actor.rol(), facultades(actor.id()), tipo)
                .orElseThrow(() -> new PublicacionNoPermitidaException(ReglasPublicacion.mensajeNoPermitido(tipo)));
        List<Long> ids = sectorIds == null ? List.of() : sectorIds.stream().distinct().toList();
        if (alcance == AlcancePublicacion.CENTRO) {
            Set<Sector> sectores = new HashSet<>(sectorRepository.findAllById(ids));
            if (sectores.size() != ids.size()) {
                throw new RecursoNoEncontradoException("Alguno de los sectores indicados no existe");
            }
            return sectores;
        }
        if (!ids.isEmpty() && !(ids.size() == 1 && ids.get(0).equals(actor.sectorId()))) {
            throw new CampoInvalidoException("sectorIds", "Como referente solo podés publicar para tu sector");
        }
        Sector propio = sectorRepository.findById(actor.sectorId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Sector", actor.sectorId()));
        return new HashSet<>(Set.of(propio));
    }

    /** Si todavía puede publicar ese tipo (con cualquier alcance): para renovar lo propio. */
    @Transactional(readOnly = true)
    public boolean puedePublicar(TipoPublicacion tipo, UsuarioAutenticado actor) {
        return ReglasPublicacion.alcance(actor.rol(), facultades(actor.id()), tipo).isPresent();
    }

    @Transactional(readOnly = true)
    public Map<TipoPublicacion, AlcancePublicacion> opciones(UsuarioAutenticado actor) {
        return ReglasPublicacion.opciones(actor.rol(), facultades(actor.id()));
    }

    /**
     * Primera barrera de los controllers: {@code @PreAuthorize("@alcancePublicacionService.puedePublicarAlgo(principal)")}.
     * Recibe el principal como Object porque sin sesión Spring pasa un String.
     */
    @Transactional(readOnly = true)
    public boolean puedePublicarAlgo(Object principal) {
        return principal instanceof UsuarioAutenticado u
                && ReglasPublicacion.puedePublicarAlgo(u.rol(), facultades(u.id()));
    }

    private Set<FacultadPublicacion> facultades(Long usuarioId) {
        return facultadService.de(usuarioId);
    }
}
