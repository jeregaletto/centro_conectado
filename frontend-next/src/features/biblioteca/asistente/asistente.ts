import { z } from "zod";

import { SIN_CONEXION, TIEMPO_AGOTADO, esApiError, mensajeAmigable } from "@/lib/api/errores";

/** Igual que PreguntaRequest del backend: no vacía y hasta 500 caracteres. */
export const MAXIMO_PREGUNTA = 500;

export const preguntaSchema = z.object({
  pregunta: z
    .string()
    .trim()
    .min(1, "Escribí una pregunta")
    .max(MAXIMO_PREGUNTA, `La pregunta puede tener hasta ${MAXIMO_PREGUNTA} caracteres`),
});

export const TEXTOS = {
  deshabilitado:
    "El asistente no está disponible en este momento. Mientras tanto, podés buscar en la lista de documentos.",
  sinEstado: "No pudimos consultar el asistente. Mientras tanto, podés buscar en la lista de documentos.",
  noDisponible:
    "El asistente no pudo responder en este momento. Probá de nuevo en unos minutos o buscá en la lista de documentos.",
  limite: "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo.",
  tiempoAgotado: "El asistente tardó demasiado en responder. Probá de nuevo en un rato.",
  sinRespuesta: "Probá con otras palabras o buscá en la lista de documentos.",
  aviso: "Respuesta generada con IA a partir de los documentos del centro. Antes de actuar, revisá la fuente.",
} as const;

/** Dónde mostrar un error de la pregunta: debajo del campo o como mensaje general. Nunca detalles técnicos. */
export interface ErrorPregunta {
  campo: string | null;
  general: string | null;
}

export function errorDePregunta(e: unknown): ErrorPregunta {
  if (!esApiError(e)) return { campo: null, general: mensajeAmigable(e) };
  // 400: validación o datos de pacientes. El backend dice qué corregir en campos.pregunta.
  if (e.status === 400 && e.campos?.pregunta) return { campo: e.campos.pregunta, general: null };
  if (e.status === 429) return { campo: null, general: e.mensaje || TEXTOS.limite };
  if (e.status === 503) return { campo: null, general: TEXTOS.noDisponible };
  if (e.status === TIEMPO_AGOTADO) return { campo: null, general: TEXTOS.tiempoAgotado };
  if (e.status === SIN_CONEXION) return { campo: null, general: mensajeAmigable(e) };
  return { campo: null, general: mensajeAmigable(e) };
}
