/** Forma del contenido que todavía no llegó: tarjetas (listas) o renglones (texto). */
export type FormaEsqueleto = "tarjetas" | "renglones";

interface PropsEsqueleto {
  /** Lo que se anuncia a los lectores de pantalla mientras carga. */
  texto?: string;
  forma?: FormaEsqueleto;
  cantidad?: number;
  className?: string;
}

// Anchos fijos (no al azar): el esqueleto se ve igual en el servidor y en el cliente.
const ANCHOS = ["w-11/12", "w-4/5", "w-2/3", "w-3/4"] as const;

/**
 * Esqueleto de carga, en lugar de "Cargando…": bloques con la forma aproximada del contenido y un brillo suave
 * (solo transform, ver .esqueleto en app/globals.css). Para lectores de pantalla es un role="status" con el texto;
 * los bloques son decorativos. Sin brillo en la vista simple y con prefers-reduced-motion.
 */
export function Esqueleto({ texto = "Cargando…", forma = "tarjetas", cantidad = 3, className = "" }: PropsEsqueleto) {
  const bloques = Array.from({ length: Math.max(1, cantidad) }, (_, i) => i);
  return (
    <div role="status" aria-live="polite" aria-busy="true" data-testid="esqueleto" className={`py-1 ${className}`}>
      <span className="sr-only">{texto}</span>
      <div aria-hidden="true" className={forma === "tarjetas" ? "space-y-2.5" : "space-y-2"}>
        {bloques.map((i) =>
          forma === "tarjetas" ? (
            <div key={i} data-bloque="" className="rounded-cc bg-papel px-4 py-3.5">
              <div className={`esqueleto h-4 rounded-full ${ANCHOS[i % ANCHOS.length]}`} />
              <div className="esqueleto mt-2.5 h-3 w-1/2 rounded-full" />
            </div>
          ) : (
            <div key={i} data-bloque="" className={`esqueleto h-3.5 rounded-full ${ANCHOS[i % ANCHOS.length]}`} />
          ),
        )}
      </div>
    </div>
  );
}
