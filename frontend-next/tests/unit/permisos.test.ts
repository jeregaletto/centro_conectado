import { describe, expect, it } from "vitest";

import {
  accedeAPublicar,
  destinoInicial,
  menuMas,
  menuPara,
  pestanaActiva,
  puedeGestionar,
  puedeModerar,
  puedePublicar,
  seccionesGestion,
  tiene,
} from "@/lib/permisos";
import type { Permiso, PublicacionPermitida, Vista } from "@/lib/tipos";

/** Espejo de Rol.java del backend. */
const TODOS: Permiso[] = [
  "PUBLICAR_GENERAL",
  "PUBLICAR_SECTOR",
  "MODERAR_AVISOS",
  "VER_LECTURAS",
  "GESTIONAR_TAREAS_GENERAL",
  "GESTIONAR_TAREAS_SECTOR",
  "GESTIONAR_BUZON",
  "GESTIONAR_BIBLIOTECA",
  "GESTIONAR_USUARIOS",
  "VER_TODOS_LOS_PEDIDOS",
];
const u = (vista: Vista, permisos: Permiso[], publicacion: PublicacionPermitida[] = []) => ({
  vista,
  permisos,
  publicacion,
  debeCambiarPassword: false,
});
const centro = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "CENTRO" });
const area = (tipo: PublicacionPermitida["tipo"]): PublicacionPermitida => ({ tipo, etiqueta: tipo, alcance: "AREA" });

const direccion = u("COMPLETA", TODOS, [centro("NOVEDAD"), centro("CAMBIO_HORARIO"), centro("URGENTE")]);
const referente = u("COMPLETA", ["PUBLICAR_SECTOR", "GESTIONAR_TAREAS_SECTOR", "VER_LECTURAS"], [area("NOVEDAD"), area("URGENTE")]);
const profesional = u("COMPLETA", []);
const maestranza = u("SIMPLE", []);
/** Administrativo con la facultad de cambios de horario: publica por la facultad, no por el rol. */
const administracion = u("COMPLETA", [], [centro("CAMBIO_HORARIO")]);
/** Calidad sin facultades: no publica, pero modera (renueva y quita lo de otros). */
const calidadSinFacultades = u("COMPLETA", TODOS.filter((p) => !p.startsWith("PUBLICAR_")));

describe("permisos", () => {
  it("tiene() con usuario nulo o sin permisos", () => {
    expect(tiene(null, "PUBLICAR_GENERAL")).toBe(false);
    expect(tiene(profesional, "PUBLICAR_GENERAL")).toBe(false);
    expect(tiene(direccion, "GESTIONAR_USUARIOS")).toBe(true);
  });

  it("maestranza ve 4 botones: Inicio, Mi puesto, Pedidos, Buzón", () => {
    expect(menuPara(maestranza)).toEqual(["inicio", "miPuesto", "pedidos", "buzon"]);
  });

  it("el resto ve Inicio, Agenda, Pedidos, Buzón y Más", () => {
    for (const x of [direccion, referente, profesional]) {
      expect(menuPara(x)).toEqual(["inicio", "agenda", "pedidos", "buzon", "mas"]);
    }
    expect(menuPara(null)).toEqual([]);
  });

  it("Más según permisos", () => {
    expect(menuMas(profesional)).toEqual(["miPuesto", "quien", "biblioteca"]);
    expect(menuMas(referente)).toEqual(["gestion", "publicar", "miPuesto", "quien", "biblioteca"]);
    expect(menuMas(direccion)).toEqual(["gestion", "publicar", "miPuesto", "quien", "biblioteca"]);
  });

  it("publicar y gestionar", () => {
    expect(puedePublicar(referente)).toBe(true);
    expect(puedePublicar(maestranza)).toBe(false);
    expect(puedeGestionar(profesional)).toBe(false);
  });

  it("Publicar sale de lo que puede publicar (rol + facultades), no del rol", () => {
    expect(puedePublicar(administracion)).toBe(true);
    expect(menuMas(administracion)).toEqual(["publicar", "miPuesto", "quien", "biblioteca"]);
    expect(puedePublicar(profesional)).toBe(false);
    expect(accedeAPublicar(profesional)).toBe(false);
  });

  it("quien modera sin publicar entra a Publicar (solo para lo publicado)", () => {
    expect(puedePublicar(calidadSinFacultades)).toBe(false);
    expect(puedeModerar(calidadSinFacultades)).toBe(true);
    expect(accedeAPublicar(calidadSinFacultades)).toBe(true);
    expect(puedeModerar(referente)).toBe(false);
  });

  it("pestañas de Gestión por permiso", () => {
    expect(seccionesGestion(direccion)).toEqual(["buzon", "tareas", "pedidos", "usuarios"]);
    expect(seccionesGestion(referente)).toEqual(["tareas"]);
    expect(seccionesGestion(maestranza)).toEqual([]);
  });

  it("pestaña activa de la barra", () => {
    expect(pestanaActiva("/inicio", direccion)).toBe("inicio");
    expect(pestanaActiva("/pedidos/12", direccion)).toBe("pedidos");
    expect(pestanaActiva("/biblioteca", direccion)).toBe("mas");
    expect(pestanaActiva("/mi-puesto", direccion)).toBe("mas");
    expect(pestanaActiva("/mi-puesto", maestranza)).toBe("miPuesto");
    expect(pestanaActiva("/notificaciones", direccion)).toBeNull();
    expect(pestanaActiva("/quien-es-quien", maestranza)).toBeNull();
  });

  it("destino al entrar", () => {
    expect(destinoInicial({ debeCambiarPassword: false })).toBe("/inicio");
    expect(destinoInicial({ debeCambiarPassword: true })).toBe("/login?cambiar=1");
    expect(destinoInicial({ debeCambiarPassword: false, areaConfirmada: false })).toBe("/elegir-area");
    expect(destinoInicial({ debeCambiarPassword: true, areaConfirmada: false })).toBe("/login?cambiar=1");
    expect(destinoInicial({ debeCambiarPassword: false, areaConfirmada: true })).toBe("/inicio");
  });
});
