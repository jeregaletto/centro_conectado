package com.centroconectado.api.puesto;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.centroconectado.api.puesto.dto.DesbloqueoAreaDto;
import com.centroconectado.api.puesto.dto.DesbloqueoAreaRequest;
import com.centroconectado.api.security.UsuarioAutenticado;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** Desbloqueo de un área ajena con el código de acceso (solo lectura de tareas y avance). */
@RestController
public class AccesoAreaController {

    /** Encabezado con el token de desbloqueo en las lecturas de un área ajena. */
    public static final String ENCABEZADO = "X-Acceso-Area";

    private final AccesoAreaService service;

    public AccesoAreaController(AccesoAreaService service) {
        this.service = service;
    }

    /**
     * La IP es la del que llama: detrás del proxy de Next es la del servidor de Next (no se confía en
     * X-Forwarded-For, que cualquiera puede mandar). Por eso el límite por IP sirve sobre todo contra quien llama
     * directo al backend; el límite por persona es el que corta a cada usuario.
     */
    @PostMapping("/api/puesto/acceso-area")
    @PreAuthorize("isAuthenticated()")
    public DesbloqueoAreaDto desbloquear(@Valid @RequestBody DesbloqueoAreaRequest request,
                                         @AuthenticationPrincipal UsuarioAutenticado u,
                                         HttpServletRequest http) {
        return service.desbloquear(request.sectorId(), request.codigo(), u, http.getRemoteAddr());
    }
}
