"use client";

import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from "react";

type Tono = "ok" | "error";
type Avisar = (texto: string, tono?: Tono) => void;

/** Cuánto queda a la vista un toast, y cuánto dura su salida (var(--dur-corta) en app/globals.css). */
export const DURACION_TOAST_MS = 4000;
export const SALIDA_TOAST_MS = 150;

interface Aviso {
  id: number;
  texto: string;
  tono: Tono;
  saliendo: boolean;
}

const AvisosContext = createContext<Avisar>(() => {});

/**
 * Toasts: mensaje breve flotante para confirmaciones (publicado, pedido enviado, área desbloqueada) y errores, en
 * lugar de alert(). Se anuncia por aria-live (el contenedor role="status" existe siempre). Entra con fade desde
 * abajo, queda 4 s y sale con fade (.toast en app/globals.css); un aviso nuevo reemplaza al anterior.
 */
export function ProveedorAvisos({ children }: { children: ReactNode }) {
  const [aviso, setAviso] = useState<Aviso | null>(null);
  const siguiente = useRef(0);
  const temporizadores = useRef<ReturnType<typeof setTimeout>[]>([]);

  const limpiar = () => {
    temporizadores.current.forEach(clearTimeout);
    temporizadores.current = [];
  };

  const avisar = useCallback<Avisar>((texto, tono = "ok") => {
    limpiar();
    siguiente.current += 1;
    setAviso({ id: siguiente.current, texto, tono, saliendo: false });
    temporizadores.current = [
      setTimeout(() => setAviso((a) => (a ? { ...a, saliendo: true } : a)), DURACION_TOAST_MS),
      setTimeout(() => setAviso(null), DURACION_TOAST_MS + SALIDA_TOAST_MS),
    ];
  }, []);

  useEffect(() => limpiar, []);

  return (
    <AvisosContext value={avisar}>
      {children}
      <div
        role="status"
        aria-live="polite"
        className="pointer-events-none fixed inset-x-0 bottom-24 z-30 flex justify-center px-4 simple:bottom-28 lg:bottom-6 lg:pl-60"
      >
        {aviso && (
          <p
            key={aviso.id}
            data-testid="toast"
            data-tono={aviso.tono}
            data-saliendo={aviso.saliendo ? "" : undefined}
            className={`toast max-w-xl rounded-cc px-4 py-3 font-bold text-papel shadow-lg ${aviso.tono === "error" ? "bg-error" : "bg-tinta"}`}
          >
            {aviso.texto}
          </p>
        )}
      </div>
    </AvisosContext>
  );
}

export function useAvisos(): Avisar {
  return useContext(AvisosContext);
}
