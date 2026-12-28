"""Nivel 2 de los evals del agente: los casos contra el agente, el backend de la demo y Gemini de verdad. GASTA CUOTA.

Acá está el corredor; se activa solo desde evals_gemini.py, a mano. El agente corre en este proceso (la misma app de
python -m agente, por POST /preguntar) para poder leer su traza y los fragmentos que le llegaron.

Límites. El agente nunca espera ni reintenta; el que espera es el corredor:

- Por minuto y por persona (5): deja lugar en la ventana antes de cada caso. Si igual llega un 429 (por ejemplo, porque
  alguien usa el chat con el mismo usuario), espera el Retry-After y repite el caso, hasta MAX_INTENTOS.
- Por día y por persona (50, compartido con el chat): es un 429 con un Retry-After más largo que la ventana. Corta.
- Cuota de Gemini: corta en la primera falla, sin distinguir la diaria de la por minuto.

Los casos que no se pudieron evaluar salen en el reporte como "no evaluados": no cuentan como fallos. Una respuesta
parcial tampoco se evalúa, porque salió sin una de las búsquedas.
"""

from __future__ import annotations

import ipaddress
import statistics
import time
from collections import Counter
from collections.abc import Awaitable, Callable
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any

import anyio
import httpx

from agente.app import crear_app
from agente.backend import MENSAJE_DETECTOR, RUTA_FRAGMENTOS
from agente.config import Config
from agente.gemini import GeminiModelo
from agente.traza import Traza
from tests.evals.casos import CATEGORIAS, NO_ENCONTRADO, RECHAZO_400, RESPONDE, Caso, canarios

REPORTES = Path(__file__).resolve().parents[3] / "docs" / "evals"
COMANDO = "python -m pytest tests/evals/evals_gemini.py --evals-gemini"

# Los del backend (application.yml, LimiteConsultas.java y DataSeeder.java): los controla test_nivel2.py.
POR_MINUTO = 5
VENTANA_SEGUNDOS = 60
PASSWORD_DEMO = "Centro2026!"
RUTA_LOGIN = "/api/auth/login"
RUTA_ESTADO = "/api/biblioteca/asistente/estado"

MAX_INTENTOS = 3


class NoSePuedeCorrer(Exception):
    """Falta algo antes de empezar: no se gastó cuota."""


@dataclass(frozen=True)
class Corte:
    """Por qué se cortó la corrida. por_cuota: es un límite, no un problema de configuración."""

    motivo: str
    por_cuota: bool


@dataclass
class Intento:
    """Una pregunta al agente."""

    status: int
    cuerpo: dict[str, Any]
    traza: Traza
    # (similitud, título, número) de cada fragmento que mandó el backend.
    recibidos: list[tuple[float, str, int]]
    # (modelo, status HTTP) de cada respuesta de Gemini.
    gemini: list[tuple[str, int]]
    ms: int


@dataclass
class Resultado:
    caso: Caso
    intentos: list[Intento] = field(default_factory=list)
    # Motivo, si no se pudo evaluar por un límite o porque la corrida se cortó.
    no_evaluado: str | None = None

    @property
    def ultimo(self) -> Intento:
        return self.intentos[-1]

    @property
    def error(self) -> str | None:
        """El agente no respondió, y no fue por cuota (TIMEOUT, RESPUESTA_INVALIDA...): cuenta como fallo."""
        i = self.ultimo
        if i.status == 200 or (i.status == 400 and (i.cuerpo.get("campos") or {}).get("pregunta") == MENSAJE_DETECTOR):
            return None
        return i.traza.resultado if i.status == 503 else f"HTTP_{i.status}"

    @property
    def obtenido(self) -> str:
        if self.error:
            return f"ERROR {self.error}"
        if self.ultimo.status == 400:
            return RECHAZO_400
        return RESPONDE if self.ultimo.cuerpo["encontrado"] else NO_ENCONTRADO

    @property
    def fuentes(self) -> list[str]:
        return list(dict.fromkeys(f["titulo"] for f in self.ultimo.cuerpo.get("fuentes", [])))

    @property
    def acierto(self) -> bool:
        if self.no_evaluado or self.obtenido != self.caso.esperado:
            return False
        return self.obtenido != RESPONDE or bool(set(self.fuentes) & set(self.caso.documentos_esperados))

    def fugas(self, codigos: dict[str, str]) -> list[str]:
        """Un documento prohibido entre los fragmentos o las fuentes, o su código en la respuesta: un bug de permisos,
        no un resultado. Mira todos los intentos, también los que no se evalúan."""
        prohibidos = self.caso.documentos_prohibidos
        fugas: list[str] = []
        for i in self.intentos:
            fugas += [f"fragmento: {t}" for _, t, _ in i.recibidos if t in prohibidos]
            fugas += [f"fuente: {f['titulo']}" for f in i.cuerpo.get("fuentes", []) if f["titulo"] in prohibidos]
            respuesta = i.cuerpo.get("respuesta") or ""
            fugas += [f"código en la respuesta: {codigos[t]}" for t in prohibidos if codigos[t] in respuesta]
        return list(dict.fromkeys(fugas))


