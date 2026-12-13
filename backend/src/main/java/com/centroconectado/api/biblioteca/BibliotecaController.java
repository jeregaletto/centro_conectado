package com.centroconectado.api.biblioteca;

import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.centroconectado.api.biblioteca.dto.ContenidoDto;
import com.centroconectado.api.biblioteca.dto.DocumentoDto;
import com.centroconectado.api.biblioteca.dto.GuardarContenidoRequest;
import com.centroconectado.api.biblioteca.dto.GuardarDocumentoRequest;
import com.centroconectado.api.common.dto.RenovarRequest;
import com.centroconectado.api.security.UsuarioAutenticado;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/biblioteca")
public class BibliotecaController {

    private static final String GESTIONA = "hasAuthority('GESTIONAR_BIBLIOTECA')";

    private final BibliotecaService service;

    public BibliotecaController(BibliotecaService service) {
        this.service = service;
    }

    /** Solo lo que el usuario puede ver: lo general y lo de su sector (Dirección y Calidad, todo). */
    @GetMapping
    public List<DocumentoDto> listar(@RequestParam(required = false) CategoriaDocumento categoria,
                                     @RequestParam(required = false) Long sectorId,
                                     @RequestParam(required = false) String q,
                                     @AuthenticationPrincipal UsuarioAutenticado u) {
        return service.listar(u, categoria, sectorId, q);
    }

    /**
     * El PDF de un documento, solo si el usuario puede verlo (mismo predicado que el listado y el asistente).
     * 404 tanto si no existe como si no le corresponde. inline: el navegador lo muestra; no-store: no queda en
     * cachés compartidas ni en el disco del navegador.
     */
    @GetMapping("/documentos/{id}/pdf")
    public ResponseEntity<Resource> pdf(@PathVariable long id, @AuthenticationPrincipal UsuarioAutenticado u) {
        ArchivosBiblioteca.ArchivoPdf pdf = service.pdf(u, id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(pdf.nombre()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(new FileSystemResource(pdf.ruta()));
    }

    @GetMapping("/por-vencer")
    @PreAuthorize(GESTIONA)
    public List<DocumentoDto> porVencer() {
        return service.porVencer();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTIONA)
    public DocumentoDto crear(@Valid @RequestBody GuardarDocumentoRequest request,
                              @AuthenticationPrincipal UsuarioAutenticado u) {
        return service.crear(request, u);
    }

    @PutMapping("/{id}")
    @PreAuthorize(GESTIONA)
    public DocumentoDto actualizar(@PathVariable Long id, @Valid @RequestBody GuardarDocumentoRequest request) {
        return service.actualizar(id, request);
    }

    @PostMapping("/{id}/renovar")
    @PreAuthorize(GESTIONA)
    public DocumentoDto renovar(@PathVariable Long id, @RequestBody(required = false) RenovarRequest request) {
        return service.renovar(id, request == null ? null : request.vigenteHasta());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(GESTIONA)
    public void eliminar(@PathVariable Long id) {
        service.eliminar(id);
    }

    /** Texto del documento que usa el asistente, con el estado de su índice. */
    @GetMapping("/{id}/contenido")
    @PreAuthorize(GESTIONA)
    public ContenidoDto contenido(@PathVariable Long id) {
        return service.contenido(id);
    }

    /** Carga o reemplaza el texto (pegado). Vacío = quitarlo. Se indexa después de guardar. */
    @PutMapping("/{id}/contenido")
    @PreAuthorize(GESTIONA)
    public ContenidoDto guardarContenido(@PathVariable Long id, @Valid @RequestBody GuardarContenidoRequest request) {
        return service.guardarContenido(id, request.texto());
    }

    /** Reindexa en el momento (por ejemplo, después de un ERROR por cuota agotada). */
    @PostMapping("/{id}/contenido/reindexar")
    @PreAuthorize(GESTIONA)
    public ContenidoDto reindexar(@PathVariable Long id) {
        return service.reindexar(id);
    }
}
