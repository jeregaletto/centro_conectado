"use client";

import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

import { Boton, EnlaceBoton } from "@/components/ui/Boton";
import { Opcion } from "@/components/ui/Campo";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Mensaje } from "@/components/ui/Mensaje";
import { esApiError, mensajeAmigable } from "@/lib/api/errores";
import type { Sector, UsuarioActual } from "@/lib/tipos";
import { agruparAreas } from "./agrupar";
import { elegirAreaSchema } from "./schema";
import { elegirArea } from "./sesion";

interface Props {
  usuario: UsuarioActual;
  sectores: Sector[];
}

/**
 * «Elegí tu área»: en el primer ingreso la persona confirma el área que le cargaron o elige otra; después la
 * puede cambiar desde Mi puesto. De su área dependen sus tareas, la agenda de su sector y los pedidos que
 * recibe. Las reglas (qué áreas se eligen, un cambio cada 24 h) las controla el backend: acá solo se muestran.
 */
export function PantallaElegirArea({ usuario, sectores }: Props) {
  const router = useRouter();
  const primeraVez = !usuario.areaConfirmada;
  const [elegida, setElegida] = useState<number>(usuario.sector.id);
  const [error, setError] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);
  const bloques = agruparAreas(sectores, usuario.sector.id);
  const asignadaPorGestion = usuario.rol === "DIRECCION" || usuario.rol === "COMUNICACION";
  const sinCambios = !primeraVez && elegida === usuario.sector.id;

  async function enviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (ocupado) return;
    setError(null);
    const datos = elegirAreaSchema.safeParse({ sectorId: elegida });
    if (!datos.success) {
      setError(datos.error.issues[0]?.message ?? "Elegí tu área");
      return;
    }
    setOcupado(true);
    try {
      await elegirArea(datos.data.sectorId);
      router.replace(primeraVez ? "/inicio" : "/mi-puesto");
      router.refresh();
    } catch (err) {
      // Los 403 de esta pantalla traen un motivo útil ("… la asigna Gestión"): se muestra tal cual.
      setError(esApiError(err) && err.status === 403 && err.mensaje ? err.mensaje : mensajeAmigable(err));
      setOcupado(false);
    }
  }

  return (
    <>
      <Encabezado
        titulo={primeraVez ? "Elegí tu área" : "Cambiar de área"}
        subtitulo={`Hoy estás en ${usuario.sector.nombre}`}
        volver={primeraVez ? undefined : "/mi-puesto"}
        campana={false}
      />
      <Contenido>
        <p className="mb-4 text-[17px]">
          De tu área dependen tus tareas en Mi puesto, la agenda de tu sector y los pedidos que recibís.
          {primeraVez ? " Confirmá la que te cargaron o elegí otra." : " Podés cambiarla una vez por día."}
        </p>
        {asignadaPorGestion && (
          <Mensaje tipo="info" className="mb-4">
            Tu área la asigna Gestión. Si tiene que cambiar, pedíselo a Dirección o a Calidad.
          </Mensaje>
        )}
        <form onSubmit={enviar} noValidate>
          {bloques.map((b) => (
            <fieldset key={b.titulo} className="mb-4">
              <legend className="mb-1.5 font-bold">{b.titulo}</legend>
              <div className="flex flex-col gap-2">
                {b.areas.map((s) => (
                  <Opcion key={s.id}>
                    <input
                      type="radio"
                      name="sectorId"
                      value={s.id}
                      checked={elegida === s.id}
                      disabled={asignadaPorGestion && s.id !== usuario.sector.id}
                      onChange={() => setElegida(s.id)}
                    />
                    <span>
                      {s.nombre}
                      {s.descripcion && <span className="block text-[15px] font-normal text-tinta-suave">{s.descripcion}</span>}
                    </span>
                  </Opcion>
                ))}
              </div>
            </fieldset>
          ))}
          <p className="mb-4 text-[15px] text-tinta-suave">
            Dirección, Subgerencia, Calidad y DICAD no se eligen: las asigna Gestión. Elegir un área no cambia tu rol
            ni tus permisos, y tu referente recibe un aviso.
          </p>
          <Mensaje tipo="error">{error}</Mensaje>
          <div className="flex flex-wrap gap-3">
            <Boton type="submit" ocupado={ocupado} disabled={sinCambios} ancho>
              {primeraVez && elegida === usuario.sector.id ? "Confirmar mi área" : "Guardar mi área"}
            </Boton>
            {!primeraVez && (
              <EnlaceBoton href="/mi-puesto" variante="secundario" ancho>
                Cancelar
              </EnlaceBoton>
            )}
          </div>
        </form>
      </Contenido>
    </>
  );
}
