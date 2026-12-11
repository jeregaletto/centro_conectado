package com.centroconectado.api.soporte;

import java.time.LocalDateTime;

import com.centroconectado.api.biblioteca.Documento;
import com.centroconectado.api.security.UsuarioAutenticado;
import com.centroconectado.api.usuarios.Rol;

/**
 * La regla de permisos escrita de nuevo, en Java y campo por campo, sin reusar el SQL ni los helpers del código
 * de producción. Los tests comparan contra esto lo que devuelven el listado y la búsqueda para todos los
 * documentos y todos los usuarios: si el SQL y esta regla no coinciden en un solo caso, el test falla.
 */
public final class OraculoPermisos {

    private OraculoPermisos() {
    }

    public static boolean puedeVer(UsuarioAutenticado usuario, Documento documento, LocalDateTime ahora) {
        if (!documento.isActivo() || documento.getVigenteHasta().isBefore(ahora)) {
            return false;
        }
        boolean todoElCentro = usuario.rol() == Rol.DIRECCION || usuario.rol() == Rol.COMUNICACION;
        return todoElCentro
                || documento.getSector() == null
                || documento.getSector().getId().equals(usuario.sectorId());
    }
}
