import type { ReactNode } from "react";

import type { Contacto, PublicacionPermitida, Rol, UsuarioActual, Vista } from "@/lib/tipos";
import { crearStoreSesion, StoreSesionContext } from "@/stores/usuario";

/** Persona de prueba para los tests de pantallas (sin datos reales). */
export function persona(
  rol: Rol,
  opciones: { vista?: Vista; permisos?: UsuarioActual["permisos"]; publicacion?: PublicacionPermitida[] } = {},
): UsuarioActual {
  return {
    id: 1,
    usuario: "persona",
    nombre: "Persona",
    apellido: "De prueba",
    puesto: "Puesto",
    rol,
    rolEtiqueta: rol,
    vista: opciones.vista ?? "COMPLETA",
    sector: { id: 1, codigo: "NEURO_ADULTOS", nombre: "Neurorehabilitación · Adultos" },
    permisos: opciones.permisos ?? [],
    facultades: [],
    publicacion: opciones.publicacion ?? [],
    debeCambiarPassword: false,
    areaConfirmada: true,
  };
}

export function conSesion(usuario: UsuarioActual, hijos: ReactNode) {
  return <StoreSesionContext.Provider value={crearStoreSesion(usuario)}>{hijos}</StoreSesionContext.Provider>;
}

export function contacto(id: number, nombre: string, extra: Partial<Contacto> = {}): Contacto {
  return { id, nombre, puesto: "Puesto", sector: "Área", telefono: null, interno: null, email: null, ...extra };
}
