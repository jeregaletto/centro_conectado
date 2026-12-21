import { crearHttp } from "@/lib/api/client";
import type { UsuarioActual } from "@/lib/tipos";

/** Habla con el Route Handler /api/session/area: el backend devuelve un token nuevo y solo ese handler toca la cookie. */
const httpSesion = crearHttp({ base: "/api" });

/** codigo: el código de acceso del área nueva, cuando se cambia de área (lo valida el backend). */
export function elegirArea(sectorId: number, codigo?: string): Promise<{ usuario: UsuarioActual }> {
  return httpSesion.pedir<{ usuario: UsuarioActual }>("PUT", "/session/area", codigo ? { sectorId, codigo } : { sectorId });
}
