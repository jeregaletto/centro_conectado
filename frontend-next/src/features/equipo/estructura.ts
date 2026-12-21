/**
 * Estructura del organigrama en texto: la alternativa accesible de public/organigrama.svg y la fuente de su alt.
 * Sin nombres de personas ni de organizaciones reales. Las áreas «a confirmar» son las de línea punteada en el
 * organigrama de la socia: se muestran así hasta que el Centro las confirme (ver README).
 */

export type EstadoArea = "CONFIRMADO" | "A_CONFIRMAR" | "EXTERNO";

export interface NodoOrganigrama {
  nombre: string;
  detalle?: string;
  estado: EstadoArea;
  hijos?: NodoOrganigrama[];
}

export const ETIQUETA_ESTADO: Record<EstadoArea, string> = {
  CONFIRMADO: "Confirmado",
  A_CONFIRMAR: "Ubicación a confirmar",
  EXTERNO: "Externo al Centro",
};

export const ORGANIGRAMA: NodoOrganigrama = {
  nombre: "Comisión directiva",
  detalle: "Entidad titular",
  estado: "EXTERNO",
  hijos: [
    {
      nombre: "Dirección General",
      detalle: "Gestión institucional",
      estado: "CONFIRMADO",
      hijos: [
        { nombre: "Equipo de gestión", detalle: "Jefes y calidad", estado: "CONFIRMADO" },
        {
          nombre: "Gestión de calidad",
          detalle: "Incluye comunicación",
          estado: "A_CONFIRMAR",
          hijos: [
            {
              nombre: "Apoyo externo en comunicación",
              estado: "EXTERNO",
              hijos: [
                { nombre: "Community manager", detalle: "Asesor externo, redes", estado: "EXTERNO" },
                { nombre: "Comunicación de la entidad titular", detalle: "Publicidad, marketing, redes", estado: "EXTERNO" },
              ],
            },
          ],
        },
        { nombre: "Capacitación y docencia", detalle: "DICAD", estado: "A_CONFIRMAR" },
        { nombre: "Investigación y protocolos", estado: "A_CONFIRMAR" },
        {
          nombre: "Subgerencia",
          detalle: "Supervisión diaria",
          estado: "CONFIRMADO",
          hijos: [
            {
              nombre: "Jefaturas de sección",
              detalle: "Referentes como enlace",
              estado: "CONFIRMADO",
              hijos: [
                { nombre: "Profesionales de la salud", estado: "CONFIRMADO" },
                { nombre: "Administración", detalle: "Recepción, turnos", estado: "CONFIRMADO" },
                { nombre: "Técnico", detalle: "Apoyo", estado: "A_CONFIRMAR" },
                { nombre: "Mantenimiento", detalle: "Apoyo", estado: "A_CONFIRMAR" },
              ],
            },
          ],
        },
      ],
    },
  ],
};

/** Las áreas de un estado, recorriendo el árbol (para el alt y los tests). */
export function areasCon(estado: EstadoArea, nodo: NodoOrganigrama = ORGANIGRAMA): string[] {
  const propias = nodo.estado === estado ? [nodo.nombre] : [];
  return [...propias, ...(nodo.hijos ?? []).flatMap((h) => areasCon(estado, h))];
}

export const ALT_ORGANIGRAMA =
  "Organigrama del Centro. Arriba, la Comisión directiva de la entidad titular (externa). Debajo, la Dirección " +
  "General, con el Equipo de gestión a un lado. De la Dirección dependen la Subgerencia, que supervisa las " +
  "Jefaturas de sección, y de ellas Profesionales de la salud, Administración, Técnico y Mantenimiento. " +
  `Con ubicación a confirmar (línea punteada): ${areasCon("A_CONFIRMAR").join(", ")}. ` +
  "Externo: el apoyo en comunicación (Community manager y Comunicación de la entidad titular). " +
  "La estructura completa está en texto debajo de la imagen.";
