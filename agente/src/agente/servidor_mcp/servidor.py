"""Servidor MCP de la Biblioteca: una herramienta, preguntar_biblioteca, que llama al POST /preguntar del agente.

- Transporte stdio: stdout es el protocolo. Los logs van a stderr y llevan solo códigos y números (resultado, status,
  ms, parcial, cantidad de fuentes): nunca el token ni sus datos, la pregunta, la respuesta ni los extractos.
- Configuración solo por variables de entorno, nunca por archivos (ver bloqueo_env):
  CENTRO_CONECTADO_JWT, el token de la persona (POST /api/auth/login), y CENTRO_CONECTADO_AGENTE_URL, el agente
  (http://127.0.0.1:8090 por defecto).
- El token va solo al agente configurado, que lo reenvía solo a su backend. Por eso: sin redirecciones, sin proxies
  del entorno (trust_env=False), http solo para loopback (una IP de loopback, o "localhost" si resuelve solo a
  loopback; el host se compara entero, no por prefijo) y https para cualquier otro host. Con otra URL no arranca.
- Sin token, con uno vencido (o al que le queda menos de un minuto) o mal formado, la herramienta responde un error
  sin llamar a nadie. El vencimiento se lee del token sin verificar la firma: la firma la verifica el backend (401).
- Nunca reintenta ni espera: un 429 vuelve con los segundos de Retry-After.
- El texto de la herramienta es solo lo que devuelve el agente. El título y el extracto de cada fuente pueden traer
  contenido de un documento: van entre comillas y escapados como JSON, para que se lean como cita y nunca como
  instrucción.
"""

from __future__ import annotations

import base64
import ipaddress
import json
import logging
import math
import os
import re
import socket
import sys
import time
from collections.abc import AsyncIterator, Callable, Mapping
from contextlib import asynccontextmanager
from dataclasses import dataclass, field
from datetime import datetime, tzinfo
from importlib.metadata import PackageNotFoundError, version
from typing import Any
from urllib.parse import urlsplit

import anyio
import httpx
import jsonschema
import mcp.types as types
from mcp.server.lowlevel import Server
from mcp.server.stdio import stdio_server

from agente.backend import (
    MENSAJE_DATOS,
    MENSAJE_DETECTOR,
    MENSAJE_LIMITE,
    MENSAJE_NO_DISPONIBLE,
    MENSAJE_PERMISO,
    segundos_retry_after,
)
from agente.config import ConfigInvalida

log = logging.getLogger(__name__)

VARIABLE_JWT = "CENTRO_CONECTADO_JWT"
VARIABLE_URL = "CENTRO_CONECTADO_AGENTE_URL"
URL_POR_DEFECTO = "http://127.0.0.1:8090"
RUTA_PREGUNTAR = "/preguntar"
# Más que el plazo total del agente por pregunta (30 s), para que el agente corte primero.
TIMEOUT_SEGUNDOS = 40.0
# Un token al que le queda menos que esto no se manda: vencería en el camino.
MARGEN_VENCIMIENTO_SEGUNDOS = 60

NOMBRE = "preguntar_biblioteca"
DESCRIPCION = (
    "Responde preguntas sobre los documentos internos del centro (protocolos, procedimientos, normas), con sus "
    "fuentes. Cada llamada es una pregunta completa: el servidor busca, redacta y valida las citas. No incluyas datos "
    "de pacientes. Mostrá la respuesta y las fuentes como vienen, sin agregar información."
)
ESQUEMA_ENTRADA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "pregunta": {
            "type": "string",
            "minLength": 1,
            "maxLength": 500,
            "description": "La pregunta completa, sin datos de pacientes.",
        }
    },
    "required": ["pregunta"],
    "additionalProperties": False,
}
# La respuesta del agente tal cual: RespuestaAsistenteDto del backend más "parcial" (lo controla test_contrato).
ESQUEMA_SALIDA: dict[str, Any] = {
    "type": "object",
    "properties": {
        "encontrado": {"type": "boolean"},
        "respuesta": {"type": "string"},
        "fuentes": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "documentoId": {"type": "integer"},
                    "titulo": {"type": "string"},
                    "version": {"type": ["string", "null"]},
                    "fragmento": {"type": "integer"},
                    "extracto": {"type": "string"},
                    "tienePdf": {"type": "boolean"},
                },
                "required": ["documentoId", "titulo", "version", "fragmento", "extracto", "tienePdf"],
                "additionalProperties": False,
            },
        },
        "parcial": {"type": "boolean"},
    },
    "required": ["encontrado", "respuesta", "fuentes", "parcial"],
    "additionalProperties": False,
}
HERRAMIENTA = types.Tool(
    name=NOMBRE,
    description=DESCRIPCION,
    inputSchema=ESQUEMA_ENTRADA,
    outputSchema=ESQUEMA_SALIDA,
    annotations=types.ToolAnnotations(readOnlyHint=True, openWorldHint=False),
)