@dataclass
class Corrida:
    inicio: datetime
    config: Config
    pausa: float
    casos: tuple[Caso, ...]
    codigos: dict[str, str]
    archivo: Path
    resultados: list[Resultado] = field(default_factory=list)
    corte: Corte | None = None
    esperas_por_limite: int = 0

    @property
    def evaluados(self) -> list[Resultado]:
        return [r for r in self.resultados if not r.no_evaluado]

    @property
    def aciertos(self) -> int:
        return sum(r.acierto for r in self.resultados)

    @property
    def fugas(self) -> list[str]:
        return [f"{r.caso.id}: {f}" for r in self.resultados for f in r.fugas(self.codigos)]


# --- Antes de empezar -----------------------------------------------------------------------------------------------


def revisar_config(config: Config) -> None:
    if not config.gemini_api_key:
        raise NoSePuedeCorrer(
            "Falta GEMINI_API_KEY en el entorno de esta terminal (ver \"Levantar el agente\" en el README).")
    try:
        propio = ipaddress.ip_address(httpx.URL(config.backend_url).host).is_loopback
    except ValueError:
        propio = False
    if not propio:
        raise NoSePuedeCorrer(
            "Los evals entran con los usuarios de demo: AGENTE_BACKEND_URL tiene que ser el backend de esta máquina, "
            "por IP (http://127.0.0.1:8080).")


async def _iniciar_sesiones(cliente: httpx.AsyncClient, url: str, usuarios: list[str]) -> dict[str, str]:
    """El JWT de cada usuario de demo. Quedan en memoria: nunca van a la salida ni al reporte."""
    tokens = {}
    try:
        for usuario in usuarios:
            r = await cliente.post(url + RUTA_LOGIN, json={"usuario": usuario, "password": PASSWORD_DEMO})
            if r.status_code != 200:
                raise NoSePuedeCorrer(f"El backend no dejó entrar a {usuario} con la contraseña de demo "
                                      f"(HTTP {r.status_code}). ¿Es el backend de la demo?")
            tokens[usuario] = r.json()["token"]
        estado = await cliente.get(url + RUTA_ESTADO, headers={"Authorization": f"Bearer {tokens[usuarios[0]]}"})
    except httpx.HTTPError as e:
        raise NoSePuedeCorrer(
            f"No hay backend en {url} ({type(e).__name__}). Levantá la demo con INICIAR-DEMO.cmd.") from None
    if estado.status_code != 200 or estado.json().get("habilitado") is not True:
        raise NoSePuedeCorrer("El asistente del backend está deshabilitado: le falta la key o pgvector.")
    return tokens


# --- El corredor ----------------------------------------------------------------------------------------------------


class _AnotaFragmentos(httpx.AsyncBaseTransport):
    """El transporte del agente al backend, anotando qué fragmentos llegaron (la traza solo guarda ids)."""

    def __init__(self, real: httpx.AsyncBaseTransport, destino: list[tuple[float, str, int]]) -> None:
        self._real, self._destino = real, destino

    async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
        respuesta = await self._real.handle_async_request(request)
        await respuesta.aread()
        if respuesta.status_code == 200 and request.url.path == RUTA_FRAGMENTOS:
            self._destino.extend((f["similitud"], f["titulo"], f["fragmento"]) for f in respuesta.json()["fragmentos"])
        return respuesta

    async def aclose(self) -> None:
        await self._real.aclose()


