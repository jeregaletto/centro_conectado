"use client";

import {
  useCallback,
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useReducer,
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent,
  type ReactNode,
} from "react";

import { Boton } from "@/components/ui/Boton";
import { Campo, claseEntrada } from "@/components/ui/Campo";
import { Icono } from "@/components/ui/Icono";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { Mensaje } from "@/components/ui/Mensaje";
import { api } from "@/lib/api";
import { MENSAJES } from "@/lib/api/errores";
import type { FuenteAsistente, RespuestaAsistente } from "@/lib/tipos";
import { rutaPdf } from "../enlaces";
import {
  MAXIMO_PREGUNTA,
  SUGERENCIAS,
  TEXTOS,
  errorDePregunta,
  esLimite,
  preguntaSchema,
  puedeReintentar,
} from "./asistente";
import { conversacion, nuevoId, type MensajeConversacion } from "./conversacion";

type Estado = "consultando" | "habilitado" | "deshabilitado" | "sin-estado";

/**
 * Asistente de la biblioteca como conversación. Todo lo que viene del servidor se muestra como texto (la
 * respuesta, las fuentes y sus extractos): nada de HTML ni markdown. Las fuentes son las que devuelve el backend,
 * validadas contra la base; acá no se arma ninguna cita.
 */
export function PanelAsistente() {
  const [estado, setEstado] = useState<Estado>("consultando");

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

  if (estado === "habilitado") return <Chat />;
  return (
    <section aria-labelledby="titulo-asistente" className="mb-6">
      <h2 id="titulo-asistente" className="mt-1 mb-2.5 text-[19px] font-bold simple:text-[22px]">
        {TEXTOS.titulo}
      </h2>
      {estado === "consultando" && <Esqueleto texto="Consultando el asistente…" />}
      {estado === "deshabilitado" && <Mensaje tipo="info">{TEXTOS.deshabilitado}</Mensaje>}
      {estado === "sin-estado" && <Mensaje tipo="info">{TEXTOS.sinEstado}</Mensaje>}
    </section>
  );
}

/** A cuántos px del fondo se considera que la persona está "abajo" y el chat puede seguir bajando solo. */
const CERCA_DEL_FONDO_PX = 80;
/** Borde de 2 px arriba y abajo del textarea (box-sizing: border-box). */
const BORDE_CAMPO_PX = 4;

