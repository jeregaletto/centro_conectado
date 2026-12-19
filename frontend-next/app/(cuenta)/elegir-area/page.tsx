import type { Metadata } from "next";

import { ErrorPantalla } from "@/components/ErrorPantalla";
import { PantallaElegirArea } from "@/features/area/PantallaElegirArea";
import { cargar, usuarioActual } from "@/lib/api/servidor";

export const metadata: Metadata = { title: "Tu área" };

export default async function PaginaElegirArea() {
  const [usuario, r] = await Promise.all([usuarioActual(), cargar((api) => api.directorio.sectores())]);
  if (!r.ok) return <ErrorPantalla titulo="Tu área" error={r.error} />;
  return <PantallaElegirArea usuario={usuario} sectores={r.datos} />;
}
