import { TIPOS_AVISO, TIPOS_EVENTO } from "@/lib/facultades";
import type { PublicacionPermitida } from "@/lib/tipos";

/** Sin "use client": lo usan la página (servidor) y la pantalla (cliente). */
export type PestanaPublicar = "aviso" | "evento" | "publicados";

/** Las pestañas que le corresponden: Aviso y Evento solo si puede publicar algún tipo de cada uno. */
export function pestanasPublicar(publicacion: Pick<PublicacionPermitida, "tipo">[] | undefined): PestanaPublicar[] {
  const tipos = new Set((publicacion ?? []).map((p) => p.tipo));
  const pestanas: PestanaPublicar[] = [];
  if (TIPOS_AVISO.some((t) => tipos.has(t))) pestanas.push("aviso");
  if (TIPOS_EVENTO.some((t) => tipos.has(t))) pestanas.push("evento");
  pestanas.push("publicados");
  return pestanas;
}
