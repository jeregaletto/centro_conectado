package com.centroconectado.api.agenda;

import java.util.EnumSet;
import java.util.Set;

import com.centroconectado.api.usuarios.Rol;

/**
 * Quiénes forman el equipo de gestión para la Agenda: los referentes (jefaturas de sección) y Dirección (que incluye
 * a Subgerencia). Sin rol nuevo: sale del rol que ya tiene cada persona.
 */
public final class EquipoDeGestion {

    public static final Set<Rol> ROLES = Set.copyOf(EnumSet.of(Rol.REFERENTE, Rol.DIRECCION));

    private EquipoDeGestion() {
    }

    public static boolean incluye(Rol rol) {
        return ROLES.contains(rol);
    }
}
