"use client";

import { useEffect, useId, useRef, useState, type FormEvent } from "react";

import { Boton } from "@/components/ui/Boton";
import { Campo, claseEntrada } from "@/components/ui/Campo";
import { useAvisos } from "@/components/ui/Toast";
import { despuesDeAnimar } from "@/lib/movimiento";
import type { AreaDesbloqueada } from "@/lib/tipos";
import { desbloquearArea, mensajeCodigo } from "./accesoArea";
import { accesoAreaSchema } from "./schema";

interface PropsComunes {
  area: { id: number; nombre: string };
  /** Cancelar, Esc o el gesto de volver. */
  alCerrar: () => void;
  /** Textos del cuadro. Por defecto, los de "Ver otra área". */
  titulo?: string;
  explicacion?: string;
  textoEnviar?: string;
  /** Solo en modo demo (MODO_DEMO=true): el código, para que quien prueba no quede trabado. */
  pista?: string | null;
}

type Props = PropsComunes &
  (
    | {
        /** "Ver otra área": el cuadro pide el desbloqueo de solo lectura y avisa con el resultado. */
        alDesbloquear: (desbloqueo: AreaDesbloqueada) => void;
        alEnviarCodigo?: never;
      }
    | {
        /**
         * Otro uso del mismo código (por ejemplo, cambiar de área): el cuadro solo lo valida en forma y se lo pasa.
         * Si la promesa falla, muestra el error (403, 429 con la hora de reintento, etc.) y deja reintentar.
         */
        alEnviarCodigo: (codigo: string) => Promise<void>;
        alDesbloquear?: never;
      }
  );

/**
 * Pide el código de acceso de un área. Diálogo nativo (showModal): el navegador se encarga de Esc y de dejar inerte
 * la página; el foco va al campo del código y Enter envía. Los errores se anuncian con una región aria-live. El
 * código lo valida el backend; acá no hay ningún código.
 *
 * Movimiento (app/globals.css): entra con fade + scale y el fondo se difumina; al cerrarse (Cancelar o Esc) espera a
 * que termine la salida antes de avisar con alCerrar, para que la pantalla no lo desmonte a mitad de camino.
 */
export function ModalCodigoArea(props: Props) {
  const { area, alCerrar, pista } = props;
  const titulo = props.titulo ?? `Ver ${area.nombre}`;
  const explicacion =
    props.explicacion ??
    "Esa área no es la tuya. Para ver sus tareas y su avance, en solo lectura, ingresá el código de acceso.";
  const textoEnviar = props.textoEnviar ?? "Ver el área";
  const dialogo = useRef<HTMLDialogElement>(null);
  const idTitulo = useId();
  const entrada = useRef<HTMLInputElement>(null);
  const [error, setError] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);
  const avisar = useAvisos();

  useEffect(() => {
    const d = dialogo.current;
    if (d && !d.open) d.showModal();
    // autoFocus alcanza en los navegadores; esto lo asegura si el diálogo se abrió después de montar el input.
    entrada.current?.focus();
  }, []);

  async function enviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (ocupado) return;
    const datos = accesoAreaSchema.safeParse({
      sectorId: area.id,
      codigo: String(new FormData(e.currentTarget).get("codigo") ?? ""),
    });
    if (!datos.success) {
      setError(datos.error.issues[0]?.message ?? "Ingresá el código de acceso");
      return;
    }
    setError(null);
    setOcupado(true);
    try {
      if (props.alEnviarCodigo) await props.alEnviarCodigo(datos.data.codigo);
      else {
        const desbloqueo = await desbloquearArea(datos.data.sectorId, datos.data.codigo);
        avisar(`Área desbloqueada: ${area.nombre}, en solo lectura`);
        props.alDesbloquear(desbloqueo);
      }
    } catch (err) {
      setError(mensajeCodigo(err));
    } finally {
      setOcupado(false);
    }
  }

  return (
    <dialog
      ref={dialogo}
      aria-labelledby={idTitulo}
      onClose={() => despuesDeAnimar(dialogo.current, alCerrar)}
      className="m-auto w-[calc(100%-2rem)] max-w-[420px] rounded-[16px] border-2 border-pared-2 bg-papel p-5 text-tinta"
    >
      <h1 id={idTitulo} className="mb-1.5 text-[22px] leading-tight font-bold">
        {titulo}
      </h1>
      <p className="mb-4 text-tinta-suave">{explicacion}</p>
      {pista && (
        <p className="mb-4 rounded-[10px] bg-alerta-fondo px-3 py-2 text-alerta">
          <strong>Es una demo:</strong> el código es <strong>{pista}</strong>.
        </p>
      )}
      <form noValidate onSubmit={(e) => void enviar(e)}>
        <Campo nombre="codigo" etiqueta="Código de acceso" error={error ?? undefined}>
          {(p) => (
            <input
              {...p}
              ref={entrada}
              autoFocus
              enterKeyHint="go"
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              maxLength={64}
              className={claseEntrada}
            />
          )}
        </Campo>
        {/* Lectores de pantalla: el error (código incorrecto, demasiados intentos) se anuncia apenas aparece. */}
        <p role="alert" aria-live="assertive" className="sr-only">
          {error ?? ""}
        </p>
        <p role="status" aria-live="polite" className="sr-only">
          {ocupado ? "Comprobando el código" : ""}
        </p>
        <div className="mt-2 flex flex-wrap justify-end gap-2.5">
          <Boton type="button" variante="secundario" onClick={() => dialogo.current?.close()}>
            Cancelar
          </Boton>
          <Boton type="submit" ocupado={ocupado}>
            {ocupado ? "Comprobando" : textoEnviar}
          </Boton>
        </div>
      </form>
    </dialog>
  );
}
