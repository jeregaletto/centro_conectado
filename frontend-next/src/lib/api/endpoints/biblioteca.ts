import { qs, type Http } from "../client";
import type {
  CategoriaDocumento,
  Documento,
  EstadoAsistente,
  FechaHora,
  GuardarDocumentoRequest,
  RespuestaAsistente,
} from "@/lib/tipos";

/**
 * Tiempo máximo que esperamos una respuesta del asistente. El backend corta antes (25 s por llamada a Gemini,
 * con respaldo incluido) y devuelve 503; esto cubre el caso en que ni eso llega.
 */
export const TIMEOUT_ASISTENTE_MS = 45_000;

export const biblioteca = (http: Http) => ({
  listar: (f?: { categoria?: CategoriaDocumento; sectorId?: number; q?: string }) =>
    http.pedir<Documento[]>("GET", "/biblioteca" + qs(f)),
  porVencer: () => http.pedir<Documento[]>("GET", "/biblioteca/por-vencer"),
  crear: (datos: GuardarDocumentoRequest) => http.pedir<Documento>("POST", "/biblioteca", datos),
  actualizar: (id: number, datos: GuardarDocumentoRequest) =>
    http.pedir<Documento>("PUT", `/biblioteca/${id}`, datos),
  renovar: (id: number, vigenteHasta?: FechaHora | null) =>
    http.pedir<Documento>("POST", `/biblioteca/${id}/renovar`, { vigenteHasta: vigenteHasta ?? null }),
  eliminar: (id: number) => http.pedir<void>("DELETE", `/biblioteca/${id}`),
  estadoAsistente: () => http.pedir<EstadoAsistente>("GET", "/biblioteca/asistente/estado"),
  preguntar: (pregunta: string) =>
    http.pedir<RespuestaAsistente>("POST", "/biblioteca/asistente", { pregunta }, { timeoutMs: TIMEOUT_ASISTENTE_MS }),
});