function Chat() {
  const [mensajes, despachar] = useReducer(conversacion, []);
  const [pregunta, setPregunta] = useState("");
  const [errorCampo, setErrorCampo] = useState<string | null>(null);
  const [esperando, setEsperando] = useState(false);
  const enCurso = useRef(false);
  const campoRef = useRef<HTMLTextAreaElement>(null);
  const areaRef = useRef<HTMLDivElement>(null);
  const ventanaRef = useRef<HTMLDivElement>(null);
  const pegadoAlFondo = useRef(true);

  /**
   * Si el final del chat quedó debajo de la barra de navegación (pantallas bajas), baja la página lo justo para
   * verlo entero: así la barra de la pregunta no tapa el final de la respuesta. El scroll-margin de la ventana
   * es el alto de la navegación.
   */
  const mostrarFinalDelChat = useCallback(() => {
    const ventana = ventanaRef.current;
    if (!ventana) return;
    const margen = parseFloat(getComputedStyle(ventana).scrollMarginBottom) || 0;
    if (ventana.getBoundingClientRect().bottom > window.innerHeight - margen) {
      ventana.scrollIntoView({ block: "end", behavior: prefiereMenosMovimiento() ? "auto" : "smooth" });
    }
  }, []);

  const alDesplazar = useCallback(() => {
    const el = areaRef.current;
    if (el) pegadoAlFondo.current = el.scrollHeight - el.scrollTop - el.clientHeight < CERCA_DEL_FONDO_PX;
  }, []);

  /** Baja al último mensaje solo si la persona ya estaba cerca del fondo (no la saca de lo que está leyendo). */
  const bajarSiCorresponde = useCallback(() => {
    const el = areaRef.current;
    if (el && pegadoAlFondo.current) el.scrollTop = el.scrollHeight;
  }, []);

  // Después de pintar: baja el historial y, si se acaba de enviar, muestra el final del chat (con la ventana ya
  // en su tamaño final, sin las sugerencias).
  const mostrarFinalPendiente = useRef(false);
  useLayoutEffect(() => {
    bajarSiCorresponde();
    if (mostrarFinalPendiente.current) {
      mostrarFinalPendiente.current = false;
      mostrarFinalDelChat();
    }
  }, [mensajes, bajarSiCorresponde, mostrarFinalDelChat]);

  // El campo crece con el texto hasta 4 líneas (max-h-32); después scrollea.
  useLayoutEffect(() => {
    const el = campoRef.current;
    if (!el) return;
    el.style.height = "auto";
    if (el.scrollHeight > 0) el.style.height = `${el.scrollHeight + BORDE_CAMPO_PX}px`;
  }, [pregunta]);

  async function enviar(texto: string, reemplaza?: string) {
    if (enCurso.current) return; // nunca doble envío
    enCurso.current = true;
    setEsperando(true);
    setErrorCampo(null);
    const idPregunta = nuevoId();
    const idPensando = nuevoId();
    // Quien pregunta quiere ver su pregunta: al enviar se vuelve al fondo aunque hubiera scrolleado hacia arriba.
    pegadoAlFondo.current = true;
    mostrarFinalPendiente.current = true;
    despachar({ tipo: "preguntar", idPregunta, idPensando, texto, reemplaza });
    try {
      const datos = await api.biblioteca.preguntar(texto);
      despachar({ tipo: "responder", idPensando, id: nuevoId(), datos });
    } catch (e) {
      const { campo, general } = errorDePregunta(e);
      if (campo) {
        // 400 (por ejemplo, un DNI): la pregunta no queda en el historial; vuelve al campo para corregirla.
        despachar({ tipo: "descartar", idPregunta, idPensando });
        setPregunta((actual) => (actual.trim() === "" ? texto : actual));
        setErrorCampo(campo);
      } else {
        despachar({
          tipo: "fallar",
          idPensando,
          idPregunta,
          id: nuevoId(),
          texto: general ?? MENSAJES.generico,
          preguntaOriginal: texto,
          reintentable: puedeReintentar(e),
          noEnviada: esLimite(e),
        });
      }
    } finally {
      enCurso.current = false;
      setEsperando(false);
      campoRef.current?.focus({ preventScroll: true });
    }
  }

  function alEnviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (enCurso.current) return;
    const validado = preguntaSchema.safeParse({ pregunta });
    if (!validado.success) {
      setErrorCampo(validado.error.issues[0]?.message ?? "Revisá la pregunta");
      return;
    }
    setPregunta("");
    void enviar(validado.data.pregunta);
  }

  function alTeclear(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key !== "Enter" || e.shiftKey) return; // Shift+Enter: salto de línea
    // Con un IME (japonés, chino...) Enter confirma la composición: no envía. Safari marca ese Enter con 229.
    if (e.nativeEvent.isComposing || e.keyCode === 229) return;
    e.preventDefault();
    e.currentTarget.form?.requestSubmit();
  }

  function nuevaConversacion() {
    despachar({ tipo: "nueva" });
    setErrorCampo(null);
    campoRef.current?.focus({ preventScroll: true });
  }

  return (
    <section aria-labelledby="titulo-asistente" className="mb-6">
      <div
        ref={ventanaRef}
        className={
          "rounded-cc border-2 border-borde bg-papel scroll-mb-[calc(4rem_+_2px_+_env(safe-area-inset-bottom))] " +
          "simple:scroll-mb-[calc(76px_+_2px_+_env(safe-area-inset-bottom))]"
        }
      >
        <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-borde px-4 py-3">
          <div>
            <h2 id="titulo-asistente" className="text-[19px] font-bold simple:text-[22px]">
              {TEXTOS.titulo}
            </h2>
            <p className="text-[15px] text-tinta-suave">{TEXTOS.porSeparado}</p>
          </div>
          <Boton variante="secundario" disabled={esperando || mensajes.length === 0} onClick={nuevaConversacion}>
            Nueva conversación
          </Boton>
        </div>

        <div
          ref={areaRef}
          role="log"
          aria-live="polite"
          aria-label="Conversación con el asistente"
          // Región con scroll: tiene que poder enfocarse para scrollear con el teclado.
          tabIndex={0}
          onScroll={alDesplazar}
          className={
            "h-[min(28rem,55dvh)] min-h-60 space-y-4 overflow-y-auto px-3 py-4 " +
            "sm:h-[min(40rem,calc(100dvh_-_17rem))] sm:px-4"
          }
        >
          <Fila lado="izquierda" emisor={TEXTOS.titulo}>
            <div className={BURBUJA_ASISTENTE}>{TEXTOS.bienvenida}</div>
          </Fila>
          {mensajes.map((m) => (
            <MensajeChat
              key={m.id}
              mensaje={m}
              ocupado={esperando}
              alCrecer={bajarSiCorresponde}
              alReintentar={(error) => void enviar(error.preguntaOriginal, error.id)}
            />
          ))}
        </div>

        {/* Queda pegada abajo de la pantalla mientras se ve el chat, siempre arriba de la barra de navegación. */}
        <div
          className={
            "sticky bottom-[calc(4rem_+_2px_+_env(safe-area-inset-bottom))] z-10 rounded-b-[10px] border-t-2 border-borde " +
            "bg-papel p-3 sm:p-4 simple:bottom-[calc(76px_+_2px_+_env(safe-area-inset-bottom))]"
          }
        >
          {mensajes.length === 0 && (
            <div
              role="group"
              aria-label="Preguntas sugeridas"
              className="mb-3 flex gap-2 overflow-x-auto pb-1 sm:flex-wrap sm:overflow-visible sm:pb-0"
            >
              {SUGERENCIAS.map((s) => (
                <button
                  key={s}
                  type="button"
                  disabled={esperando}
                  onClick={() => void enviar(s)}
                  className={
                    "min-h-toque shrink-0 cursor-pointer rounded-full border-2 border-borde bg-papel px-3.5 text-[15px] " +
                    "font-bold whitespace-nowrap text-tinta hover:bg-pared disabled:cursor-not-allowed disabled:opacity-60"
                  }
                >
                  {s}
                </button>
              ))}
            </div>
          )}
          <form noValidate aria-label="Pregunta al asistente" onSubmit={alEnviar}>
            <Campo
              nombre="pregunta"
              etiqueta="¿Qué querés saber de los protocolos y manuales?"
              etiquetaOculta
              className="mb-0!"
              error={errorCampo ?? undefined}
              ayuda={
                <span className="flex flex-wrap justify-between gap-x-3">
                  <span>{TEXTOS.datosPacientes}</span>
                  <span data-testid="contador-pregunta" className="tabular-nums">
                    {pregunta.length} / {MAXIMO_PREGUNTA} caracteres
                  </span>
                </span>
              }
            >
              {(p) => (
                <div className="flex items-end gap-2">
                  <textarea
                    {...p}
                    ref={campoRef}
                    rows={1}
                    value={pregunta}
                    onChange={(e) => setPregunta(e.target.value)}
                    onKeyDown={alTeclear}
                    maxLength={MAXIMO_PREGUNTA}
                    enterKeyHint="send"
                    placeholder="Escribí tu pregunta"
                    className={`${claseEntrada} max-h-32 resize-none overflow-y-auto`}
                  />
                  <Boton type="submit" ocupado={esperando}>
                    Enviar
                  </Boton>
                </div>
              )}
            </Campo>
          </form>
        </div>
      </div>
    </section>
  );
}

