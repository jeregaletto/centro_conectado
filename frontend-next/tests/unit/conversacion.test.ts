import { describe, expect, it } from "vitest";

import {
  TOPE_MENSAJES,
  conversacion,
  nuevoId,
  type MensajeConversacion,
} from "@/features/biblioteca/asistente/conversacion";
import type { RespuestaAsistente } from "@/lib/tipos";

const RESPUESTA: RespuestaAsistente = {
  encontrado: true,
  respuesta: "A las 6, a las 14 y a las 22 horas.",
  fuentes: [
    {
      documentoId: 8,
      titulo: "Protocolo de pase de guardia",
      version: "2.0",
      fragmento: 1,
      extracto: "...",
      tienePdf: true,
    },
  ],
};

function preguntar(mensajes: MensajeConversacion[], n: number, texto = `Pregunta ${n}`) {
  return conversacion(mensajes, { tipo: "preguntar", idPregunta: `p${n}`, idPensando: `w${n}`, texto });
}

function fallar(mensajes: MensajeConversacion[], n: number, opciones: { noEnviada: boolean; reintentable: boolean }) {
  return conversacion(mensajes, {
    tipo: "fallar",
    idPensando: `w${n}`,
    idPregunta: `p${n}`,
    id: `e${n}`,
    texto: "Hiciste muchas preguntas seguidas.",
    preguntaOriginal: `Pregunta ${n}`,
    ...opciones,
  });
}

describe("conversacion (reducer del chat)", () => {
  it("preguntar agrega la burbuja de la pregunta y la del asistente pensando, en ese orden", () => {
    const s = preguntar([], 1);
    expect(s).toEqual([
      { id: "p1", tipo: "usuario", texto: "Pregunta 1", noEnviada: false },
      { id: "w1", tipo: "pensando" },
    ]);
  });

  it("responder reemplaza el 'pensando' por la respuesta en el mismo lugar, sin tocar las fuentes", () => {
    const s = conversacion(preguntar([], 1), { tipo: "responder", idPensando: "w1", id: "r1", datos: RESPUESTA });
    expect(s.map((m) => m.tipo)).toEqual(["usuario", "respuesta"]);
    expect(s[1]).toEqual({ id: "r1", tipo: "respuesta", datos: RESPUESTA });
  });

  it("una respuesta que llega después de 'Nueva conversación' se ignora", () => {
    const vacia = conversacion(preguntar([], 1), { tipo: "nueva" });
    const s = conversacion(vacia, { tipo: "responder", idPensando: "w1", id: "r1", datos: RESPUESTA });
    expect(s).toEqual([]);
    expect(s).toBe(vacia);
  });

  it("fallar por límite (429): burbuja de error reintentable y la pregunta marcada como no enviada", () => {
    const s = fallar(preguntar([], 1), 1, { noEnviada: true, reintentable: true });
    expect(s).toEqual([
      { id: "p1", tipo: "usuario", texto: "Pregunta 1", noEnviada: true },
      {
        id: "e1",
        tipo: "error",
        texto: "Hiciste muchas preguntas seguidas.",
        preguntaOriginal: "Pregunta 1",
        idPregunta: "p1",
        reintentable: true,
      },
    ]);
  });

  it("fallar por otra causa (503, timeout) no marca la pregunta como no enviada", () => {
    const s = fallar(preguntar([], 1), 1, { noEnviada: false, reintentable: true });
    expect(s[0]).toMatchObject({ tipo: "usuario", noEnviada: false });
    expect(s[1]).toMatchObject({ tipo: "error", reintentable: true });
  });

  it("descartar borra la pregunta y el 'pensando': un DNI no queda en el historial", () => {
    const antes = conversacion(preguntar([], 1), { tipo: "responder", idPensando: "w1", id: "r1", datos: RESPUESTA });
    const conDni = preguntar(antes, 2, "El paciente con DNI 30123456");
    const s = conversacion(conDni, { tipo: "descartar", idPregunta: "p2", idPensando: "w2" });
    expect(s).toEqual(antes);
    expect(JSON.stringify(s)).not.toContain("30123456");
  });

  it("reintentar quita el intento fallido (error y su pregunta) y vuelve a preguntar al final", () => {
    const fallida = fallar(preguntar([], 1), 1, { noEnviada: true, reintentable: true });
    const s = conversacion(fallida, {
      tipo: "preguntar",
      idPregunta: "p2",
      idPensando: "w2",
      texto: "Pregunta 1",
      reemplaza: "e1",
    });
    expect(s).toEqual([
      { id: "p2", tipo: "usuario", texto: "Pregunta 1", noEnviada: false },
      { id: "w2", tipo: "pensando" },
    ]);
  });

  it("'Nueva conversación' vacía el historial", () => {
    expect(conversacion(preguntar(preguntar([], 1), 2), { tipo: "nueva" })).toEqual([]);
  });

  it(`guarda como máximo ${TOPE_MENSAJES} mensajes y descarta los más viejos`, () => {
    let s: MensajeConversacion[] = [];
    for (let n = 1; n <= 20; n++) {
      s = preguntar(s, n);
      s = conversacion(s, { tipo: "responder", idPensando: `w${n}`, id: `r${n}`, datos: RESPUESTA });
    }
    expect(s).toHaveLength(TOPE_MENSAJES);
    // 20 preguntas = 40 mensajes: se fueron los 10 primeros (preguntas 1 a 5 con sus respuestas).
    expect(s[0]).toEqual({ id: "p6", tipo: "usuario", texto: "Pregunta 6", noEnviada: false });
    expect(s.at(-1)).toMatchObject({ id: "r20", tipo: "respuesta" });
  });

  it("nuevoId da ids distintos", () => {
    const ids = new Set(Array.from({ length: 50 }, () => nuevoId()));
    expect(ids.size).toBe(50);
  });
});
