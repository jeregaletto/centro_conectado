import type { Metadata } from "next";

import { PantallaEquipo } from "@/features/equipo/PantallaEquipo";
import { esPestanaEquipo } from "@/features/equipo/pestanas";
import { cargar } from "@/lib/api/servidor";

export const metadata: Metadata = { title: "Equipo" };

export default async function PaginaEquipo({ searchParams }: PageProps<"/equipo">) {
  const { pestana } = await searchParams;
  const [personas, sectores, acudir] = await Promise.all([
    cargar((api) => api.directorio.buscar()),
    cargar((api) => api.directorio.sectores()),
    cargar((api) => api.directorio.aQuienAcudir()),
  ]);
  return (
    <PantallaEquipo
      pestanaInicial={esPestanaEquipo(pestana) ? pestana : "organigrama"}
      personasIniciales={personas.ok ? personas.datos : []}
      sectores={sectores.ok ? sectores.datos : []}
      aQuienAcudir={acudir.ok ? acudir.datos : []}
      errorPersonas={personas.ok ? null : personas.error}
      errorSecundario={!acudir.ok ? acudir.error : !sectores.ok ? sectores.error : null}
    />
  );
}
