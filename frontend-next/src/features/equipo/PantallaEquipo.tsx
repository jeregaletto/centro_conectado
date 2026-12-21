"use client";

import Link from "next/link";
import { useState } from "react";

import { DatosContacto, telefonoLimpio } from "@/components/Contacto";
import { EnlaceBoton } from "@/components/ui/Boton";
import { Campo, claseEntrada } from "@/components/ui/Campo";
import { Contenido, Encabezado } from "@/components/ui/Encabezado";
import { Icono } from "@/components/ui/Icono";
import { Esqueleto } from "@/components/ui/Esqueleto";
import { Mensaje, Vacio } from "@/components/ui/Mensaje";
import { Meta, Tarjeta } from "@/components/ui/Tarjeta";
import { PanelAnimado, Pestanas } from "@/components/ui/Varios";
import { useConsulta, useRetardo } from "@/features/comun/hooks";
import { api } from "@/lib/api";
import type { AQuienAcudir, Contacto, Sector } from "@/lib/tipos";

import { EstructuraEnTexto, VisorOrganigrama } from "./Organigrama";
import { PESTANAS_EQUIPO, type PestanaEquipo } from "./pestanas";

interface Props {
  pestanaInicial: PestanaEquipo;
  personasIniciales: Contacto[];
  sectores: Sector[];
  aQuienAcudir: AQuienAcudir[];
  errorPersonas: string | null;
  errorSecundario: string | null;
}

/** Equipo: organigrama (con zoom y en texto), directorio con botón de llamar y la tabla de a quién acudir. */
export function PantallaEquipo({
  pestanaInicial,
  personasIniciales,
  sectores,
  aQuienAcudir,
  errorPersonas,
  errorSecundario,
}: Props) {
  const [pestana, setPestana] = useState<PestanaEquipo>(pestanaInicial);
  return (
    <>
      <Encabezado titulo="Equipo" subtitulo="Organigrama, directorio y a quién acudir" />
      <Contenido>
        <Pestanas etiqueta="Secciones de Equipo" opciones={PESTANAS_EQUIPO} activa={pestana} alCambiar={setPestana} panel="panel-equipo" />
        <PanelAnimado clave={pestana} id="panel-equipo" role="tabpanel" aria-label={PESTANAS_EQUIPO.find((p) => p.valor === pestana)?.texto}>
          {pestana === "organigrama" && (
            <>
              <VisorOrganigrama />
              <EstructuraEnTexto />
            </>
          )}
          {pestana === "directorio" && (
            <Directorio personasIniciales={personasIniciales} sectores={sectores} errorInicial={errorPersonas} />
          )}
          {pestana === "acudir" && (
            <>
              <Mensaje tipo="error">{errorSecundario}</Mensaje>
              <TablaAcudir filas={aQuienAcudir} />
            </>
          )}
        </PanelAnimado>
      </Contenido>
    </>
  );
}

function Directorio({
  personasIniciales,
  sectores,
  errorInicial,
}: {
  personasIniciales: Contacto[];
  sectores: Sector[];
  errorInicial: string | null;
}) {
  const [q, setQ] = useState("");
  const [sectorId, setSectorId] = useState("");
  const qRetardado = useRetardo(q.trim());
  const { datos: personas, error, cargando } = useConsulta(
    `${qRetardado}|${sectorId}`,
    () => api.directorio.buscar(qRetardado || undefined, sectorId ? Number(sectorId) : undefined),
    personasIniciales,
  );
  const area = sectores.find((s) => String(s.id) === sectorId);

  return (
    <>
      <div className="grid gap-x-2 sm:grid-cols-[2fr_1fr]">
        <Campo nombre="q" etiqueta="Buscar por nombre o puesto" etiquetaOculta>
          {(p) => (
            <input
              {...p}
              type="search"
              value={q}
              onChange={(e) => setQ(e.target.value)}
              placeholder="Buscar por nombre o puesto"
              autoComplete="off"
              className={claseEntrada}
            />
          )}
        </Campo>
        <Campo nombre="sector" etiqueta="Área" etiquetaOculta>
          {(p) => (
            <select {...p} value={sectorId} onChange={(e) => setSectorId(e.target.value)} className={claseEntrada}>
              <option value="">Todas las áreas</option>
              {sectores.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.nombre}
                </option>
              ))}
            </select>
          )}
        </Campo>
      </div>
      {area && (
        <Meta className="mb-3">
          {area.referente ? `Referente de ${area.nombre}: ${area.referente.nombre}` : `${area.nombre} no tiene referente asignado`}
        </Meta>
      )}
      <Mensaje tipo="error">{error ?? errorInicial}</Mensaje>
      <div aria-live="polite" aria-busy={cargando}>
        {cargando ? (
          <Esqueleto texto="Buscando…" />
        ) : !personas || personas.length === 0 ? (
          !error && <Vacio>No encontramos a nadie con esa búsqueda. Probá con otro nombre o área.</Vacio>
        ) : (
          <ul>
            {personas.map((c) => (
              <Tarjeta key={c.id} como="li">
                <DatosContacto contacto={c} />
              </Tarjeta>
            ))}
          </ul>
        )}
      </div>
    </>
  );
}