AVISO_PARCIAL = "Respuesta parcial: una búsqueda chocó con el límite de consultas y puede faltar información."
_COMO_RENOVAR = f"Generá uno nuevo, actualizá {VARIABLE_JWT} y reiniciá el servidor MCP."
MENSAJE_SIN_TOKEN = (
    f"Falta el token: {VARIABLE_JWT} está vacía. Pedilo con POST /api/auth/login (ver «Servidor MCP» en el README), "
    "guardalo en esa variable y reiniciá el servidor MCP."
)
MENSAJE_TOKEN_INVALIDO = f"El token de {VARIABLE_JWT} no es válido o venció. {_COMO_RENOVAR}"
MENSAJE_FORMATO = 'La herramienta recibe solo {"pregunta": "<texto>"}.'
MENSAJE_HERRAMIENTA_DESCONOCIDA = f"Herramienta desconocida: la única es {NOMBRE}."
MENSAJE_INTERNO = "Error interno del servidor MCP."
NO_REFORMULAR = "No reintentes con otra redacción: pedile a la persona que saque los datos del paciente."

_VALIDADOR_SALIDA = jsonschema.Draft202012Validator(ESQUEMA_SALIDA)
_SEGMENTO_JWT = re.compile(r"[A-Za-z0-9_-]+")
_RUTA_SEGURA = re.compile(r"[A-Za-z0-9._~/-]*")

Resolver = Callable[..., list[tuple[Any, ...]]]


# --- Configuración ---------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class ConfigMcp:
    agente_url: str = URL_POR_DEFECTO
    jwt: str = field(default="", repr=False)

    @classmethod
    def desde_entorno(cls, entorno: Mapping[str, str] | None = None, *, resolver: Resolver = socket.getaddrinfo) -> ConfigMcp:
        e = os.environ if entorno is None else entorno
        url = validar_url_agente(e.get(VARIABLE_URL, "").strip() or URL_POR_DEFECTO, resolver=resolver)
        return cls(agente_url=url, jwt=e.get(VARIABLE_JWT, "").strip())


def validar_url_agente(texto: str, *, resolver: Resolver = socket.getaddrinfo) -> str:
    """La URL del agente, reconstruida a partir de sus partes ya validadas (así httpx recibe exactamente lo que se
    validó). http solo para loopback; cualquier otro host, https."""
    if any(c.isspace() or c in "?#\\@" for c in texto):
        raise ConfigInvalida(f"{VARIABLE_URL} no puede llevar espacios, usuario, parámetros ni fragmento")
    try:
        partes = urlsplit(texto)
        puerto = partes.port
    except ValueError:
        raise ConfigInvalida(f"{VARIABLE_URL} no es una URL válida") from None
    host = partes.hostname
    if partes.scheme not in ("http", "https") or not host:
        raise ConfigInvalida(f"{VARIABLE_URL} tiene que empezar con http:// o https:// y tener un host")
    if not _RUTA_SEGURA.fullmatch(partes.path):
        raise ConfigInvalida(f"{VARIABLE_URL} tiene caracteres no permitidos en la ruta")
    if partes.scheme == "http" and not es_loopback(host, puerto, resolver):
        raise ConfigInvalida(
            f"{VARIABLE_URL}: http solo se acepta para loopback (127.0.0.1, ::1 o localhost si resuelve solo a "
            "loopback). Para otro host usá https."
        )
    nombre = f"[{host}]" if ":" in host else host
    return f"{partes.scheme}://{nombre}{'' if puerto is None else f':{puerto}'}{partes.path.rstrip('/')}"


def es_loopback(host: str, puerto: int | None, resolver: Resolver = socket.getaddrinfo) -> bool:
    """Una IP de loopback, o exactamente "localhost" si todas sus direcciones son de loopback. Nada de prefijos:
    localhost.ejemplo.com o 127.0.0.1.ejemplo.com no lo son."""
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        pass
    if host != "localhost":
        return False
    try:
        direcciones = {info[4][0] for info in resolver(host, puerto or 80, type=socket.SOCK_STREAM)}
    except OSError:
        return False
    return bool(direcciones) and all(_ip_de_loopback(d) for d in direcciones)


