import { z } from "zod";

/** ElegirAreaRequest. Mismo mensaje que el @NotNull del backend. */
export const elegirAreaSchema = z.object({
  sectorId: z.coerce.number({ error: "Elegí tu área" }).int("Elegí tu área").positive("Elegí tu área"),
});

export type ElegirAreaForm = z.infer<typeof elegirAreaSchema>;