const BURBUJA_ASISTENTE =
  "rounded-cc rounded-tl-[3px] border-2 border-borde bg-papel px-3.5 py-2.5 break-words whitespace-pre-line";

function MensajeChat({
  mensaje,
  ocupado,
  alCrecer,
  alReintentar,
}: {
  mensaje: MensajeConversacion;
  ocupado: boolean;
  alCrecer: () => void;
  alReintentar: (error: Extract<MensajeConversacion, { tipo: "error" }>) => void;
}) {
  switch (mensaje.tipo) {
    case "usuario":
      return (
        <Fila lado="derecha" emisor="Vos">
          <div className="rounded-cc rounded-tr-[3px] bg-pared-2 px-3.5 py-2.5 break-words whitespace-pre-line">
            {mensaje.texto}
          </div>
          {mensaje.noEnviada && <p className="mt-1 px-1 text-[15px] font-bold text-error">{TEXTOS.noEnviada}</p>}
        </Fila>
      );
    case "pensando":
      return <Pensando />;
    case "respuesta":
      return <Respuesta datos={mensaje.datos} alCrecer={alCrecer} />;
    case "error":
      return (
        <Fila lado="izquierda" emisor={TEXTOS.titulo}>
          <div className="rounded-cc rounded-tl-[3px] border-2 border-l-[6px] border-error bg-error-fondo px-3.5 py-2.5">
            <p className="font-bold">{mensaje.texto}</p>
            {mensaje.reintentable && (
              <Boton variante="secundario" className="mt-2" disabled={ocupado} onClick={() => alReintentar(mensaje)}>
                Reintentar
              </Boton>
            )}
          </div>
        </Fila>
      );
  }
}