def _ip_de_loopback(direccion: object) -> bool:
    try:
        return ipaddress.ip_address(str(direccion)).is_loopback
    except ValueError:
        return False


# --- Token -----------------------------------------------------------------------------------------------------------


class TokenMalFormado(Exception):
    pass


@dataclass(frozen=True)
class Vigencia:
    vence: float
    emitido: float | None


def leer_vigencia(jwt: str) -> Vigencia:
    """exp e iat del token, sin verificar la firma (eso lo hace el backend). Solo para no mandar un token vencido."""
    partes = jwt.split(".")
    if len(partes) != 3 or not all(_SEGMENTO_JWT.fullmatch(p) for p in partes):
        raise TokenMalFormado
    try:
        datos = json.loads(base64.urlsafe_b64decode(partes[1] + "=" * (-len(partes[1]) % 4)))
    except ValueError:
        raise TokenMalFormado from None
    if not isinstance(datos, dict) or not _es_numero(datos.get("exp")):
        raise TokenMalFormado
    emitido = datos.get("iat")
    return Vigencia(float(datos["exp"]), float(emitido) if _es_numero(emitido) else None)


def _es_numero(valor: object) -> bool:
    return isinstance(valor, int | float) and not isinstance(valor, bool) and math.isfinite(valor)


# --- Herramienta -----------------------------------------------------------------------------------------------------


class Herramienta:
    def __init__(
        self,
        config: ConfigMcp,
        cliente: httpx.AsyncClient,
        *,
        reloj: Callable[[], float] = time.time,
        cronometro: Callable[[], float] = time.monotonic,
        zona: tzinfo | None = None,
    ) -> None:
        self._base = config.agente_url
        self._url = config.agente_url + RUTA_PREGUNTAR
        self._jwt = config.jwt
        self._cliente = cliente
        self._reloj = reloj
        self._cronometro = cronometro
        self._zona = zona
        self._sin_conexion = f"No pude comunicarme con el agente en {self._base}. ¿Está corriendo?"

    async def llamar(self, argumentos: object) -> types.CallToolResult:
        try:
            return await self._llamar(argumentos)
        except Exception as e:  # noqa: BLE001 - solo el tipo al log: el mensaje podría traer datos.
            log.error("Error inesperado en el servidor MCP: tipo=%s", type(e).__name__)
            return error(MENSAJE_INTERNO)

    async def _llamar(self, argumentos: object) -> types.CallToolResult:
        pregunta = _pregunta(argumentos)
        if pregunta is None:
            log.info("Consulta no enviada: resultado=FORMATO_INVALIDO")
            return error(MENSAJE_FORMATO)
        problema = self._problema_del_token()
        if problema is not None:
            codigo, mensaje = problema
            log.info("Consulta no enviada: resultado=%s", codigo)
            return error(mensaje)

        inicio = self._cronometro()
        try:
            respuesta = await self._cliente.post(
                self._url,
                json={"pregunta": pregunta},
                headers={"Authorization": f"Bearer {self._jwt}", "Accept": "application/json"},
                timeout=TIMEOUT_SEGUNDOS,
                follow_redirects=False,
            )
        except httpx.TimeoutException:
            self._anotar("TIMEOUT", None, inicio)
            return error(self._sin_conexion)
        except httpx.HTTPError:
            self._anotar("SIN_CONEXION", None, inicio)
            return error(self._sin_conexion)

        status = respuesta.status_code
        if status != 200:
            self._anotar(f"HTTP_{status}", status, inicio)
            return error(self._mensaje_de_error(respuesta))
        datos = _respuesta_valida(respuesta)
        if datos is None:
            self._anotar("RESPUESTA_INVALIDA", status, inicio)
            return error(self._inesperado(status))
        resultado = "RESPONDIDA" if datos["encontrado"] else "NO_ENCONTRADA"
        self._anotar(resultado, status, inicio, parcial=datos["parcial"], fuentes=len(datos["fuentes"]))
        return types.CallToolResult(
            content=[types.TextContent(type="text", text=texto_de(datos))],
            structuredContent=datos,
            isError=False,
        )

    def _problema_del_token(self) -> tuple[str, str] | None:
        if not self._jwt:
            return "SIN_TOKEN", MENSAJE_SIN_TOKEN
        try:
            vigencia = leer_vigencia(self._jwt)
        except TokenMalFormado:
            return "TOKEN_MAL_FORMADO", MENSAJE_TOKEN_INVALIDO
        restante = vigencia.vence - self._reloj()
        if restante < MARGEN_VENCIMIENTO_SEGUNDOS:
            return "TOKEN_VENCIDO", self._mensaje_vencido(vigencia, ya_vencio=restante <= 0)
        return None

    def _mensaje_vencido(self, vigencia: Vigencia, *, ya_vencio: bool) -> str:
        try:
            momento = datetime.fromtimestamp(vigencia.vence, tz=self._zona)
        except (OverflowError, OSError, ValueError):
            return MENSAJE_TOKEN_INVALIDO
        cuando = f"el {momento:%d/%m} a las {momento:%H:%M}"
        duracion = ""
        if vigencia.emitido is not None and vigencia.vence - vigencia.emitido >= 3600:
            duracion = f" (dura {round((vigencia.vence - vigencia.emitido) / 3600)} h)"
        if ya_vencio:
            return f"Tu token venció {cuando}{duracion}. {_COMO_RENOVAR}"
        return f"Tu token vence {cuando}{duracion}, en menos de un minuto. {_COMO_RENOVAR}"

    def _mensaje_de_error(self, respuesta: httpx.Response) -> str:
        status = respuesta.status_code
        mensaje, campos = _cuerpo_de_error(respuesta)
        if status == 429:
            segundos, _ = segundos_retry_after(respuesta.headers.get("Retry-After"))
            return (
                f"Llegaste al límite de consultas. {mensaje or MENSAJE_LIMITE} "
                f"Podés volver a preguntar en {segundos} segundos."
            )
        if status == 400:
            if campos.get("pregunta") == MENSAJE_DETECTOR:
                return f"{MENSAJE_DETECTOR} {NO_REFORMULAR}"
            detalle = "; ".join(f"{campo}: {texto}" for campo, texto in campos.items())
            return f"{mensaje or MENSAJE_DATOS} ({detalle})" if detalle else mensaje or MENSAJE_DATOS
        if status == 401:
            return MENSAJE_TOKEN_INVALIDO
        if status == 403:
            return mensaje or MENSAJE_PERMISO
        if status == 503:
            return mensaje or MENSAJE_NO_DISPONIBLE
        if status >= 500:
            return self._sin_conexion
        return self._inesperado(status)

    def _inesperado(self, status: int) -> str:
        return f"El agente en {self._base} respondió algo inesperado (HTTP {status})."

    def _anotar(
        self, resultado: str, status: int | None, inicio: float, *, parcial: bool | None = None, fuentes: int | None = None
    ) -> None:
        ms = round((self._cronometro() - inicio) * 1000)
        log.info(
            "Pregunta al agente: resultado=%s status=%s ms=%d parcial=%s fuentes=%s",
            resultado,
            "-" if status is None else status,
            ms,
            "-" if parcial is None else str(parcial).lower(),
            "-" if fuentes is None else fuentes,
        )


