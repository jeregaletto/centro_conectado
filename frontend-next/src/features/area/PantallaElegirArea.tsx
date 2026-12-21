"use client";

import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

import { Boton, EnlaceBoton } from "@/components/ui/Boton";
import { Opcion } from "@/components/ui/Campo";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Mensaje } from "@/components/ui/Mensaje";
import { ModalCodigoArea } from "@/features/gestion/ModalCodigoArea";
import { mensajeConMotivo } from "@/lib/api/errores";
import type { Sector, UsuarioActual } from "@/lib/tipos";
import { agruparAreas } from "./agrupar";
import { elegirAreaSchema } from "./schema";
import { elegirArea } from "./sesion";

interface Props {
  usuario: UsuarioActual;
  sectores: Sector[];
  /** Solo en modo demo (MODO_DEMO=true): el código de acceso, como pista. */
  pistaCodigo: string | null;
}

/**
 * «Elegí tu área»: en el primer ingreso la persona confirma el área que le cargaron o elige otra; después la
 * puede cambiar desde Mi puesto. De su área dependen sus tareas, la agenda de su sector y los pedidos que
 * recibe. Las reglas (qué áreas se eligen, un cambio cada 24 h, el código de acceso del área nueva) las controla el
 * backend: acá solo se muestran. Cambiar de área pide el código en el mismo cuadro que "Ver otra área"; no lo piden
 * la primera elección ni confirmar la misma área.
 *
 * La página la monta con key = área actual: después de un cambio, la pantalla arranca de cero (Next conserva el
 * estado de las pantallas visitadas, y sin eso volvía con el botón todavía en "cargando").
 */
export function PantallaElegirArea({ usuario, sectores, pistaCodigo }: Props) {
  const router = useRouter();
  const primeraVez = !usuario.areaConfirmada;
  const [elegida, setElegida] = useState<number>(usuario.sector.id);
  const [error, setError] = useState<string | null>(null);
  const [ocupado, setOcupado] = useState(false);
  const [pidiendoCodigo, setPidiendoCodigo] = useState(false);
  const bloques = agruparAreas(sectores, usuario.sector.id);
  const asignadaPorGestion = usuario.rol === "DIRECCION" || usuario.rol === "COMUNICACION";
  const sinCambios = !primeraVez && elegida === usuario.sector.id;
  // Cambiar de área (no la primera elección, no la misma) pide el código del área nueva. Lo exige el backend.
  const requiereCodigo = !primeraVez && elegida !== usuario.sector.id;
  const areaElegida = sectores.find((s) => s.id === elegida);

  async function guardar(sectorId: number, codigo?: string) {
    await elegirArea(sectorId, codigo);
    setPidiendoCodigo(false);
    router.replace(primeraVez ? "/inicio" : "/mi-puesto");
    router.refresh();
  }

  async function enviar(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (ocupado) return;
    setError(null);
    const datos = elegirAreaSchema.safeParse({ sectorId: elegida });
    if (!datos.success) {
      setError(datos.error.issues[0]?.message ?? "Elegí tu área");
      return;
    }
    if (requiereCodigo) {
      setPidiendoCodigo(true);
      return;
    }
    setOcupado(true);
    try {
      await guardar(datos.data.sectorId);
    } catch (err) {
      // Los 403 de esta pantalla traen un motivo útil ("… la asigna Gestión"): se muestra tal cual. El 422 dice
      // cuándo se puede volver a cambiar.
      setError(mensajeConMotivo(err));
    } finally {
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
          {primeraVez
            ? " Confirmá la que te cargaron o elegí otra."
            : " Podés cambiarla una vez por día, con el código de acceso del área nueva."}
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
        {pidiendoCodigo && areaElegida && (
          <ModalCodigoArea
            area={areaElegida}
            titulo={`Cambiarte a ${areaElegida.nombre}`}
            explicacion="Para cambiar tu área ingresá el código de acceso del área nueva. Pedíselo a tu referente."
            textoEnviar="Cambiar de área"
            pista={pistaCodigo}
            alCerrar={() => setPidiendoCodigo(false)}
            alEnviarCodigo={(codigo) => guardar(areaElegida.id, codigo)}
          />
        )}
      </Contenido>
    </>
  );
}
