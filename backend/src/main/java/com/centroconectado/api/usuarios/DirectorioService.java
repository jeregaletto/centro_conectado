package com.centroconectado.api.usuarios;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.dto.AQuienAcudirDto;
import com.centroconectado.api.usuarios.dto.ContactoDto;
import com.centroconectado.api.usuarios.dto.SectorDto;

@Service
@Transactional(readOnly = true)
public class DirectorioService {

    private final UsuarioRepository usuarioRepository;
    private final SectorRepository sectorRepository;
    private final AQuienAcudirRepository aQuienAcudirRepository;

    public DirectorioService(UsuarioRepository usuarioRepository, SectorRepository sectorRepository,
                             AQuienAcudirRepository aQuienAcudirRepository) {
        this.usuarioRepository = usuarioRepository;
        this.sectorRepository = sectorRepository;
        this.aQuienAcudirRepository = aQuienAcudirRepository;
    }

    public List<ContactoDto> buscar(String q, Long sectorId) {
        String patron = (q == null || q.isBlank()) ? "%" : "%" + q.trim().toLowerCase() + "%";
        return usuarioRepository.buscarDirectorio(patron).stream()
                .filter(u -> sectorId == null || u.getSector().getId().equals(sectorId))
                .map(ContactoDto::de)
                .toList();
    }

    /** Organigrama: sectores con su referente y cantidad de integrantes. */
    public List<SectorDto> sectores() {
        return sectorRepository.findAllByOrderByOrdenAscNombreAsc().stream()
                .map(s -> SectorDto.de(s, usuarioRepository.countByActivoTrueAndSectorId(s.getId())))
                .toList();
    }

    /** La tabla de «A quién acudir». Las filas del área propia se resuelven con el área de quien consulta. */
    public List<AQuienAcudirDto> aQuienAcudir(UsuarioAutenticado u) {
        Sector propia = sectorRepository.findById(u.sectorId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Sector", u.sectorId()));
        return aQuienAcudirRepository.findAllByOrderByOrdenAsc().stream()
                .map(a -> a.isAreaPropia() ? AQuienAcudirDto.deAreaPropia(a, propia) : AQuienAcudirDto.de(a))
                .toList();
    }
}
