import { describe, expect, it } from "vitest";

import { agruparAreas } from "@/features/area/agrupar";
import { elegirAreaSchema } from "@/features/area/schema";
import type { Sector, TipoArea } from "@/lib/tipos";

let id = 0;
const area = (nombre: string, tipo: TipoArea, grupo: string | null = null, seleccionable = tipo !== "CONDUCCION"): Sector => ({
  id: ++id,
  codigo: nombre.toUpperCase(),
  nombre,
  descripcion: null,
  tipo,
  grupo,
  seleccionable,
  referente: null,
  integrantes: 0,
});

const adultos = area("Adultos", "ASISTENCIAL", "Neurorehabilitación");
const pediatrica = area("Pediátrica", "ASISTENCIAL", "Neurorehabilitación");
const neurociencias = area("Neurociencias cognitivas", "ASISTENCIAL");
const trauma = area("Traumatología", "ASISTENCIAL", "Reh. física y consultorios");
const laboratorio = area("Laboratorio biomecánico", "ASISTENCIAL");
const direccion = area("Dirección General", "CONDUCCION");
const calidad = area("Gestión de calidad y comunicación", "CONDUCCION");
const administracion = area("Administración y recepción", "APOYO");
const todas = [adultos, pediatrica, neurociencias, trauma, laboratorio, direccion, calidad, administracion];

describe("agruparAreas", () => {
  it("agrupa las sub-áreas bajo su servicio y las demás bajo su tipo, sin las de conducción", () => {
    expect(agruparAreas(todas, adultos.id).map((b) => [b.titulo, b.areas.map((a) => a.nombre)])).toEqual([
      ["Neurorehabilitación", ["Adultos", "Pediátrica"]],
      ["Servicios asistenciales", ["Neurociencias cognitivas", "Laboratorio biomecánico"]],
      ["Reh. física y consultorios", ["Traumatología"]],
      ["Apoyo", ["Administración y recepción"]],
    ]);
  });

  it("muestra el área actual aunque no se pueda elegir", () => {
    const bloques = agruparAreas(todas, direccion.id);
    expect(bloques.find((b) => b.titulo === "Conducción y docencia")?.areas).toEqual([direccion]);
    expect(bloques.flatMap((b) => b.areas)).not.toContain(calidad);
  });
});

describe("elegirAreaSchema", () => {
  it("pide un área", () => {
    expect(elegirAreaSchema.safeParse({ sectorId: 3 }).success).toBe(true);
    const r = elegirAreaSchema.safeParse({});
    expect(r.success).toBe(false);
    expect(r.error?.issues[0]?.message).toBe("Elegí tu área");
    expect(elegirAreaSchema.safeParse({ sectorId: 0 }).error?.issues[0]?.message).toBe("Elegí tu área");
  });
});
