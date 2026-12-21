import { z } from "zod";

/**
 * ElegirAreaRequest. Mismos mensajes que el backend (@NotNull y @Size). El código de acceso del área nueva es
 * opcional acá: el backend decide cuándo hace falta (todo cambio, salvo la primera elección y confirmar la misma).
 */
export const elegirAreaSchema = z.object({
  sectorId: z.coerce.number({ error: "Elegí tu área" }).int("Elegí tu área").positive("Elegí tu área"),
  codigo: z.string().trim().max(64, "El código es demasiado largo").optional(),
});

export type ElegirAreaForm = z.infer<typeof elegirAreaSchema>;
