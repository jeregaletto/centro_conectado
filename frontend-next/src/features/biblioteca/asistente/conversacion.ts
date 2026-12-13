import type { RespuestaAsistente } from "@/lib/tipos";

/**
 * Historial del chat del asistente: estado puro, sin DOM ni red, para probarlo solo.
 *
 * Vive en la memoria del componente y nada más (ni localStorage, ni sessionStorage, ni un store persistido):
 * la app se usa en puestos compartidos y las preguntas no tienen que quedar guardadas en el navegador.
 * El backend no recibe este historial: cada pregunta se responde por separado.
 */

/** Más mensajes que esto y se descartan los más viejos. */
export const TOPE_MENSAJES = 30;

export type MensajeConversacion =
  | { id: string; tipo: "usuario"; texto: string; noEnviada: boolean }
  | { id: string; tipo: "pensando" }
  /** Respuesta validada por el servidor; las fuentes vienen tal cual las devolvió (acá no se arma ninguna). */
  | { id: string; tipo: "respuesta"; datos: RespuestaAsistente }
  | {
      id: string;
      tipo: "error";
      texto: string;
      /** La pregunta que falló, para reintentarla, y el id de su burbuja. */
      preguntaOriginal: string;
      idPregunta: string;
      reintentable: boolean;
    };

export type AccionConversacion =
  /** Burbuja de la pregunta y del asistente "pensando". Con `reemplaza`, antes quita ese error y su pregunta. */
  | { tipo: "preguntar"; idPregunta: string; idPensando: string; texto: string; reemplaza?: string }
  | { tipo: "responder"; idPensando: string; id: string; datos: RespuestaAsistente }
  | {
      tipo: "fallar";
      idPensando: string;
      idPregunta: string;
      id: string;
      texto: string;
      preguntaOriginal: string;
      reintentable: boolean;
      noEnviada: boolean;
    }
  /** La pregunta no se registra (por ejemplo, traía datos de un paciente): se borra junto con el "pensando". */
  | { tipo: "descartar"; idPregunta: string; idPensando: string }
  | { tipo: "nueva" };

export function conTope(mensajes: MensajeConversacion[]): MensajeConversacion[] {
  return mensajes.length > TOPE_MENSAJES ? mensajes.slice(mensajes.length - TOPE_MENSAJES) : mensajes;
}

function quitarIntento(mensajes: MensajeConversacion[], idError: string): MensajeConversacion[] {
  const error = mensajes.find((m) => m.id === idError);
  if (!error || error.tipo !== "error") return mensajes;
  return mensajes.filter((m) => m.id !== idError && m.id !== error.idPregunta);
}

export function conversacion(mensajes: MensajeConversacion[], accion: AccionConversacion): MensajeConversacion[] {
  switch (accion.tipo) {
    case "preguntar": {
      const base = accion.reemplaza ? quitarIntento(mensajes, accion.reemplaza) : mensajes;
      return conTope([
        ...base,
        { id: accion.idPregunta, tipo: "usuario", texto: accion.texto, noEnviada: false },
        { id: accion.idPensando, tipo: "pensando" },
      ]);
    }
    case "responder": {
      // Si el "pensando" ya no está (Nueva conversación o tope), la respuesta llega tarde y se ignora.
      if (!mensajes.some((m) => m.id === accion.idPensando)) return mensajes;
      return mensajes.map((m) =>
        m.id === accion.idPensando ? { id: accion.id, tipo: "respuesta", datos: accion.datos } : m,
      );
    }
    case "fallar": {
      if (!mensajes.some((m) => m.id === accion.idPensando)) return mensajes;
      return mensajes.map((m): MensajeConversacion => {
        if (m.id === accion.idPensando) {
          return {
            id: accion.id,
            tipo: "error",
            texto: accion.texto,
            preguntaOriginal: accion.preguntaOriginal,
            idPregunta: accion.idPregunta,
            reintentable: accion.reintentable,
          };
        }
        if (accion.noEnviada && m.id === accion.idPregunta && m.tipo === "usuario") return { ...m, noEnviada: true };
        return m;
      });
    }
    case "descartar":
      return mensajes.filter((m) => m.id !== accion.idPregunta && m.id !== accion.idPensando);
    case "nueva":
      return [];
  }
}

let contador = 0;

/**
 * Id estable para la key de cada mensaje. crypto.randomUUID() solo existe en contextos seguros (https o
 * localhost): desde un celular por http://<IP-de-la-PC>:3000 no está, y ahí alcanza con un contador local.
 */
export function nuevoId(): string {
  const c = globalThis.crypto;
  if (c && typeof c.randomUUID === "function") return c.randomUUID();
  contador += 1;
  return `m-${Date.now().toString(36)}-${contador}`;
}