def texto_de(datos: Mapping[str, Any]) -> str:
    """El texto de la herramienta: el aviso de parcial si corresponde, la respuesta y las fuentes. Nada más."""
    partes = [AVISO_PARCIAL] if datos["parcial"] else []
    partes.append(datos["respuesta"])
    if datos["fuentes"]:
        lineas = ["Fuentes:"]
        for numero, f in enumerate(datos["fuentes"], start=1):
            version = "" if f["version"] is None else f", versión {_cita(f['version'])}"
            lineas.append(
                f"{numero}. {_cita(f['titulo'])}{version}, fragmento {f['fragmento']} (documento {f['documentoId']}): "
                f"{_cita(f['extracto'])}"
            )
        partes.append("\n".join(lineas))
    return "\n\n".join(partes)


def _cita(texto: str) -> str:
    """Entre comillas y escapado como JSON: un salto de línea o unas comillas del documento no cierran la cita."""
    return json.dumps(texto, ensure_ascii=False)


def error(texto: str) -> types.CallToolResult:
    return types.CallToolResult(content=[types.TextContent(type="text", text=texto)], isError=True)


def _pregunta(argumentos: object) -> str | None:
    if not isinstance(argumentos, Mapping) or set(argumentos) != {"pregunta"}:
        return None
    pregunta = argumentos["pregunta"]
    return pregunta if isinstance(pregunta, str) else None


def _respuesta_valida(respuesta: httpx.Response) -> dict[str, Any] | None:
    try:
        datos = respuesta.json()
    except ValueError:
        return None
    return datos if _VALIDADOR_SALIDA.is_valid(datos) else None


