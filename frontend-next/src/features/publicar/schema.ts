import { z } from "zod";

import { M } from "@/features/comun/mensajes";
import { mensajeNoPermitido, TIPOS_AVISO, TIPOS_EVENTO } from "@/lib/facultades";
import type { AlcancePublicacion, TipoPublicacion } from "@/lib/tipos";

export const MENSAJE_SOLO_TU_SECTOR = "Como referente solo podés publicar para tu sector";
/** Mismo texto que AvisoService.MENSAJE_RIGE_DESDE del backend. */
export const MENSAJE_RIGE_DESDE = "Indicá desde qué día rige el cambio de horario";

/**
 * Qué puede publicar la persona y a quién (espejo de AlcancePublicacionService del backend): por cada tipo, CENTRO
 * (cualquier área o todo el Centro, lista vacía) o AREA (solo su área). Un tipo que no está no se puede publicar.
 */
export interface Alcance {
  porTipo: Partial<Record<TipoPublicacion, AlcancePublicacion>>;
  sectorPropio: number;
}

const ids = z.array(z.number().int().positive());

/** Las dos reglas que dependen del tipo: que se pueda publicar y que el destino esté a su alcance. */
function validarAlcance(alcance: Alcance) {
  return (v: { tipo: TipoPublicacion; sectorIds: number[] }, ctx: z.RefinementCtx) => {
    const a = alcance.porTipo[v.tipo];
    if (!a) {
      ctx.addIssue({ code: "custom", path: ["tipo"], message: mensajeNoPermitido(v.tipo) });
    } else if (a === "AREA" && !v.sectorIds.every((id) => id === alcance.sectorPropio)) {
      ctx.addIssue({ code: "custom", path: ["sectorIds"], message: MENSAJE_SOLO_TU_SECTOR });
    }
  };
}

/** GuardarAvisoRequest */
export function avisoSchema(alcance: Alcance) {
  return z
    .object({
      titulo: z.string().trim().min(1, M.vacio).max(150, M.tamano(0, 150)),
      cuerpo: z.string().trim().min(1, M.vacio).max(4000, M.tamano(0, 4000)),
      tipo: z.enum(TIPOS_AVISO, { error: M.nulo }),
      fijado: z.boolean(),
      requiereLectura: z.boolean(),
      vigenteHasta: z.string().nullable(),
      rigeDesde: z.string().nullable(),
      sectorIds: ids,
    })
    .superRefine((v, ctx) => {
      validarAlcance(alcance)(v, ctx);
      // Un cambio de horario dice desde cuándo rige: la Agenda lo muestra ese día. Si no puede publicarlo, ese
      // es el error (como el 403 del backend, que llega antes que la validación).
      if (v.tipo === "CAMBIO_HORARIO" && alcance.porTipo.CAMBIO_HORARIO && !v.rigeDesde) {
        ctx.addIssue({ code: "custom", path: ["rigeDesde"], message: MENSAJE_RIGE_DESDE });
      }
    });
}

/** GuardarEventoRequest */
export function eventoSchema(alcance: Alcance) {
  return z
    .object({
      titulo: z.string().trim().min(1, M.vacio).max(150, M.tamano(0, 150)),
      descripcion: z.string().trim().max(2000, M.tamano(0, 2000)).nullable(),
      tipo: z.enum(TIPOS_EVENTO, { error: M.nulo }),
      lugar: z.string().trim().max(150, M.tamano(0, 150)).nullable(),
      inicio: z.string({ error: M.nulo }).min(1, M.nulo),
      fin: z.string({ error: M.nulo }).min(1, M.nulo),
      recordatorioMinutos: z.number().int().min(5, M.minimo(5)).max(10080, M.maximo(10080)).nullable(),
      sectorIds: ids,
    })
    .refine((v) => !v.inicio || !v.fin || v.fin > v.inicio, {
      path: ["fin"],
      message: "El evento tiene que terminar después de empezar",
    })
    .superRefine(validarAlcance(alcance));
}
