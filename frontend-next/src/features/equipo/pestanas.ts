/** Pestañas de Equipo. Módulo sin "use client": lo usa también la página del servidor (?pestana=). */
export type PestanaEquipo = "organigrama" | "directorio" | "acudir";

export const PESTANAS_EQUIPO: { valor: PestanaEquipo; texto: string }[] = [
  { valor: "organigrama", texto: "Organigrama" },
  { valor: "directorio", texto: "Directorio" },
  { valor: "acudir", texto: "A quién acudir" },
];

export function esPestanaEquipo(x: unknown): x is PestanaEquipo {
  return PESTANAS_EQUIPO.some((p) => p.valor === x);
}
