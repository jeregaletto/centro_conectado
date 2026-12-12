package com.centroconectado.api.biblioteca;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.centroconectado.api.biblioteca.asistente.DisponibilidadAsistente;
import com.centroconectado.api.biblioteca.dto.ContenidoDto;
import com.centroconectado.api.biblioteca.dto.DocumentoDto;
import com.centroconectado.api.biblioteca.dto.GuardarDocumentoRequest;
import com.centroconectado.api.biblioteca.ingesta.DocumentoModificadoEvent;
import com.centroconectado.api.biblioteca.ingesta.FragmentoRepository;
import com.centroconectado.api.biblioteca.ingesta.IndexadorDocumentos;
import com.centroconectado.api.common.VigenciaPolicy;
import com.centroconectado.api.common.exception.AsistenteNoDisponibleException;
import com.centroconectado.api.common.exception.RecursoNoEncontradoException;
import com.centroconectado.api.common.exception.ReglaNegocioException;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.Sector;
import com.centroconectado.api.usuarios.SectorRepository;
import com.centroconectado.api.usuarios.UsuarioRepository;
import com.centroconectado.api.usuarios.dto.SectorResumenDto;

@Service
public class BibliotecaService {

    /** Mismo mensaje para "no existe" y "no te corresponde". */
    public static final String DOCUMENTO_NO_ENCONTRADO = "No encontramos ese documento.";

    private final DocumentoRepository repository;
    private final SectorRepository sectorRepository;
    private final UsuarioRepository usuarioRepository;
    private final FragmentoRepository fragmentoRepository;
    private final IndexadorDocumentos indexador;
    private final DisponibilidadAsistente disponibilidad;
    private final ApplicationEventPublisher eventos;
    private final VigenciaPolicy vigencia;
    private final ArchivosBiblioteca archivos;
    private final Clock clock;

    public BibliotecaService(DocumentoRepository repository, SectorRepository sectorRepository,
                             UsuarioRepository usuarioRepository, FragmentoRepository fragmentoRepository,
                             IndexadorDocumentos indexador, DisponibilidadAsistente disponibilidad,
                             ApplicationEventPublisher eventos, VigenciaPolicy vigencia, ArchivosBiblioteca archivos,
                             Clock clock) {
        this.repository = repository;
        this.sectorRepository = sectorRepository;
        this.usuarioRepository = usuarioRepository;
        this.fragmentoRepository = fragmentoRepository;
        this.indexador = indexador;
        this.disponibilidad = disponibilidad;
        this.eventos = eventos;
        this.vigencia = vigencia;
        this.archivos = archivos;
        this.clock = clock;
    }