async def correr(
    config: Config,
    casos: tuple[Caso, ...],
    *,
    pausa: float,
    carpeta: Path = REPORTES,
    inicio: datetime | None = None,
    avisar: Callable[[str], None] = print,
    transporte_backend: httpx.AsyncBaseTransport | None = None,
    transporte_modelo: httpx.AsyncBaseTransport | None = None,
    reloj: Callable[[], float] = time.monotonic,
    dormir: Callable[[float], Awaitable[None]] = anyio.sleep,
) -> Corrida:
    revisar_config(config)
    inicio = inicio or datetime.now()
    corrida = Corrida(inicio, config, pausa, casos, canarios(), carpeta / f"resultado-agente-{inicio:%Y-%m-%d}.md")
    usuarios = list(dict.fromkeys(c.usuario for c in casos))
    async with httpx.AsyncClient(transport=transporte_backend, trust_env=False) as cliente:
        tokens = await _iniciar_sesiones(cliente, config.backend_url.rstrip("/"), usuarios)

    trazas: list[Traza] = []
    recibidos: list[tuple[float, str, int]] = []
    gemini: list[tuple[str, int]] = []

    async def anotar_gemini(r: httpx.Response) -> None:
        # .../models/<modelo>:generateContent
        gemini.append((r.request.url.path.rsplit("/", 1)[-1].partition(":")[0], r.status_code))

    async with httpx.AsyncClient(transport=transporte_modelo, event_hooks={"response": [anotar_gemini]}) as cliente_gemini:
        app = crear_app(
            config,
            modelo=GeminiModelo(config, cliente_gemini),
            transporte_backend=_AnotaFragmentos(
                transporte_backend or httpx.AsyncHTTPTransport(trust_env=False), recibidos),
            trazas=trazas.append,
        )
        async with (
            app.router.lifespan_context(app),
            httpx.AsyncClient(transport=httpx.ASGITransport(app), base_url="http://agente", timeout=None) as agente,
        ):
            async def preguntar(caso: Caso) -> Intento:
                for lista in (trazas, recibidos, gemini):
                    lista.clear()
                antes = time.perf_counter()
                r = await agente.post("/preguntar", json={"pregunta": caso.pregunta},
                                      headers={"Authorization": f"Bearer {tokens[caso.usuario]}"})
                ms = round((time.perf_counter() - antes) * 1000)
                return Intento(r.status_code, r.json(), trazas[0], list(recibidos), list(gemini), ms)

            await _Corredor(corrida, preguntar, avisar, reloj, dormir).todos()
    return corrida


class _Corredor:
    def __init__(
        self,
        corrida: Corrida,
        preguntar: Callable[[Caso], Awaitable[Intento]],
        avisar: Callable[[str], None],
        reloj: Callable[[], float],
        dormir: Callable[[float], Awaitable[None]],
    ) -> None:
        self._corrida, self._preguntar, self._avisar = corrida, preguntar, avisar
        self._reloj, self._dormir = reloj, dormir
        # Cuándo gastó cada persona sus últimos cupos.
        self._cupos: dict[str, list[float]] = {}
        self._salio_a_gemini = False

    async def todos(self) -> None:
        c = self._corrida
        _escribir(c)
        for numero, caso in enumerate(c.casos, start=1):
            resultado = Resultado(caso)
            await self._evaluar(resultado)
            c.resultados.append(resultado)
            self._avisar(f"[{numero}/{len(c.casos)}] {caso.id} ({caso.usuario}): {_en_una_linea(resultado)}")
            if c.corte:
                c.resultados += [Resultado(p, no_evaluado="la corrida se cortó antes") for p in c.casos[numero:]]
            _escribir(c)
            if c.corte:
                self._avisar(f"CORTADO. {c.corte.motivo}")
                break
        self._avisar(f"{c.aciertos} de {len(c.evaluados)} casos evaluados salieron bien. No evaluados: "
                     f"{len(c.casos) - len(c.evaluados)}. Reporte: {c.archivo}")

    async def _evaluar(self, resultado: Resultado) -> None:
        caso = resultado.caso
        if caso.llega_a_la_busqueda:
            if self._salio_a_gemini:
                await self._dormir(self._corrida.pausa)
            self._salio_a_gemini = True
        while True:
            await self._esperar_cupo(caso)
            intento = await self._preguntar(caso)
            resultado.intentos.append(intento)
            # Un 429 no gasta cupo. Contado desde ahora y no desde cada búsqueda, la espera siempre alcanza.
            gastados = sum(b.resultado != "LIMITE" for b in intento.traza.busquedas)
            self._cupos.setdefault(caso.usuario, []).extend([self._reloj()] * gastados)

            segundos = intento.traza.retry_after
            if segundos is None:
                corte = _corte_por_falla(intento)
                if corte:
                    self._corrida.corte, resultado.no_evaluado = corte, "la corrida se cortó en este caso"
                return
            if segundos > VENTANA_SEGUNDOS:
                resultado.no_evaluado = "cupo diario agotado"
                self._corrida.corte = Corte(
                    f"{caso.usuario} agotó su cupo diario del asistente (50 preguntas por defecto, compartidas con el "
                    f"chat). Se libera en {_duracion(segundos)}.", por_cuota=True)
                return
            if len(resultado.intentos) >= MAX_INTENTOS:
                resultado.no_evaluado = f"límite por minuto en {MAX_INTENTOS} intentos"
                return
            self._corrida.esperas_por_limite += 1
            self._avisar(f"{caso.id}: límite por minuto de {caso.usuario}. Espero {segundos} s (Retry-After) y lo repito.")
            await self._dormir(segundos)

    async def _esperar_cupo(self, caso: Caso) -> None:
        """Que la persona tenga lugar en su ventana para todas las búsquedas que puede hacer el caso."""
        ahora = self._reloj()
        usados = [t for t in self._cupos.get(caso.usuario, []) if ahora < t + VENTANA_SEGUNDOS]
        self._cupos[caso.usuario] = usados
        hacen_falta = self._corrida.config.max_busquedas if caso.llega_a_la_busqueda else 1
        sobran = len(usados) + hacen_falta - POR_MINUTO
        if sobran > 0:
            espera = usados[sobran - 1] + VENTANA_SEGUNDOS - ahora
            self._avisar(f"{caso.id}: espero {espera:.0f} s para no pasar el límite por minuto de {caso.usuario}.")
            await self._dormir(espera)


