import type { NombreIcono } from "@/lib/iconos";
import type { Permiso, Rol, UsuarioActual } from "@/lib/tipos";

/**
 * Qué ve cada rol. Una sola fuente de verdad para toda la app.
 * Esto decide qué botones mostrar; la seguridad real la aplica el backend.
 */

export type ClavePantalla =
  | "inicio"
  | "agenda"
  | "miPuesto"
  | "pedidos"
  | "buzon"
  | "equipo"
  | "biblioteca"
  | "publicar"
  | "gestion"
  | "mas"
  | "notificaciones";

export interface Pantalla {
  etiqueta: string;
  href: string;
  icono: NombreIcono;
  /** Texto corto para los accesos de Inicio. */
  ayuda?: string;
}

export const PANTALLAS: Record<ClavePantalla, Pantalla> = {
  inicio: { etiqueta: "Inicio", href: "/inicio", icono: "casa" },
  agenda: { etiqueta: "Agenda", href: "/agenda", icono: "calendario" },
  miPuesto: { etiqueta: "Mi puesto", href: "/mi-puesto", icono: "check", ayuda: "Tus tareas de hoy" },
  pedidos: { etiqueta: "Pedidos", href: "/pedidos", icono: "flechas", ayuda: "Entre áreas, con plazo" },
  buzon: { etiqueta: "Buzón", href: "/buzon", icono: "buzon", ayuda: "Quejas y sugerencias, con opción anónima" },
  equipo: { etiqueta: "Equipo", href: "/equipo", icono: "personas", ayuda: "Organigrama, directorio y a quién acudir" },
  biblioteca: { etiqueta: "Biblioteca", href: "/biblioteca", icono: "libro", ayuda: "Protocolos y manuales" },
  publicar: { etiqueta: "Publicar", href: "/publicar", icono: "mas", ayuda: "Avisos y eventos" },
  gestion: { etiqueta: "Gestión", href: "/gestion", icono: "panel", ayuda: "Buzón, tareas, pedidos y usuarios" },
  mas: { etiqueta: "Mi cuenta", href: "/mas", icono: "menu", ayuda: "Notificaciones, contraseña y cerrar sesión" },
  notificaciones: { etiqueta: "Notificaciones", href: "/notificaciones", icono: "campana" },
};

/** Color de cada rol (encabezado y tarjetas del login). Los valores viven en app/globals.css (--rol-*). */
export const COLOR_ROL: Record<Rol, string> = {
  DIRECCION: "var(--rol-direccion)",
  COMUNICACION: "var(--rol-comunicacion)",
  REFERENTE: "var(--rol-referente)",
  PROFESIONAL: "var(--rol-profesional)",
  ADMINISTRATIVO: "var(--rol-administrativo)",
  MAESTRANZA: "var(--rol-maestranza)",
};

type ConPermisos = Pick<UsuarioActual, "permisos"> | null | undefined;

export function tiene(u: ConPermisos, permiso: Permiso): boolean {
  return !!u && Array.isArray(u.permisos) && u.permisos.includes(permiso);
}

export function tieneAlguno(u: ConPermisos, permisos: readonly Permiso[]): boolean {
  return permisos.some((p) => tiene(u, p));
}

type ConPublicacion = Pick<UsuarioActual, "permisos" | "publicacion"> | null | undefined;

/** Si puede publicar al menos un tipo (rol + facultades, calculado por el backend en GET /auth/me). */
export function puedePublicar(u: Pick<UsuarioActual, "publicacion"> | null | undefined): boolean {
  return !!u && Array.isArray(u.publicacion) && u.publicacion.length > 0;
}

/** Renovar y quitar avisos de otros (Dirección y Calidad). */
export function puedeModerar(u: ConPermisos): boolean {
  return tiene(u, "MODERAR_AVISOS");
}

/** Publicar aparece para quien publica algo o modera lo publicado (en ese caso, solo con la pestaña Publicados). */
export function accedeAPublicar(u: ConPublicacion): boolean {
  return puedePublicar(u) || puedeModerar(u);
}

export type SeccionGestion = "buzon" | "tareas" | "pedidos" | "usuarios";

export const ETIQUETA_SECCION: Record<SeccionGestion, string> = {
  buzon: "Buzón",
  tareas: "Tareas",
  pedidos: "Pedidos",
  usuarios: "Usuarios",
};

/** Pestañas de Gestión que le corresponden a cada persona, en orden. */
export function seccionesGestion(u: ConPermisos): SeccionGestion[] {
  const s: SeccionGestion[] = [];
  if (tiene(u, "GESTIONAR_BUZON")) s.push("buzon");
  if (tieneAlguno(u, ["GESTIONAR_TAREAS_GENERAL", "GESTIONAR_TAREAS_SECTOR"])) s.push("tareas");
  if (tiene(u, "VER_TODOS_LOS_PEDIDOS")) s.push("pedidos");
  if (tiene(u, "GESTIONAR_USUARIOS")) s.push("usuarios");
  return s;
}

export function puedeGestionar(u: ConPermisos): boolean {
  return seccionesGestion(u).length > 0;
}

type ConVista = Pick<UsuarioActual, "vista" | "permisos"> | null | undefined;

/**
 * Navegación principal: 5 ítems fijos en la vista completa, iguales para todos los roles. Maestranza (vista SIMPLE)
 * conserva sus 4 botones grandes. Pedidos, Buzón, Publicar, Gestión y Mi cuenta se abren desde Inicio.
 */
export function menuPara(u: ConVista): ClavePantalla[] {
  if (!u) return [];
  if (u.vista === "SIMPLE") return ["inicio", "miPuesto", "pedidos", "buzon"];
  return ["inicio", "miPuesto", "agenda", "biblioteca", "equipo"];
}

type ConVistaYPublicacion = Pick<UsuarioActual, "vista" | "permisos" | "publicacion"> | null | undefined;

/**
 * Accesos de Inicio a lo que no está en la barra. Publicar y Gestión, solo para quien tiene permiso (según
 * GET /auth/me); en la vista simple, Pedidos y Buzón ya están en la barra.
 */
export function accesosInicio(u: ConVistaYPublicacion): ClavePantalla[] {
  if (!u) return [];
  const accesos: ClavePantalla[] = u.vista === "SIMPLE" ? [] : ["pedidos", "buzon"];
  if (accedeAPublicar(u)) accesos.push("publicar");
  if (puedeGestionar(u)) accesos.push("gestion");
  accesos.push("mas");
  return accesos;
}

/** Ítem de la barra que se marca con aria-current para una ruta; null si la pantalla no está en la barra. */
export function pestanaActiva(pathname: string, u: ConVista): ClavePantalla | null {
  const barra = menuPara(u);
  const clave = barra.find((k) => {
    const href = PANTALLAS[k].href;
    return pathname === href || pathname.startsWith(href + "/");
  });
  return clave ?? null;
}

/** Adónde va cada persona al entrar. */
export function destinoInicial(
  u: (Pick<UsuarioActual, "debeCambiarPassword"> & Partial<Pick<UsuarioActual, "areaConfirmada">>) | null | undefined,
): string {
  if (u?.debeCambiarPassword) return "/login?cambiar=1";
  if (u?.areaConfirmada === false) return "/elegir-area";
  return PANTALLAS.inicio.href;
}
