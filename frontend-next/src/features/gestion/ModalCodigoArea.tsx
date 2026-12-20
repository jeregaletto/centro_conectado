"use client";

import { useEffect, useId, useRef, useState, type FormEvent } from "react";

import { Boton } from "@/components/ui/Boton";
import { Campo, claseEntrada } from "@/components/ui/Campo";
import type { AreaDesbloqueada } from "@/lib/tipos";
import { desbloquearArea, mensajeCodigo } from "./accesoArea";
import { accesoAreaSchema } from "./schema";

interface Props {
  area: { id: number; nombre: string };
  alDesbloquear: (desbloqueo: AreaDesbloqueada) => void;
  /** Cancelar, Esc o el gesto de volver. */
  alCerrar: () => void;
}

/**
 * Pide el código de acceso para ver un área ajena en solo lectura. Diálogo nativo (showModal): el navegador se
 * encarga del foco, de Esc y de dejar inerte la página. El código lo valida el backend; acá no hay ningún código.
 */
export function ModalCodigoArea({ area, alDesbloquear, alCerrar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null);
  const titulo = useId();
  const [error, setError] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);

  useEffect(() => {
    const d = dialogo.current;
    if (d && !d.open) d.showModal();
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
      alDesbloquear(await desbloquearArea(datos.data.sectorId, datos.data.codigo));
    } catch (err) {
      setError(mensajeCodigo(err));
    } finally {
      setOcupado(false);
    }
  }

  return (
    <dialog
      ref={dialogo}
      aria-labelledby={titulo}
      onClose={alCerrar}
      className="m-auto w-[calc(100%-2rem)] max-w-[420px] rounded-[16px] border-2 border-pared-2 bg-papel p-5 text-tinta"
    >
      <h1 id={titulo} className="mb-1.5 text-[22px] leading-tight font-bold">
        Ver {area.nombre}
      </h1>
      <p className="mb-4 text-tinta-suave">
        Esa área no es la tuya. Para ver sus tareas y su avance, en solo lectura, ingresá el código de acceso.
      </p>
      <form noValidate onSubmit={(e) => void enviar(e)}>
        <Campo nombre="codigo" etiqueta="Código de acceso" error={error ?? undefined}>
          {(p) => (
            <input
              {...p}
              autoFocus
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              maxLength={64}
              className={claseEntrada}
            />
          )}
        </Campo>
        <div className="mt-2 flex flex-wrap justify-end gap-2.5">
          <Boton type="button" variante="secundario" onClick={() => dialogo.current?.close()}>
            Cancelar
          </Boton>
          <Boton type="submit" ocupado={ocupado}>
            {ocupado ? "Comprobando" : "Ver el área"}
          </Boton>
        </div>
      </form>
    </dialog>
  );
}
