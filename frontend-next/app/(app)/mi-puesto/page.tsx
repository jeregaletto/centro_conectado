import type { Metadata } from "next";

import { ErrorPantalla } from "@/components/ErrorPantalla";
import { pistaCodigoArea } from "@/features/login/credencialesDemo";
import { PantallaMiPuesto } from "@/features/mi-puesto/PantallaMiPuesto";
import { cargar } from "@/lib/api/servidor";

export const metadata: Metadata = { title: "Mi puesto" };

export default async function PaginaMiPuesto() {
  const [r, sectores] = await Promise.all([
    cargar((api) => api.puesto.miPuesto()),
    cargar((api) => api.directorio.sectores()),
  ]);
  if (!r.ok) return <ErrorPantalla titulo="Mi puesto" error={r.error} />;
  return (
    <PantallaMiPuesto inicial={r.datos} sectores={sectores.ok ? sectores.datos : []} pistaCodigo={pistaCodigoArea()} />
  );
}