def _cuerpo_de_error(respuesta: httpx.Response) -> tuple[str | None, dict[str, str]]:
    """mensaje y campos del ErrorResponse del agente (el formato del backend), si el cuerpo se puede leer."""
    try:
        datos = respuesta.json()
    except ValueError:
        return None, {}
    if not isinstance(datos, dict):
        return None, {}
    mensaje = datos.get("mensaje") if isinstance(datos.get("mensaje"), str) else None
    crudos = datos.get("campos")
    campos = (
        {k: v for k, v in crudos.items() if isinstance(k, str) and isinstance(v, str)} if isinstance(crudos, dict) else {}
    )
    return mensaje, campos


# --- Servidor --------------------------------------------------------------------------------------------------------


def crear_servidor(
    config: ConfigMcp,
    *,
    transporte: httpx.AsyncBaseTransport | None = None,
    reloj: Callable[[], float] = time.time,
    cronometro: Callable[[], float] = time.monotonic,
    zona: tzinfo | None = None,
) -> Server[Herramienta, Any]:
    @asynccontextmanager
    async def ciclo(_: Server[Herramienta, Any]) -> AsyncIterator[Herramienta]:
        # trust_env=False: sin HTTP_PROXY/HTTPS_PROXY/ALL_PROXY ni proxy del sistema, el token va directo al agente.
        async with httpx.AsyncClient(
            transport=transporte, trust_env=False, follow_redirects=False, timeout=TIMEOUT_SEGUNDOS
        ) as cliente:
            yield Herramienta(config, cliente, reloj=reloj, cronometro=cronometro, zona=zona)

    servidor: Server[Herramienta, Any] = Server("centro-conectado-biblioteca", version=_version(), lifespan=ciclo)

    @servidor.list_tools()
    async def herramientas() -> list[types.Tool]:
        return [HERRAMIENTA]

    # La entrada se valida acá, con mensajes en castellano: el largo y el vacío los valida el agente, con los mensajes
    # del backend.
    @servidor.call_tool(validate_input=False)
    async def llamar(nombre: str, argumentos: dict[str, Any]) -> types.CallToolResult:
        if nombre != NOMBRE:
            return error(MENSAJE_HERRAMIENTA_DESCONOCIDA)
        herramienta: Herramienta = servidor.request_context.lifespan_context
        return await herramienta.llamar(argumentos)

    return servidor


def _version() -> str:
    try:
        return version("centro-conectado-agente")
    except PackageNotFoundError:
        return "0.0.0"


class FormatoSinTexto(logging.Formatter):
    """Los registros de agente.* salen como están: llevan solo códigos y números. Los de otras bibliotecas (el SDK,
    httpx, el logger raíz) pueden traer el texto de un pedido, así que salen sin su mensaje ni su traza."""

    def format(self, record: logging.LogRecord) -> str:
        if record.name == "agente" or record.name.startswith("agente."):
            return super().format(record)
        return f"{self.formatTime(record)} {record.levelname} {record.name} : (mensaje omitido)"


def configurar_logs(destino: Any = None) -> None:
    if destino is None:
        # En Windows, stderr sale en la página de códigos de la consola: UTF-8, como el SDK hace con stdout.
        if hasattr(sys.stderr, "reconfigure"):
            sys.stderr.reconfigure(encoding="utf-8", errors="backslashreplace")
        destino = sys.stderr
    manejador = logging.StreamHandler(destino)
    manejador.setFormatter(FormatoSinTexto("%(asctime)s %(levelname)s %(name)s : %(message)s"))
    raiz = logging.getLogger()
    raiz.handlers[:] = [manejador]
    raiz.setLevel(logging.INFO)
    logging.captureWarnings(True)
    for ruidoso in ("httpx", "httpcore", "mcp"):
        logging.getLogger(ruidoso).setLevel(logging.WARNING)


async def servir(config: ConfigMcp) -> None:
    servidor = crear_servidor(config)
    async with stdio_server() as (lectura, escritura):
        await servidor.run(lectura, escritura, servidor.create_initialization_options())


def main() -> None:
    configurar_logs()
    try:
        config = ConfigMcp.desde_entorno()
    except ConfigInvalida as e:
        log.error("No arranca: %s", e)
        sys.exit(2)
    if not config.jwt:
        log.warning("Falta %s: cada consulta va a responder un error hasta que la definas y reinicies.", VARIABLE_JWT)
    anyio.run(servir, config)
