/**
 * Ruta del PDF de un documento. Va por el proxy de Next (que agrega el token desde la cookie HttpOnly) y el
 * permiso lo decide el backend: si el usuario no puede verlo, la respuesta es 404. El front nunca arma URLs
 * directas al backend ni rutas de archivos.
 */
export function rutaPdf(documentoId: number): string {
  if (!Number.isSafeInteger(documentoId) || documentoId <= 0) {
    throw new Error(`Id de documento inválido: ${documentoId}`);
  }
  return `/api/proxy/biblioteca/documentos/${documentoId}/pdf`;
}
