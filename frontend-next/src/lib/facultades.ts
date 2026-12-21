import { TIPO_AVISO, TIPO_EVENTO } from "@/lib/etiquetas";
import type {
  AlcancePublicacion,
  FacultadPublicacion,
  PublicacionPermitida,
  TipoAviso,
  TipoEvento,
  TipoPublicacion,
  UsuarioActual,
} from "@/lib/tipos";

/**
 * Facultades de publicación: textos y la facultad que habilita cada tipo. Espejo de FacultadPublicacion y de
 * ReglasPublicacion del backend: si cambia una etiqueta o el mensaje allá, cambia acá.
 * Esto decide qué mostrar; quién publica qué lo valida el backend.
 */

export interface InfoFacultad {
  etiqueta: string;
  descripcion: string;
}

export const FACULTADES: Record<FacultadPublicacion, InfoFacultad> = {
  PUBLICA_CAMBIOS_HORARIO: {
    etiqueta: "Publica cambios de horario",
    descripcion: "Avisos de cambio de horario para todo el Centro o las áreas que elija.",
  },
  PUBLICA_NOVEDADES_Y_PROTOCOLOS: {
    etiqueta: "Publica novedades y protocolos",
    descripcion: "Novedades, eventos, reuniones y ateneos de la Agenda para todo el Centro o las áreas que elija.",
  },
  PUBLICA_CAPACITACIONES: {
    etiqueta: "Publica capacitaciones",
    descripcion: "Capacitaciones en la Agenda para todo el Centro o las áreas que elija.",
  },
  PUBLICA_URGENTES: {
    etiqueta: "Publica urgentes",
    descripcion: "Avisos urgentes, que notifican al momento, para todo el Centro o las áreas que elija.",
  },
};

/** En el orden del enum del backend. */
export const LISTA_FACULTADES = Object.keys(FACULTADES) as FacultadPublicacion[];

export const ETIQUETA_TIPO: Record<TipoPublicacion, string> = { ...TIPO_AVISO, ...TIPO_EVENTO };

export const FACULTAD_DE_TIPO: Record<TipoPublicacion, FacultadPublicacion> = {
  NOVEDAD: "PUBLICA_NOVEDADES_Y_PROTOCOLOS",
  CAMBIO_HORARIO: "PUBLICA_CAMBIOS_HORARIO",
  URGENTE: "PUBLICA_URGENTES",
  EVENTO: "PUBLICA_NOVEDADES_Y_PROTOCOLOS",
  CAPACITACION: "PUBLICA_CAPACITACIONES",
  REUNION: "PUBLICA_NOVEDADES_Y_PROTOCOLOS",
  ATENEO: "PUBLICA_NOVEDADES_Y_PROTOCOLOS",
};

export const TIPOS_AVISO = ["NOVEDAD", "CAMBIO_HORARIO", "URGENTE"] as const satisfies readonly TipoAviso[];
export const TIPOS_EVENTO = ["EVENTO", "CAPACITACION", "REUNION", "ATENEO"] as const satisfies readonly TipoEvento[];

/** El mismo texto que PublicacionNoPermitidaException (ReglasPublicacion.mensajeNoPermitido). */
export function mensajeNoPermitido(tipo: TipoPublicacion): string {
  return `No podés publicar «${ETIQUETA_TIPO[tipo]}». Lo habilita la facultad «${FACULTADES[FACULTAD_DE_TIPO[tipo]].etiqueta}», que asigna Gestión.`;
}

type ConPublicacion = Pick<UsuarioActual, "publicacion"> | null | undefined;

/** Los tipos de la lista que la persona puede publicar, con su alcance, en el orden de la lista. */
export function permitidos<T extends TipoPublicacion>(
  u: ConPublicacion,
  tipos: readonly T[],
): (PublicacionPermitida & { tipo: T })[] {
  const lista = u?.publicacion ?? [];
  return tipos.flatMap((t) => lista.filter((p): p is PublicacionPermitida & { tipo: T } => p.tipo === t));
}

/** Mapa tipo → alcance de lo que la persona puede publicar. */
export function alcancesDe(u: ConPublicacion): Partial<Record<TipoPublicacion, AlcancePublicacion>> {
  return Object.fromEntries((u?.publicacion ?? []).map((p) => [p.tipo, p.alcance]));
}