/** Nombre de quien habla arriba de la burbuja; la esquina recortada apunta a ese lado. */
function Fila({
  lado,
  emisor,
  oculto,
  children,
}: {
  lado: "izquierda" | "derecha";
  emisor: string;
  oculto?: boolean;
  children: ReactNode;
}) {
  const alineado = lado === "derecha" ? "items-end" : "items-start";
  return (
    <div aria-hidden={oculto || undefined} className={`flex flex-col ${alineado}`}>
      <p className="mb-1 px-1 text-[15px] font-bold text-tinta-suave">{emisor}</p>
      <div className={`flex max-w-[90%] flex-col sm:max-w-[80%] ${alineado}`}>{children}</div>
    </div>
  );
}

const ETAPA_REDACTANDO_MS = 2_000;

/**
 * Mientras espera. Las etapas son una APROXIMACIÓN por tiempo en el cliente: la respuesta llega entera y validada,
 * así que el navegador no sabe en qué etapa está el servidor. Pasados ~2 s suele estar redactando. No se simulan
 * porcentajes. Progreso real implicaría SSE con eventos de etapa (opción B, no implementada).
 */
function Pensando() {
  const [etapa, setEtapa] = useState<string>(TEXTOS.buscando);
  useEffect(() => {
    const t = setTimeout(() => setEtapa(TEXTOS.redactando), ETAPA_REDACTANDO_MS);
    return () => clearTimeout(t);
  }, []);
  return (
    <Fila lado="izquierda" emisor={TEXTOS.titulo}>
      <div className={BURBUJA_ASISTENTE}>
        <span className="flex items-center gap-3">
          <span aria-hidden="true" className="flex gap-1">
            <span className="size-2 animate-pulse rounded-full bg-tinta-suave" />
            <span className="size-2 animate-pulse rounded-full bg-tinta-suave [animation-delay:200ms]" />
            <span className="size-2 animate-pulse rounded-full bg-tinta-suave [animation-delay:400ms]" />
          </span>
          <span>{etapa}</span>
        </span>
      </div>
    </Fila>
  );
}

const MS_POR_PALABRA = 45;
const REVELADO_MINIMO_MS = 300;
const REVELADO_MAXIMO_MS = 1_500;
const PASO_REVELADO_MS = 30;

function prefiereMenosMovimiento(): boolean {
  return (
    typeof window !== "undefined" &&
    typeof window.matchMedia === "function" &&
    window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );
}

/**
 * Muestra un texto ya completo de a palabras, en 1,5 s como máximo. Es solo presentación: la respuesta ya llegó
 * validada por el servidor (no es streaming de tokens). Con prefers-reduced-motion se muestra todo de una.
 */
