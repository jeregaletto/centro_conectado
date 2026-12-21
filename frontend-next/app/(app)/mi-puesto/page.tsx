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
  // key = área: después de cambiar de área, Mi puesto arranca de cero con las tareas del área nueva (Next conserva
  // el estado de las pantallas visitadas, y la anterior seguía mostrando el área vieja).
  return (
    <PantallaMiPuesto
      key={r.datos.sector ?? ""}
      inicial={r.datos}
      sectores={sectores.ok ? sectores.datos : []}
      pistaCodigo={pistaCodigoArea()}
    />
  );
}
