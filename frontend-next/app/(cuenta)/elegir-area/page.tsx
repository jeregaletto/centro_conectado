import type { Metadata } from "next";

import { ErrorPantalla } from "@/components/ErrorPantalla";
import { PantallaElegirArea } from "@/features/area/PantallaElegirArea";
import { pistaCodigoArea } from "@/features/login/credencialesDemo";
import { cargar, usuarioActual } from "@/lib/api/servidor";

export const metadata: Metadata = { title: "Tu área" };

export default async function PaginaElegirArea() {
  const [usuario, r] = await Promise.all([usuarioActual(), cargar((api) => api.directorio.sectores())]);
  if (!r.ok) return <ErrorPantalla titulo="Tu área" error={r.error} />;
  // key = área actual: después de un cambio, la pantalla arranca de cero (sin el estado de la visita anterior).
  return (
    <PantallaElegirArea key={usuario.sector.id} usuario={usuario} sectores={r.datos} pistaCodigo={pistaCodigoArea()} />
  );
}