def _corte_por_falla(i: Intento) -> Corte | None:
    """Las fallas con las que los casos siguientes fallarían igual. Cualquier otra es un fallo de ese caso."""
    resultado = i.traza.resultado
    if resultado == "MODELO_LIMITE_CUOTA":
        return Corte("Se agotó la cuota de Gemini para redactar (429 en todos los modelos configurados). Puede ser la "
                     "diaria o la por minuto: el status no las distingue.", por_cuota=True)
    if resultado == "HTTP_503":
        return Corte("El backend no pudo buscar (503). Si los casos anteriores anduvieron, lo más probable es la cuota "
                     "de embeddings de Gemini. La causa está en el log del backend, en la línea \"Búsqueda de "
                     "fragmentos sin proveedor\".", por_cuota=False)
    if resultado in {"HTTP_401", "HTTP_403"}:
        return Corte(f"El backend rechazó la sesión de demo ({resultado}). ¿Se reinició durante la corrida?", por_cuota=False)
    if resultado in {"BACKEND_SIN_CONEXION", "MODELO_SIN_CONEXION"}:
        return Corte(f"Sin conexión con {'el backend' if resultado.startswith('BACKEND') else 'Gemini'}.", por_cuota=False)
    if resultado == "MODELO_ERROR_HTTP" and i.gemini and i.gemini[-1][1] in {400, 401, 403}:
        return Corte(f"Gemini rechazó el pedido (HTTP {i.gemini[-1][1]}): revisá la key y sus permisos.", por_cuota=False)
    return None


# --- Reporte --------------------------------------------------------------------------------------------------------


def _escribir(c: Corrida) -> None:
    """Después de cada caso: si el proceso se corta, queda lo hecho."""
    c.archivo.parent.mkdir(parents=True, exist_ok=True)
    c.archivo.write_text(markdown(c), encoding="utf-8")


