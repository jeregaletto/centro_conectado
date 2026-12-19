import type { Sector, TipoArea } from "@/lib/tipos";

export interface BloqueAreas {
  titulo: string;
  areas: Sector[];
}

const TITULO_TIPO: Record<TipoArea, string> = {
  ASISTENCIAL: "Servicios asistenciales",
  CONDUCCION: "Conducción y docencia",
  APOYO: "Apoyo",
};

/**
 * Arma los bloques del selector: solo áreas que se pueden elegir, más el área actual aunque no se pueda elegir
 * (para que se vea dónde está la persona). Las sub-áreas de un mismo servicio van juntas bajo su grupo; las
 * que no tienen grupo, bajo su tipo. Los bloques salen en el orden en que aparece su primera área (el del PDF).
 */
export function agruparAreas(sectores: Sector[], actualId: number): BloqueAreas[] {
  const bloques = new Map<string, Sector[]>();
  for (const s of sectores) {
    if (!s.seleccionable && s.id !== actualId) continue;
    const titulo = s.grupo ?? TITULO_TIPO[s.tipo];
    const areas = bloques.get(titulo);
    if (areas) areas.push(s);
    else bloques.set(titulo, [s]);
  }
  return [...bloques].map(([titulo, areas]) => ({ titulo, areas }));
}