function useRevelado(texto: string, alCrecer: () => void) {
  const partes = useMemo(() => texto.split(/(\s+)/), [texto]);
  const [inmediato] = useState(prefiereMenosMovimiento);
  const [mostradas, setMostradas] = useState(() => (inmediato ? partes.length : 0));

  useEffect(() => {
    if (inmediato) return;
    const total = partes.length;
    const palabras = partes.filter((p) => p.trim() !== "").length;
    const duracion = Math.min(REVELADO_MAXIMO_MS, Math.max(REVELADO_MINIMO_MS, palabras * MS_POR_PALABRA));
    const inicio = Date.now();
    const intervalo = setInterval(() => {
      const n = Math.min(total, Math.ceil((total * (Date.now() - inicio)) / duracion));
      setMostradas(n);
      if (n >= total) clearInterval(intervalo);
    }, PASO_REVELADO_MS);
    return () => clearInterval(intervalo);
  }, [partes, inmediato]);

  useEffect(() => alCrecer(), [mostradas, alCrecer]);

  return { visible: partes.slice(0, mostradas).join(""), terminado: mostradas >= partes.length };
}

function Respuesta({ datos, alCrecer }: { datos: RespuestaAsistente; alCrecer: () => void }) {
  const { visible, terminado } = useRevelado(datos.respuesta, alCrecer);
  const idFuentes = useId();
  // Mientras se revela, la burbuja queda fuera del árbol accesible: el lector de pantalla la anuncia una sola
  // vez, completa, al terminar (y no palabra por palabra).
  return (
    <Fila lado="izquierda" emisor={TEXTOS.titulo} oculto={!terminado}>
      <div className={BURBUJA_ASISTENTE}>
        <p>{visible}</p>
        {terminado && datos.parcial === true && <p className="mt-2 text-[15px] font-bold">{TEXTOS.parcial}</p>}
        {terminado && !datos.encontrado && <p className="mt-2 text-[15px] text-tinta-suave">{TEXTOS.sinRespuesta}</p>}
        {terminado && datos.encontrado && (
          <div className="mt-3 border-t-2 border-borde pt-2 whitespace-normal">
            {datos.fuentes.length > 0 && (
              <>
                <h3 id={idFuentes} className="text-[15px] font-bold">
                  Fuentes
                </h3>
                <ol aria-labelledby={idFuentes} className="mt-1 space-y-2">
                  {datos.fuentes.map((f) => (
                    <Fuente key={`${f.documentoId}-${f.fragmento}`} fuente={f} />
                  ))}
                </ol>
              </>
            )}
            <p className="mt-2 text-[15px] text-tinta-suave">{TEXTOS.aviso}</p>
          </div>
        )}
      </div>
    </Fila>
  );
}

function Fuente({ fuente }: { fuente: FuenteAsistente }) {
  return (
    <li className="rounded-[10px] bg-pared px-3 py-2">
      <p className="leading-snug font-bold">{fuente.titulo}</p>
      <p className="text-[15px] text-tinta-suave">
        {fuente.version ? `Versión ${fuente.version} · ` : ""}Fragmento {fuente.fragmento}
      </p>
      <div className="flex flex-wrap items-start gap-x-4">
        <details className="min-w-0 grow">
          <summary className="cursor-pointer py-3 text-[15px] font-bold">Ver el texto citado</summary>
          <p className="mb-2 text-[15px] whitespace-pre-line">{fuente.extracto}</p>
        </details>
        {fuente.tienePdf && (
          <a
            href={rutaPdf(fuente.documentoId)}
            target="_blank"
            rel="noopener noreferrer"
            aria-label={`Abrir PDF: ${fuente.titulo}`}
            className="inline-flex min-h-toque items-center gap-1.5 text-[15px] font-bold text-tinta underline"
          >
            <Icono nombre="documento" className="size-5" /> Abrir PDF
          </a>
        )}
      </div>
    </li>
  );
}