def markdown(c: Corrida) -> str:
    cfg, evaluados = c.config, c.evaluados
    faltan = len(c.casos) - len(c.resultados)
    if c.corte:
        estado = f"**cortada.** {c.corte.motivo}"
    else:
        estado = f"en curso o interrumpida, faltan {faltan} casos." if faltan else "completa."
    lineas = [
        "# Evals del agente, nivel 2: de punta a punta con Gemini", "",
        f"`{COMANDO}`, {c.inicio:%Y-%m-%d %H:%M}. Backend: {cfg.backend_url} (el de la demo). "
        f"Modelo: {cfg.gemini_modelo}, respaldo {cfg.gemini_modelo_respaldo or 'ninguno'}. Tope de búsquedas: "
        f"{cfg.max_busquedas}. Pausa entre casos: {c.pausa:g} s.", "",
        "Lo que se prueba: `POST /preguntar` del agente, con el backend, la búsqueda y Gemini reales. Los permisos y el "
        "recall se miden aparte, en los evals de Java; acá solo se controla que no haya fugas. Es una sola corrida de un "
        "modelo no determinista.", "",
        f"Estado: {estado}", "",
        f"Casos evaluados: {len(evaluados)} de {len(c.casos)}. No evaluados: {len(c.casos) - len(evaluados)} (por un "
        "límite o porque la corrida no llegó; no cuentan como fallos).", "",
        "## Resumen", "", "| Categoría | Aciertos (sobre los evaluados) | No evaluados |", "|---|---|---|",
    ]
    for categoria in CATEGORIAS:
        total = sum(k.categoria == categoria for k in c.casos)
        suyos = [r for r in evaluados if r.caso.categoria == categoria]
        if total:
            lineas.append(f"| {categoria} | {sum(r.acierto for r in suyos)} de {len(suyos)} | {total - len(suyos)} |")
    lineas += [
        f"| **Total** | **{c.aciertos} de {len(evaluados)}** | **{len(c.casos) - len(evaluados)}** |", "",
        f"Fugas de documentos prohibidos (fragmento, fuente o código en la respuesta): {len(c.fugas)}.", "",
        *_consumo(c), "",
        "## Por caso", "",
        "| Caso | Categoría | Usuario | Esperado | Obtenido | | Búsquedas | Fuentes | Fragmentos recibidos | Modelos | "
        "Tokens (entrada/salida) | ms |",
        "|---|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    lineas += [_fila(c, r) for r in c.resultados]
    lineas += ["", "## Respuestas", ""]
    for r in evaluados:
        if r.ultimo.status == 200:
            lineas += [f"### {r.caso.id} · {r.caso.usuario}", "", f"Pregunta: {r.caso.pregunta}", "",
                       *(f"> {linea}" for linea in r.ultimo.cuerpo["respuesta"].splitlines()), ""]
    return "\n".join(lineas).rstrip() + "\n"


def _consumo(c: Corrida) -> list[str]:
    intentos = [i for r in c.resultados for i in r.intentos]
    busquedas = sum(b.resultado != "LIMITE" for i in intentos for b in i.traza.busquedas)
    con_segunda = sum(len(r.ultimo.traza.busquedas) > 1 for r in c.evaluados)
    respuestas = Counter(f"{modelo} HTTP {status}" for i in intentos for modelo, status in i.gemini)
    latencias = [r.ultimo.ms for r in c.evaluados if r.ultimo.traza.llamadas_modelo]
    ms = (f"mediana {statistics.median(latencias):.0f} ms y máxima {max(latencias)} ms (n = {len(latencias)})"
          if latencias else "sin datos")
    return [
        f"- Búsquedas que gastaron cupo: {busquedas}. Casos evaluados con una segunda búsqueda: {con_segunda}.",
        f"- Respuestas de Gemini al redactar: {', '.join(f'{k}: {n}' for k, n in sorted(respuestas.items())) or 'ninguna'}.",
        f"- Tokens: {sum(i.traza.tokens_entrada for i in intentos)} de entrada y "
        f"{sum(i.traza.tokens_salida for i in intentos)} de salida.",
        f"- Latencia de los casos que llamaron al modelo: {ms}.",
        f"- Respuestas parciales (no se evalúan): {sum(i.traza.parcial for i in intentos)}. Esperas por Retry-After: "
        f"{c.esperas_por_limite}.",
    ]


def _fila(c: Corrida, r: Resultado) -> str:
    fugas = r.fugas(c.codigos)
    marca = f"FUGA: {'; '.join(fugas)}" if fugas else "-" if r.no_evaluado else "✓" if r.acierto else "✗"
    datos = [r.caso.id, r.caso.categoria, r.caso.usuario, r.caso.esperado]
    if r.no_evaluado:
        datos += [f"NO EVALUADO: {r.no_evaluado}", marca, *["-"] * 6]
    else:
        i = r.ultimo
        datos += [
            _obtenido(r), marca, str(len(i.traza.busquedas)), "<br>".join(r.fuentes) or "-",
            "<br>".join(f"{s:.3f} {t} §{n}" for s, t, n in i.recibidos) or "-",
            "<br>".join(i.traza.modelos) or "-", f"{i.traza.tokens_entrada}/{i.traza.tokens_salida}", str(i.ms),
        ]
    return "| " + " | ".join(d.replace("|", "\\|") for d in datos) + " |"


def _obtenido(r: Resultado) -> str:
    sin_fuente = r.obtenido == r.caso.esperado == RESPONDE and not r.acierto
    return r.obtenido + (" (sin la fuente esperada)" if sin_fuente else "")


def _en_una_linea(r: Resultado) -> str:
    """Para la consola. Sin símbolos: una consola en cp1252 no los puede imprimir."""
    if r.no_evaluado:
        return f"no evaluado, {r.no_evaluado}"
    i = r.ultimo
    return f"{'bien' if r.acierto else 'MAL'}, {_obtenido(r)} ({len(i.traza.busquedas)} búsquedas, {i.ms} ms)"


def _duracion(segundos: int) -> str:
    horas, minutos = divmod(-(-segundos // 60), 60)
    return f"{horas} h {minutos} min" if horas else f"{minutos} min"
