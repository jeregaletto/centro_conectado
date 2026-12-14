"""Cliente del backend de Spring para el agente: solo la búsqueda de fragmentos.

- Llama a POST /api/biblioteca/asistente/fragmentos con el JWT de la persona. El alcance (sector, rol, vigencia)
  sale del token y los permisos van dentro del SQL del backend: el agente no filtra nada por su cuenta.
- Cada llamada aceptada gasta un cupo del límite de la persona (el mismo de /preguntar). Un 429 no gasta cupo.
- Nunca reintenta ni espera: un 429 sube con los segundos de Retry-After y decide el agente.
- No sigue redirecciones: el JWT no sale del backend configurado.
- Los errores llevan códigos y los mensajes fijos del backend, nunca el texto de la consulta.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any

import httpx

RUTA_FRAGMENTOS = "/api/biblioteca/asistente/fragmentos"

# Retry-After: si falta o no es un entero, la ventana por minuto del backend. Nunca más de un día.
RETRY_AFTER_POR_DEFECTO = 60
RETRY_AFTER_MAXIMO = 86_400
_SEGUNDOS = re.compile(r"[0-9]{1,10}")

# Los mensajes del backend, para cuando su respuesta no trae un cuerpo legible.
MENSAJE_DATOS = "Revisá los datos ingresados"
MENSAJE_SESION = "Tu sesión no es válida o venció. Volvé a ingresar."
MENSAJE_PERMISO = "Tu rol no tiene permiso para esta acción."
MENSAJE_LIMITE = "Hiciste muchas preguntas seguidas. Esperá un minuto y probá de nuevo."
MENSAJE_NO_DISPONIBLE = "El asistente no está disponible, buscá en la biblioteca"
# El de DetectorDatosPersonales.MENSAJE: llega en campos.pregunta de un 400 cuando la pregunta trae datos de un
# paciente. El servidor MCP lo usa para pedir que no se reformule.
MENSAJE_DETECTOR = (
    "Sacá los datos del paciente de la pregunta (nombre, DNI, CUIL o número de historia clínica): el asistente "
    "responde sobre los documentos del centro y no puede recibir datos de pacientes."
)

# Los errores que el agente devuelve tal cual. El 429 va aparte, con su Retry-After.
_SE_PROPAGAN = {
    400: MENSAJE_DATOS,
    401: MENSAJE_SESION,
    403: MENSAJE_PERMISO,
    503: MENSAJE_NO_DISPONIBLE,
}


@dataclass(frozen=True)
class Fragmento:
    """Un fragmento tal como lo devuelve el backend (FragmentoDto). fragmento: número desde 1."""

    fragmento_id: int
    documento_id: int
    titulo: str
    version: str | None
    fragmento: int
    texto: str
    similitud: float
    tiene_pdf: bool


class ErrorBackend(Exception):
    """Un error del backend que el agente devuelve tal cual: 400, 401, 403, 429 o 503."""

    def __init__(self, status: int, mensaje: str, campos: dict[str, str] | None = None) -> None:
        super().__init__(f"HTTP_{status}")
        self.status = status
        self.mensaje = mensaje
        self.campos = campos
        self.codigo = f"HTTP_{status}"


class LimiteAlcanzado(ErrorBackend):
    """429: la persona llegó a su límite. Lleva los segundos de Retry-After, ya validados."""

    def __init__(self, mensaje: str, segundos: int, encabezado_valido: bool) -> None:
        super().__init__(429, mensaje)
        self.segundos = segundos
        self.encabezado_valido = encabezado_valido
        self.codigo = "LIMITE"


class BackendNoDisponible(Exception):
    """5xx, sin conexión, timeout, redirección o una respuesta que no se entiende: el agente responde 503."""

    def __init__(self, codigo: str) -> None:
        super().__init__(codigo)
        self.codigo = codigo


def segundos_retry_after(valor: str | None) -> tuple[int, bool]:
    """Los segundos de Retry-After, entre 1 y 86 400, y si el encabezado era válido.

    Si falta o no es un entero, 60 (la ventana por minuto del backend) y False, para dejarlo anotado en la traza.
    El backend nunca manda la forma de fecha: si llegara, cuenta como inválida.
    """
    if valor is None or not _SEGUNDOS.fullmatch(valor.strip()):
        return RETRY_AFTER_POR_DEFECTO, False
    return min(max(int(valor.strip()), 1), RETRY_AFTER_MAXIMO), True


class ClienteBackend:
    def __init__(self, url_base: str, cliente: httpx.AsyncClient) -> None:
        self._url = url_base.rstrip("/") + RUTA_FRAGMENTOS
        self._cliente = cliente

    async def buscar(self, jwt: str, consulta: str, timeout: float) -> list[Fragmento]:
        """Los fragmentos que la persona puede ver para esa consulta, ya sobre el umbral (lista vacía si no hay)."""
        try:
            respuesta = await self._cliente.post(
                self._url,
                json={"pregunta": consulta},
                headers={"Authorization": f"Bearer {jwt}", "Accept": "application/json"},
                timeout=timeout,
                follow_redirects=False,
            )
        except httpx.TimeoutException:
            raise BackendNoDisponible("TIMEOUT") from None
        except httpx.HTTPError:
            raise BackendNoDisponible("SIN_CONEXION") from None

        status = respuesta.status_code
        if status == 200:
            return _fragmentos(respuesta)
        mensaje, campos = _error(respuesta)
        if status == 429:
            segundos, valido = segundos_retry_after(respuesta.headers.get("Retry-After"))
            raise LimiteAlcanzado(mensaje or MENSAJE_LIMITE, segundos, valido)
        if status in _SE_PROPAGAN:
            raise ErrorBackend(status, mensaje or _SE_PROPAGAN[status], campos)
        raise BackendNoDisponible(f"HTTP_{status}")


def _fragmentos(respuesta: httpx.Response) -> list[Fragmento]:
    try:
        lista = respuesta.json()["fragmentos"]
        if not isinstance(lista, list):
            raise TypeError
        return [
            Fragmento(
                fragmento_id=_entero(f["fragmentoId"]),
                documento_id=_entero(f["documentoId"]),
                titulo=_cadena(f["titulo"]),
                version=None if f.get("version") is None else _cadena(f["version"]),
                fragmento=_entero(f["fragmento"]),
                texto=_cadena(f["texto"]),
                similitud=_numero(f["similitud"]),
                tiene_pdf=_booleano(f["tienePdf"]),
            )
            for f in lista
        ]
    except (ValueError, KeyError, TypeError):
        raise BackendNoDisponible("RESPUESTA_INVALIDA") from None


def _error(respuesta: httpx.Response) -> tuple[str | None, dict[str, str] | None]:
    """mensaje y campos del ErrorResponse del backend, si el cuerpo se puede leer."""
    try:
        datos = respuesta.json()
    except ValueError:
        return None, None
    if not isinstance(datos, dict):
        return None, None
    mensaje = datos.get("mensaje") if isinstance(datos.get("mensaje"), str) else None
    crudos = datos.get("campos")
    campos = (
        {k: v for k, v in crudos.items() if isinstance(k, str) and isinstance(v, str)}
        if isinstance(crudos, dict)
        else None
    )
    return mensaje, campos or None


def _entero(valor: Any) -> int:
    if isinstance(valor, bool) or not isinstance(valor, int):
        raise TypeError
    return valor


def _numero(valor: Any) -> float:
    if isinstance(valor, bool) or not isinstance(valor, int | float):
        raise TypeError
    return float(valor)


def _cadena(valor: Any) -> str:
    if not isinstance(valor, str):
        raise TypeError
    return valor


def _booleano(valor: Any) -> bool:
    if not isinstance(valor, bool):
        raise TypeError
    return valor
