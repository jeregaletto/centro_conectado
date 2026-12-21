import { describe, expect, it } from "vitest";

import { documentoSchema } from "@/features/biblioteca/schema";
import { mensajeBuzonSchema } from "@/features/buzon/schema";
import { erroresDeZod, repartirCampos } from "@/features/comun/formularios";
import { crearUsuarioSchema } from "@/features/gestion/schema";
import { cambiarPasswordSchema, loginSchema } from "@/features/login/schema";
import { accionPedidoSchema, crearPedidoSchema } from "@/features/pedidos/schema";
import { avisoSchema, eventoSchema, MENSAJE_RIGE_DESDE, MENSAJE_SOLO_TU_SECTOR } from "@/features/publicar/schema";

const errores = (r: { success: boolean; error?: import("zod").ZodError }) => (r.error ? erroresDeZod(r.error) : {});

describe("mensajes iguales al backend", () => {
  it("login (LoginRequest)", () => {
    expect(errores(loginSchema.safeParse({ usuario: "  ", password: "" }))).toEqual({
      usuario: "Ingresá tu DNI o usuario",
      password: "Ingresá tu contraseña",
    });
  });

  it("cambiar contraseña (CambiarPasswordRequest)", () => {
    expect(errores(cambiarPasswordSchema.safeParse({ actual: "x", nueva: "corta" }))).toEqual({
      nueva: "La nueva contraseña debe tener entre 8 y 100 caracteres",
    });
  });

  it("pedido: vacíos y nulos como Hibernate Validator", () => {
    expect(errores(crearPedidoSchema.safeParse({ tipo: "PEDIDO", asunto: "", detalle: " " }))).toEqual({
      sectorDestinoId: "no debe ser nulo",
      asunto: "no debe estar vacío",
      detalle: "no debe estar vacío",
    });
    expect(errores(crearPedidoSchema.safeParse({ tipo: "PEDIDO", sectorDestinoId: 2, asunto: "x".repeat(151), detalle: "d" }))).toEqual({
      asunto: "el tamaño debe estar entre 0 y 150",
    });
  });

  it("buzón y biblioteca", () => {
    expect(errores(mensajeBuzonSchema.safeParse({ tipo: "RECLAMO", asunto: "", cuerpo: "c", anonimo: true }))).toEqual({
      asunto: "no debe estar vacío",
    });
    const doc = { titulo: "t", descripcion: null, categoria: "PROTOCOLO", sectorId: null, version: null, vigenteHasta: null };
    expect(errores(documentoSchema.safeParse({ ...doc, url: "http://inseguro.com/a.pdf" }))).toEqual({
      url: "La URL tiene que empezar con https:// o /",
    });
    expect(documentoSchema.safeParse({ ...doc, url: "/docs/a.pdf" }).success).toBe(true);
  });

  it("usuario nuevo: contraseña inicial de 8 a 100", () => {
    const r = crearUsuarioSchema.safeParse({
      usuario: "nuevo",
      nombre: "A",
      apellido: "B",
      email: null,
      telefono: null,
      interno: null,
      puesto: "P",
      rol: "PROFESIONAL",
      sectorId: 1,
      passwordInicial: "1234",
    });
    expect(errores(r)).toEqual({ passwordInicial: "el tamaño debe estar entre 8 y 100" });
  });
});

