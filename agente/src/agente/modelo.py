"""Contrato entre el agente y el modelo que redacta.

En cada llamada el modelo recibe el estado completo (pregunta, fragmentos juntados, consultas hechas y búsquedas
que quedan) y devuelve un solo paso: pedir una búsqueda o responder. El agente es el que busca, cuenta y valida;
el modelo solo propone.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Protocol

from agente.backend import Fragmento
from agente.plazo import Plazo


@dataclass(frozen=True)
class Buscar:
    consulta: str


@dataclass(frozen=True)
class Responder:
    encontrado: bool
    respuesta: str
    fragmentos_usados: tuple[int, ...]


@dataclass(frozen=True)
class Paso:
    """Lo que propone el modelo, con metadatos para la traza (qué modelo respondió y cuántos tokens usó)."""

    accion: Buscar | Responder
    modelo: str | None = None
    tokens_entrada: int = 0
    tokens_salida: int = 0


@dataclass(frozen=True)
class Estado:
    """Lo que ve el modelo en una llamada. busquedas_restantes en 0: solo puede responder."""

    pregunta: str
    fragmentos: tuple[Fragmento, ...]
    consultas_hechas: tuple[str, ...]
    busquedas_restantes: int


class ModeloNoDisponible(Exception):
    """El modelo falló (cuota, timeout, sin conexión, respuesta inválida...). Solo códigos, nunca texto."""

    def __init__(self, motivo: str, status: int = 0, causa: str | None = None) -> None:
        super().__init__(motivo)
        self.motivo = motivo
        self.status = status
        self.causa = causa


class ProveedorModelo(Protocol):
    @property
    def disponible(self) -> bool:
        """False si falta configuración (por ejemplo, la key): el agente responde 503 sin buscar."""
        ...

    async def siguiente_paso(self, estado: Estado, plazo: Plazo) -> Paso: ...
