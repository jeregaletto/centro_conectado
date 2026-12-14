"""Configuración del agente.

Solo desde variables de entorno: el agente nunca lee archivos de secretos. La key de Gemini llega como variable de
entorno al arrancar y no aparece en ningún repr ni log.
"""

from __future__ import annotations

import os
import re
from collections.abc import Mapping
from dataclasses import dataclass, field

MODELO_VALIDO = re.compile(r"[A-Za-z0-9._-]+")


class ConfigInvalida(ValueError):
    """Un valor de configuración fuera de rango: el agente no arranca."""


@dataclass(frozen=True)
class Config:
    # Loopback por IP: "localhost" depende de cómo lo resuelva la máquina.
    backend_url: str = "http://127.0.0.1:8080"
    # Búsquedas por pregunta, contando la primera (fija, con la pregunta literal). Cada una gasta un cupo del límite
    # de la persona en el backend (5 por minuto y 50 por día, compartido con el chat): con 2, una pregunta al agente
    # gasta como mucho 2. Más de 3 no se acepta.
    max_busquedas: int = 2
    # Llamadas al modelo por pregunta: acota el ciclo aunque el modelo insista en buscar.
    max_llamadas_modelo: int = 4
    # Plazo total por pregunta, búsquedas y modelo incluidos. Agotado: 503.
    plazo_segundos: float = 30.0
    timeout_backend_segundos: float = 20.0
    timeout_modelo_segundos: float = 15.0
    gemini_api_key: str = field(default="", repr=False)
    gemini_url_base: str = "https://generativelanguage.googleapis.com/v1beta"
    gemini_modelo: str = "gemini-3.5-flash-lite"
    # Vacío o igual al principal: sin respaldo.
    gemini_modelo_respaldo: str = "gemini-3.1-flash-lite"

    def __post_init__(self) -> None:
        if not 1 <= self.max_busquedas <= 3:
            raise ConfigInvalida("AGENTE_MAX_BUSQUEDAS tiene que estar entre 1 y 3")
        if not 1 <= self.max_llamadas_modelo <= 6:
            raise ConfigInvalida("AGENTE_MAX_LLAMADAS_MODELO tiene que estar entre 1 y 6")
        if not 1 <= self.plazo_segundos <= 120:
            raise ConfigInvalida("AGENTE_PLAZO_SEGUNDOS tiene que estar entre 1 y 120")
        if self.timeout_backend_segundos <= 0 or self.timeout_modelo_segundos <= 0:
            raise ConfigInvalida("Los timeouts tienen que ser mayores que cero")
        if not self.backend_url.startswith(("http://", "https://")):
            raise ConfigInvalida("AGENTE_BACKEND_URL tiene que empezar con http:// o https://")
        if not MODELO_VALIDO.fullmatch(self.gemini_modelo):
            raise ConfigInvalida("GEMINI_MODELO no es un nombre de modelo válido")
        if self.gemini_modelo_respaldo and not MODELO_VALIDO.fullmatch(self.gemini_modelo_respaldo):
            raise ConfigInvalida("GEMINI_MODELO_RESPALDO no es un nombre de modelo válido")

    @classmethod
    def desde_entorno(cls, entorno: Mapping[str, str] | None = None) -> Config:
        e = os.environ if entorno is None else entorno
        return cls(
            backend_url=_texto(e, "AGENTE_BACKEND_URL", cls.backend_url),
            max_busquedas=_entero(e, "AGENTE_MAX_BUSQUEDAS", cls.max_busquedas),
            max_llamadas_modelo=_entero(e, "AGENTE_MAX_LLAMADAS_MODELO", cls.max_llamadas_modelo),
            plazo_segundos=_decimal(e, "AGENTE_PLAZO_SEGUNDOS", cls.plazo_segundos),
            timeout_backend_segundos=_decimal(e, "AGENTE_TIMEOUT_BACKEND_SEGUNDOS", cls.timeout_backend_segundos),
            timeout_modelo_segundos=_decimal(e, "AGENTE_TIMEOUT_MODELO_SEGUNDOS", cls.timeout_modelo_segundos),
            gemini_api_key=e.get("GEMINI_API_KEY", "").strip(),
            gemini_url_base=_texto(e, "GEMINI_URL_BASE", cls.gemini_url_base),
            gemini_modelo=_texto(e, "GEMINI_MODELO", cls.gemini_modelo),
            gemini_modelo_respaldo=e.get("GEMINI_MODELO_RESPALDO", cls.gemini_modelo_respaldo).strip(),
        )


def _texto(e: Mapping[str, str], nombre: str, defecto: str) -> str:
    valor = e.get(nombre, "").strip()
    return valor or defecto


def _entero(e: Mapping[str, str], nombre: str, defecto: int) -> int:
    valor = e.get(nombre, "").strip()
    if not valor:
        return defecto
    try:
        return int(valor)
    except ValueError:
        raise ConfigInvalida(f"{nombre} tiene que ser un número entero") from None


def _decimal(e: Mapping[str, str], nombre: str, defecto: float) -> float:
    valor = e.get(nombre, "").strip()
    if not valor:
        return defecto
    try:
        return float(valor)
    except ValueError:
        raise ConfigInvalida(f"{nombre} tiene que ser un número") from None