describe("reglas de dominio", () => {
  it("rechazar un pedido exige motivo", () => {
    expect(errores(accionPedidoSchema.safeParse({ accion: "RECHAZADO", comentario: "  " }))).toEqual({
      comentario: "Para rechazar escribí el motivo",
    });
    expect(accionPedidoSchema.safeParse({ accion: "RECHAZADO", comentario: "Sin stock" }).success).toBe(true);
    expect(accionPedidoSchema.safeParse({ accion: "RESUELTO", comentario: "" }).success).toBe(true);
  });

  const aviso = {
    titulo: "t",
    cuerpo: "c",
    tipo: "NOVEDAD",
    fijado: false,
    requiereLectura: true,
    vigenteHasta: null,
    rigeDesde: null,
  };
  const NEURO = 4;
  const KINESIOLOGIA = 5;
  const DEL_REFERENTE = { NOVEDAD: "AREA", URGENTE: "AREA", EVENTO: "AREA", REUNION: "AREA" } as const;
  const TODO = {
    NOVEDAD: "CENTRO",
    CAMBIO_HORARIO: "CENTRO",
    URGENTE: "CENTRO",
    EVENTO: "CENTRO",
    CAPACITACION: "CENTRO",
    REUNION: "CENTRO",
    ATENEO: "CENTRO",
  } as const;

  it("un cambio de horario exige «Rige desde», con el mismo mensaje que el backend; los otros tipos no", () => {
    const admin = avisoSchema({ porTipo: { CAMBIO_HORARIO: "CENTRO" }, sectorPropio: 1 });
    expect(errores(admin.safeParse({ ...aviso, tipo: "CAMBIO_HORARIO", sectorIds: [] }))).toEqual({
      rigeDesde: MENSAJE_RIGE_DESDE,
    });
    expect(MENSAJE_RIGE_DESDE).toBe("Indicá desde qué día rige el cambio de horario");
    expect(admin.safeParse({ ...aviso, tipo: "CAMBIO_HORARIO", rigeDesde: "2026-12-28", sectorIds: [] }).success).toBe(true);
    const direccion = avisoSchema({ porTipo: TODO, sectorPropio: 1 });
    expect(direccion.safeParse({ ...aviso, sectorIds: [] }).success).toBe(true);
  });

  it("el referente solo publica para su sector (campo sectorIds)", () => {
    const referente = avisoSchema({ porTipo: DEL_REFERENTE, sectorPropio: NEURO });
    expect(referente.safeParse({ ...aviso, sectorIds: [NEURO] }).success).toBe(true);
    expect(referente.safeParse({ ...aviso, sectorIds: [] }).success).toBe(true);
    expect(errores(referente.safeParse({ ...aviso, sectorIds: [KINESIOLOGIA] }))).toEqual({ sectorIds: MENSAJE_SOLO_TU_SECTOR });
  });

  it("un tipo sin facultad: el mismo mensaje que PublicacionNoPermitidaException", () => {
    const referente = avisoSchema({ porTipo: DEL_REFERENTE, sectorPropio: NEURO });
    expect(errores(referente.safeParse({ ...aviso, tipo: "CAMBIO_HORARIO", sectorIds: [NEURO] }))).toEqual({
      tipo: "No podés publicar «Cambio de horario». Lo habilita la facultad «Publica cambios de horario», que asigna Gestión.",
    });
  });

  it("con la facultad, ese tipo va a cualquier área aunque sea referente", () => {
    const conUrgentes = avisoSchema({ porTipo: { ...DEL_REFERENTE, URGENTE: "CENTRO" }, sectorPropio: NEURO });
    expect(conUrgentes.safeParse({ ...aviso, tipo: "URGENTE", sectorIds: [KINESIOLOGIA] }).success).toBe(true);
    expect(errores(conUrgentes.safeParse({ ...aviso, sectorIds: [KINESIOLOGIA] }))).toEqual({ sectorIds: MENSAJE_SOLO_TU_SECTOR });
  });

  it("Dirección publica para cualquier sector o todo el Centro", () => {
    const direccion = avisoSchema({ porTipo: TODO, sectorPropio: 1 });
    expect(direccion.safeParse({ ...aviso, sectorIds: [KINESIOLOGIA, NEURO] }).success).toBe(true);
    expect(direccion.safeParse({ ...aviso, sectorIds: [] }).success).toBe(true);
  });

  it("un evento termina después de empezar", () => {
    const base = { titulo: "t", descripcion: null, tipo: "REUNION", lugar: null, recordatorioMinutos: 60, sectorIds: [] };
    const s = eventoSchema({ porTipo: TODO, sectorPropio: 1 });
    expect(errores(s.safeParse({ ...base, inicio: "2026-11-14T10:00", fin: "2026-11-14T09:00" }))).toEqual({
      fin: "El evento tiene que terminar después de empezar",
    });
    expect(s.safeParse({ ...base, inicio: "2026-11-14T10:00", fin: "2026-11-14T11:00" }).success).toBe(true);
  });
});

describe("repartirCampos", () => {
  it("lo que no tiene input va al mensaje general", () => {
    expect(repartirCampos({ asunto: "a", plazo: "p" }, ["asunto"])).toEqual({ porCampo: { asunto: "a" }, sueltos: ["p"] });
  });
});