/** El destino de una fila: el Buzón (con enlace), el área propia o el área de la tabla. */
function Destino({ fila }: { fila: AQuienAcudir }) {
  if (fila.enlace) {
    return (
      <Link href={fila.enlace} className="font-bold">
        {fila.destino ?? "Abrir"}
      </Link>
    );
  }
  if (fila.areaPropia) {
    return (
      <>
        <strong>{fila.destino ?? "Tu área"}</strong>
        {fila.sector && <span className="block">{fila.sector.nombre}</span>}
      </>
    );
  }
  return <strong>{fila.destino ?? fila.sector?.nombre ?? "A confirmar"}</strong>;
}

function ContactoBreve({ contacto: c }: { contacto: Contacto | null }) {
  if (!c) return <span className="text-tinta-suave">—</span>;
  const tel = c.telefono ? telefonoLimpio(c.telefono) : null;
  return (
    <>
      <span className="block">{c.nombre}</span>
      {c.interno && <span className="block text-[15px] text-tinta-suave">Interno {c.interno}</span>}
      {tel && (
        <EnlaceBoton href={`tel:${tel}`} tamano="chico" externo={false} className="mt-1 no-underline">
          <Icono nombre="telefono" className="size-5" /> Llamar
        </EnlaceBoton>
      )}
    </>
  );
}

const CELDA = "border-b border-pared-2 px-3 py-2.5 align-top @max-xl:block @max-xl:border-0 @max-xl:px-0 @max-xl:py-1";
const ETIQUETA_APILADA = "@max-xl:before:block @max-xl:before:text-sm @max-xl:before:font-bold @max-xl:before:text-tinta-suave @max-xl:before:content-[attr(data-etiqueta)]";

/**
 * «A quién acudir»: una tabla semántica (encabezados de columna y de fila). Si el espacio es angosto (container
 * query) cada fila se apila como tarjeta y cada dato muestra su rótulo; el encabezado de columnas se oculta.
 */
export function TablaAcudir({ filas }: { filas: AQuienAcudir[] }) {
  if (filas.length === 0) return <Vacio>Todavía no hay temas cargados.</Vacio>;
  return (
    <div role="region" aria-labelledby="t-acudir" tabIndex={0} className="@container overflow-x-auto rounded-cc bg-papel p-2">
      <table className="w-full border-separate border-spacing-0 text-left @max-xl:block">
        <caption id="t-acudir" className="px-3 pt-2 pb-3 text-left text-[19px] font-bold @max-xl:block @max-xl:px-1">
          A quién acudir
        </caption>
        <thead className="@max-xl:hidden">
          <tr>
            <th scope="col" className="border-b-2 border-pared-2 px-3 py-2">
              Si necesitás…
            </th>
            <th scope="col" className="border-b-2 border-pared-2 px-3 py-2">
              Acudí a
            </th>
            <th scope="col" className="border-b-2 border-pared-2 px-3 py-2">
              Contacto
            </th>
          </tr>
        </thead>
        <tbody className="@max-xl:block">
          {filas.map((f) => (
            <tr key={f.id} className="@max-xl:mb-3 @max-xl:block @max-xl:rounded-cc @max-xl:border-2 @max-xl:border-pared-2 @max-xl:p-3">
              <th scope="row" className={`${CELDA} font-bold`}>
                {f.tema}
                {f.descripcion && <span className="block text-[15px] font-normal text-tinta-suave">{f.descripcion}</span>}
              </th>
              <td data-etiqueta="Acudí a" className={`${CELDA} ${ETIQUETA_APILADA}`}>
                <Destino fila={f} />
              </td>
              <td data-etiqueta="Contacto" className={`${CELDA} ${ETIQUETA_APILADA}`}>
                <ContactoBreve contacto={f.contacto} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
