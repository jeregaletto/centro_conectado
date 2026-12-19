import { crearHttp } from "@/lib/api/client";
import type { UsuarioActual } from "@/lib/tipos";

/** Habla con el Route Handler /api/session/area: el backend devuelve un token nuevo y solo ese handler toca la cookie. */
const httpSesion = crearHttp({ base: "/api" });

export function elegirArea(sectorId: number): Promise<{ usuario: UsuarioActual }> {
  return httpSesion.pedir<{ usuario: UsuarioActual }>("PUT", "/session/area", { sectorId });
}
