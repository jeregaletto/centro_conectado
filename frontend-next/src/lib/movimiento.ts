/**
 * Llama a `listo` cuando terminan las animaciones y transiciones CSS que el elemento tiene en curso (por ejemplo, la
 * salida de un <dialog>). Si no hay ninguna (reduced-motion, navegador sin Web Animations, tests en jsdom), llama
 * enseguida y sin esperar: nunca bloquea la interacción.
 */
export function despuesDeAnimar(elemento: Element | null, listo: () => void): void {
  const animaciones = elemento && typeof elemento.getAnimations === "function" ? elemento.getAnimations() : [];
  if (animaciones.length === 0) {
    listo();
    return;
  }
  void Promise.allSettled(animaciones.map((a) => a.finished)).then(() => listo());
}