    /**
     * Lo que el usuario puede ver (mismo predicado SQL que la búsqueda del asistente). Los filtros del pedido
     * (categoría, sector, texto) solo achican ese conjunto: un sectorId ajeno no amplía nada.
     */
    @Transactional(readOnly = true)
    public List<DocumentoDto> listar(UsuarioAutenticado usuario, CategoriaDocumento categoria, Long sectorId,
                                     String q) {
        AlcanceDocumentos alcance = AlcanceDocumentos.de(usuario, LocalDateTime.now(clock));
        List<Long> visibles = repository.findIdsVisibles(alcance.ahora(), alcance.verTodo(), alcance.sectorId());
        if (visibles.isEmpty()) {
            return List.of();
        }
        String texto = q == null ? null : q.trim().toLowerCase();
        return repository.findConDetalle(visibles).stream()
                .filter(d -> categoria == null || d.getCategoria() == categoria)
                .filter(d -> sectorId == null || d.getSector() == null || d.getSector().getId().equals(sectorId))
                .filter(d -> texto == null || texto.isEmpty()
                        || d.getTitulo().toLowerCase().contains(texto)
                        || (d.getDescripcion() != null && d.getDescripcion().toLowerCase().contains(texto)))
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentoDto> protocolosDeSector(Long sectorId, int limite) {
        return repository.findVigentesPorCategoriaYSector(CategoriaDocumento.PROTOCOLO, sectorId,
                LocalDateTime.now(clock)).stream().limit(limite).map(this::toDto).toList();
    }

    @Transactional
    public DocumentoDto crear(GuardarDocumentoRequest req, UsuarioAutenticado u) {
        Documento d = new Documento(req.titulo().trim(), req.descripcion(), req.categoria(), req.url().trim(),
                sector(req.sectorId()), req.version(), usuarioRepository.getReferenceById(u.id()),
                LocalDateTime.now(clock), vigencia.resolver(req.vigenteHasta()));
        return toDto(repository.save(d));
    }

    /**
     * Si cambian el título o la versión, el índice queda desactualizado: se borran los fragmentos y se
     * reindexa después del commit. Si cambian el sector, la categoría o la vigencia, no: los permisos se
     * resuelven en cada búsqueda con un JOIN a documentos, sin copiarlos al índice.
     */
    @Transactional
    public DocumentoDto actualizar(Long id, GuardarDocumentoRequest req) {
        Documento d = buscar(id);
        String titulo = req.titulo().trim();
        boolean cambiaIndice = !Objects.equals(d.getTitulo(), titulo) || !Objects.equals(d.getVersion(), req.version());
        d.setTitulo(titulo);
        d.setDescripcion(req.descripcion());
        d.setCategoria(req.categoria());
        d.setUrl(req.url().trim());
        d.setSector(sector(req.sectorId()));
        d.setVersion(req.version());
        d.setVigenteHasta(vigencia.resolver(req.vigenteHasta()));
        d.setPublicadoEn(LocalDateTime.now(clock));
        if (cambiaIndice) {
            invalidarIndice(d);
        }
        return toDto(d);
    }

    /** Renovar reactiva el documento; si había perdido sus fragmentos (por una baja), se reindexa. */
    @Transactional
    public DocumentoDto renovar(Long id, LocalDateTime nuevaVigencia) {
        Documento d = buscar(id);
        d.setVigenteHasta(vigencia.resolver(nuevaVigencia));
        d.setActivo(true);
        if (d.tieneContenido() && d.getIndexacionEstado() != EstadoIndexacion.INDEXADO) {
            invalidarIndice(d);
        }
        return toDto(d);
    }

    /** Baja lógica: el documento deja de verse y sus fragmentos se borran en la misma transacción. */
    @Transactional
    public void eliminar(Long id) {
        Documento d = buscar(id);
        d.setActivo(false);
        fragmentoRepository.borrarDeDocumento(d.getId());
        d.setIndexacion(d.tieneContenido() ? EstadoIndexacion.PENDIENTE : EstadoIndexacion.SIN_CONTENIDO, null);
    }

    /**
     * El PDF propio de un documento. El permiso va en el SQL (mismo predicado que el listado y el asistente):
     * si no existe, no le corresponde, es un enlace externo o falta el archivo, la respuesta es la misma 404,
     * para no confirmar que el documento existe.
     */
    @Transactional(readOnly = true)
    public ArchivosBiblioteca.ArchivoPdf pdf(UsuarioAutenticado usuario, long id) {
        AlcanceDocumentos alcance = AlcanceDocumentos.de(usuario, LocalDateTime.now(clock));
        return repository.findUrlVisible(id, alcance.ahora(), alcance.verTodo(), alcance.sectorId())
                .flatMap(archivos::resolver)
                .orElseThrow(() -> new RecursoNoEncontradoException(DOCUMENTO_NO_ENCONTRADO));
    }

    @Transactional(readOnly = true)
    public List<DocumentoDto> porVencer() {
        LocalDateTime ahora = LocalDateTime.now(clock);
        return repository.findByActivoTrueAndVigenteHastaBetweenOrderByVigenteHastaAsc(ahora,
                ahora.plusDays(vigencia.getAvisoVencimientoDias())).stream().map(this::toDto).toList();
    }

    // --- Texto para el asistente ---

    @Transactional(readOnly = true)
    public ContenidoDto contenido(Long id) {
        return toContenidoDto(buscar(id));
    }

    /**
     * Guarda el texto pegado. Si cambió, los fragmentos viejos se borran en esta misma transacción (el
     * asistente nunca cita texto que ya no está) y la indexación corre después del commit.
     */
    @Transactional
    public ContenidoDto guardarContenido(Long id, String texto) {
        Documento d = buscar(id);
        String nuevo = texto == null || texto.isBlank() ? null : texto.strip();
        if (!Objects.equals(nuevo, d.getContenido())) {
            d.setContenido(nuevo);
            invalidarIndice(d);
        }
        return toContenidoDto(d);
    }

    /**
     * Reindexa ya (botón "Reindexar" cuando quedó en ERROR o PENDIENTE). Sin @Transactional a propósito:
     * llama a Gemini y no debe retener una conexión ni una transacción mientras espera.
     */
    public ContenidoDto reindexar(Long id) {
        if (!disponibilidad.habilitado()) {
            throw new AsistenteNoDisponibleException(
                    "El asistente no está disponible: falta la API key de Gemini o la base no tiene pgvector");
        }
        Documento d = repository.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Documento", id));
        if (!d.tieneContenido()) {
            throw new ReglaNegocioException("El documento no tiene texto cargado para el asistente");
        }
        if (!d.esVisibleEn(LocalDateTime.now(clock))) {
            throw new ReglaNegocioException("El documento está vencido o dado de baja: renovalo antes de reindexar");
        }
        indexador.indexar(id);
        return contenido(id);
    }

    private void invalidarIndice(Documento d) {
        fragmentoRepository.borrarDeDocumento(d.getId());
        if (d.tieneContenido()) {
            d.setIndexacion(EstadoIndexacion.PENDIENTE, null);
            eventos.publishEvent(new DocumentoModificadoEvent(d.getId()));
        } else {
            d.setIndexacion(EstadoIndexacion.SIN_CONTENIDO, null);
        }
    }

    DocumentoDto toDto(Documento d) {
        return new DocumentoDto(d.getId(), d.getTitulo(), d.getDescripcion(), d.getCategoria(), d.getUrl(),
                ArchivosBiblioteca.tienePdf(d.getUrl()), SectorResumenDto.de(d.getSector()), d.getVersion(),
                d.getPublicadoPor().getNombreCompleto(),
                d.getPublicadoEn(), d.getVigenteHasta(), vigencia.porVencer(d.getVigenteHasta()),
                d.tieneContenido(), d.getIndexacionEstado());
    }

    private ContenidoDto toContenidoDto(Documento d) {
        return new ContenidoDto(d.getId(), d.getTitulo(), d.getContenido(), d.getIndexacionEstado(),
                d.getIndexadoEn(), fragmentoRepository.contarDeDocumento(d.getId()), disponibilidad.habilitado());
    }

    private Sector sector(Long sectorId) {
        if (sectorId == null) {
            return null;
        }
        return sectorRepository.findById(sectorId)
                .orElseThrow(() -> new RecursoNoEncontradoException("Sector", sectorId));
    }

    private Documento buscar(Long id) {
        return repository.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Documento", id));
    }
}
