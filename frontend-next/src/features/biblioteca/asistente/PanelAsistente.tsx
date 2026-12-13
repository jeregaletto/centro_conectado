"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";

import { Boton } from "@/components/ui/Boton";
import { Campo, claseTextarea } from "@/components/ui/Campo";
import { Icono } from "@/components/ui/Icono";
import { Cargando, Mensaje } from "@/components/ui/Mensaje";
import { Seccion } from "@/components/ui/Varios";
import { api } from "@/lib/api";
import type { FuenteAsistente, RespuestaAsistente } from "@/lib/tipos";
import { rutaPdf } from "../enlaces";
import { MAXIMO_PREGUNTA, TEXTOS, errorDePregunta, preguntaSchema } from "./asistente";

type Estado = "consultando" | "habilitado" | "deshabilitado" | "sin-estado";

/**
 * Preguntas al asistente de la biblioteca. Todo lo que viene del servidor se muestra como texto: la respuesta,
 * las fuentes y sus extractos. Las fuentes son las que devuelve el backend (validadas contra la base); acá no se
 * arma ninguna cita.
 */
export function PanelAsistente() {
  const [estado, setEstado] = useState<Estado>("consultando");
  const [pregunta, setPregunta] = useState("");
  const [errorCampo, setErrorCampo] = useState<string | null>(null);
  const [errorGeneral, setErrorGeneral] = useState<string | null>(null);
  const [esperando, setEsperando] = useState(false);
  const [respuesta, setRespuesta] = useState<RespuestaAsistente | null>(null);
  const enCurso = useRef(false);

  useEffect(() => {
    let vigente = true;
    api.biblioteca
      .estadoAsistente()
      .then((e) => {
        if (vigente) setEstado(e.habilitado ? "habilitado" : "deshabilitado");
      })
      .catch(() => {
        if (vigente) setEstado("sin-estado");
      });
    return () => {
      vigente = false;
    };
  }, []);

  async function enviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (enCurso.current) return; // nunca doble envío
    const validado = preguntaSchema.safeParse({ pregunta });
    if (!validado.success) {
      setErrorCampo(validado.error.issues[0]?.message ?? "Revisá la pregunta");
      setErrorGeneral(null);
      return;
    }
    setErrorCampo(null);
    setErrorGeneral(null);
    setRespuesta(null);
    enCurso.current = true;
    setEsperando(true);
    try {
      setRespuesta(await api.biblioteca.preguntar(validado.data.pregunta));
    } catch (err) {
      const { campo, general } = errorDePregunta(err);
      setErrorCampo(campo);
      setErrorGeneral(general);
    } finally {
      enCurso.current = false;
      setEsperando(false);
    }
  }

  return (
    <Seccion titulo="Preguntale al asistente" id="titulo-asistente">
      {estado === "consultando" && <Cargando texto="Consultando el asistente…" />}
      {estado === "deshabilitado" && <Mensaje tipo="info">{TEXTOS.deshabilitado}</Mensaje>}
      {estado === "sin-estado" && <Mensaje tipo="info">{TEXTOS.sinEstado}</Mensaje>}
      {estado === "habilitado" && (
        <form noValidate aria-label="Pregunta al asistente" onSubmit={enviar} className="mb-4 rounded-cc bg-papel p-4">
          <Campo
            nombre="pregunta"
            etiqueta="¿Qué querés saber de los protocolos y manuales?"
            error={errorCampo ?? undefined}
            ayuda={
              <>
                Responde solo con los documentos que podés ver. No escribas nombres, DNI ni datos de pacientes.{" "}
                <span data-testid="contador-pregunta" className="mt-0.5 block text-right tabular-nums">
                  {pregunta.length} / {MAXIMO_PREGUNTA} caracteres
                </span>
              </>
            }
          >
            {(p) => (
              <textarea
                {...p}
                value={pregunta}
                onChange={(e) => setPregunta(e.target.value)}
                maxLength={MAXIMO_PREGUNTA}
                rows={3}
                placeholder="Ej: ¿a qué hora es el pase de guardia?"
                className={claseTextarea}
              />
            )}
          </Campo>
          <Boton type="submit" ocupado={esperando}>
            Preguntar
          </Boton>
          {esperando && <Cargando texto="Buscando en los documentos…" />}
          <Mensaje>{errorGeneral}</Mensaje>
          {respuesta && <Respuesta respuesta={respuesta} />}
        </form>
      )}
    </Seccion>
  );
}

function Respuesta({ respuesta }: { respuesta: RespuestaAsistente }) {
  if (!respuesta.encontrado) {
    return (
      <div data-testid="respuesta-asistente">
        <Mensaje tipo="info">{respuesta.respuesta}</Mensaje>
        <p className="text-tinta-suave">{TEXTOS.sinRespuesta}</p>
      </div>
    );
  }
  return (
    <div data-testid="respuesta-asistente" role="status" aria-live="polite" className="mt-4">
      <p className="whitespace-pre-line">{respuesta.respuesta}</p>
      <h3 className="mt-4 mb-2 font-bold">Fuentes</h3>
      <ol className="space-y-3">
        {respuesta.fuentes.map((f) => (
          <Fuente key={`${f.documentoId}-${f.fragmento}`} fuente={f} />
        ))}
      </ol>
      <p className="mt-3 text-[15px] text-tinta-suave">{TEXTOS.aviso}</p>
    </div>
  );
}

function Fuente({ fuente }: { fuente: FuenteAsistente }) {
  return (
    <li className="rounded-[10px] border-2 border-borde p-3">
      <p className="font-bold">{fuente.titulo}</p>
      <p className="text-[15px] text-tinta-suave">
        {fuente.version ? `Versión ${fuente.version} · ` : ""}Fragmento {fuente.fragmento}
      </p>
      <details className="mt-2">
        <summary className="cursor-pointer font-bold">Ver el texto citado</summary>
        <p className="mt-2 whitespace-pre-line">{fuente.extracto}</p>
      </details>
      {fuente.tienePdf && (
        <a
          href={rutaPdf(fuente.documentoId)}
          target="_blank"
          rel="noopener noreferrer"
          aria-label={`Abrir PDF: ${fuente.titulo}`}
          className="mt-2 inline-flex items-center gap-1.5 font-bold text-tinta underline"
        >
          <Icono nombre="documento" className="size-5" /> Abrir PDF
        </a>
      )}
    </li>
  );
}
