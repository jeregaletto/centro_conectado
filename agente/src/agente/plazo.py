"""Plazo total de una pregunta, con un reloj inyectable para los tests."""

from __future__ import annotations

import time
from collections.abc import Callable

Reloj = Callable[[], float]


class Plazo:
    def __init__(self, segundos: float, reloj: Reloj = time.monotonic) -> None:
        self._reloj = reloj
        self._limite = reloj() + segundos

    def restante(self) -> float:
        return self._limite - self._reloj()

    def para_llamada(self, maximo: float) -> float | None:
        """El timeout de una llamada: el máximo, recortado a lo que queda. None si ya no queda tiempo."""
        resta = self.restante()
        if resta <= 0:
            return None
        return min(maximo, resta)
