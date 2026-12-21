import type { Metadata } from "next";

import { PantallaMas } from "@/features/mas/PantallaMas";

export const metadata: Metadata = { title: "Mi cuenta" };

export default function PaginaMas() {
  return <PantallaMas />;
}
