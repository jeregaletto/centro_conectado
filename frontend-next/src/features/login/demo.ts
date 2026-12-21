import { ETIQUETA_TIPO, FACULTAD_DE_TIPO } from "@/lib/facultades";
import type { FacultadPublicacion, Permiso, PublicacionPermitida, Rol, TipoPublicacion } from "@/lib/tipos";

/** Un usuario de prueba del selector del login. Sin contraseña: esa la manda el servidor, y solo en modo demo. */
export interface UsuarioDemo {
  usuario: string;
  rol: Rol;
  etiqueta: string;
  nombre: string;
  apellido: string;
  puesto: string;
  sector: string;
  /** Las que le asigna el DataSeeder. Se muestran en la tarjeta del selector. */
  facultades: FacultadPublicacion[];
}

/** Mismos usuarios que carga el DataSeeder del backend. Personas ficticias. Solo para el modo demo. */
export const USUARIOS_DEMO: readonly UsuarioDemo[] = [
  { usuario: "direccion", rol: "DIRECCION", etiqueta: "Dirección", nombre: "Laura", apellido: "Méndez", puesto: "Directora", sector: "Dirección General", facultades: [] },
  { usuario: "comunicacion", rol: "COMUNICACION", etiqueta: "Calidad y comunicación", nombre: "Pablo", apellido: "Ríos", puesto: "Encargado de calidad y comunicación", sector: "Gestión de calidad y comunicación", facultades: ["PUBLICA_NOVEDADES_Y_PROTOCOLOS"] },
  { usuario: "referente.neuro", rol: "REFERENTE", etiqueta: "Referente de sector", nombre: "Marta", apellido: "Gómez", puesto: "Coordinadora de Neurorehabilitación Adultos", sector: "Neurorehabilitación · Adultos", facultades: [] },
  { usuario: "terapista", rol: "PROFESIONAL", etiqueta: "Profesional", nombre: "Diego", apellido: "Sosa", puesto: "Terapista ocupacional", sector: "Neurorehabilitación · Adultos", facultades: [] },
  { usuario: "kinesio", rol: "PROFESIONAL", etiqueta: "Profesional", nombre: "Ana", apellido: "Torres", puesto: "Kinesióloga", sector: "Traumatología", facultades: [] },
  { usuario: "administracion", rol: "ADMINISTRATIVO", etiqueta: "Administrativo", nombre: "Carla", apellido: "Núñez", puesto: "Administrativa", sector: "Administración y recepción", facultades: ["PUBLICA_CAMBIOS_HORARIO"] },
  { usuario: "docencia", rol: "PROFESIONAL", etiqueta: "Profesional", nombre: "Lucía", apellido: "Herrera", puesto: "Coordinadora de docencia", sector: "DICAD", facultades: ["PUBLICA_CAPACITACIONES"] },
  { usuario: "maestranza", rol: "MAESTRANZA", etiqueta: "Maestranza", nombre: "Rosa", apellido: "Benítez", puesto: "Auxiliar de limpieza", sector: "Mantenimiento y maestranza", facultades: [] },
];

const TODOS: Permiso[] = [
  "PUBLICAR_GENERAL",
  "PUBLICAR_SECTOR",
  "MODERAR_AVISOS",
  "VER_LECTURAS",
  "GESTIONAR_TAREAS_GENERAL",
  "GESTIONAR_TAREAS_SECTOR",
  "GESTIONAR_BUZON",
  "GESTIONAR_BIBLIOTECA",
  "GESTIONAR_USUARIOS",
  "VER_TODOS_LOS_PEDIDOS",
];

/** Espejo de Rol.java, solo para la vista previa sin servidor. */
export const PERMISOS_DEMO: Record<Rol, Permiso[]> = {
  DIRECCION: TODOS,
  COMUNICACION: TODOS.filter((p) => p !== "PUBLICAR_GENERAL" && p !== "PUBLICAR_SECTOR"),
  REFERENTE: ["PUBLICAR_SECTOR", "GESTIONAR_TAREAS_SECTOR", "VER_LECTURAS"],
  PROFESIONAL: [],
  ADMINISTRATIVO: [],
  MAESTRANZA: [],
};

export const QUE_PUEDE: Record<Permiso, string> = {
  PUBLICAR_GENERAL: "Publicar todo tipo de aviso y evento para todo el Centro",
  PUBLICAR_SECTOR: "Publicar novedades, urgentes, eventos y reuniones para tu sector",
  MODERAR_AVISOS: "Renovar y quitar avisos y eventos de cualquier persona",
  VER_LECTURAS: "Ver quién leyó cada aviso importante",
  GESTIONAR_TAREAS_GENERAL: "Armar el checklist de tareas de cualquier sector",
  GESTIONAR_TAREAS_SECTOR: "Armar el checklist de tareas de tu sector y ver el avance",
  GESTIONAR_BUZON: "Responder el buzón dentro de las 72 h",
  GESTIONAR_BIBLIOTECA: "Publicar y renovar protocolos y manuales",
  GESTIONAR_USUARIOS: "Dar de alta personas y asignar referentes",
  VER_TODOS_LOS_PEDIDOS: "Ver los pedidos entre todas las áreas",
};

export const BASE_COMPLETA = [
  "Leer y confirmar los avisos fijados",
  "Ver la agenda y agregar eventos a tu calendario",
  "Hacer pedidos e interconsultas a otras áreas, con plazo",
  "Escribir al buzón, con opción anónima",
];

const TIPOS: readonly TipoPublicacion[] = [
  "NOVEDAD",
  "CAMBIO_HORARIO",
  "URGENTE",
  "EVENTO",
  "CAPACITACION",
  "REUNION",
  "ATENEO",
];
const DEL_REFERENTE: readonly TipoPublicacion[] = ["NOVEDAD", "URGENTE", "EVENTO", "REUNION", "ATENEO"];

/**
 * Espejo de ReglasPublicacion.java, solo para la vista previa sin servidor (con servidor lo calcula el backend):
 * Dirección todo; con facultad, ese tipo a todo el Centro; referente, lo suyo para su área.
 */
export function publicacionDemo(rol: Rol, facultades: readonly FacultadPublicacion[]): PublicacionPermitida[] {
  return TIPOS.flatMap((tipo): PublicacionPermitida[] => {
    const etiqueta = ETIQUETA_TIPO[tipo];
    if (rol === "DIRECCION" || facultades.includes(FACULTAD_DE_TIPO[tipo])) return [{ tipo, etiqueta, alcance: "CENTRO" }];
    if (rol === "REFERENTE" && DEL_REFERENTE.includes(tipo)) return [{ tipo, etiqueta, alcance: "AREA" }];
    return [];
  });
}
