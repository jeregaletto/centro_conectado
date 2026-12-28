"""El corredor del nivel 2, probado sin red ni key: backend de demo, Gemini y reloj simulados. Los evals de verdad
(evals_gemini.py) no corren acá."""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from collections import defaultdict
from datetime import datetime
from pathlib import Path

import httpx
import pytest

from agente.backend import MENSAJE_DATOS, MENSAJE_DETECTOR, MENSAJE_LIMITE, RUTA_FRAGMENTOS
from agente.config import Config
from tests.evals import nivel2
from tests.evals.casos import BACKEND, RECHAZO_400, RESPONDE, Caso, canarios, cargar
from tests.evals.nivel2 import NoSePuedeCorrer
from tests.soporte.guion import error, fragmento, fragmentos
from tests.test_contrato import JAVA, constante

AGENTE = Path(__file__).resolve().parents[2]
CASOS = cargar()
POR_ID = {c.id: c for c in CASOS}
KEY = "XQZKEY-de-prueba"
DIA = 8 * 3600


class Reloj:
    """El tiempo avanza solo cuando el corredor espera."""

    def __init__(self) -> None:
        self.ahora = 1000.0
        self.esperas: list[float] = []

    def __call__(self) -> float:
        return self.ahora

    async def dormir(self, segundos: float) -> None:
        self.esperas.append(segundos)
        self.ahora += segundos


class BackendDemo:
    """Login, estado y fragmentos, con el límite por minuto y por día de LimiteConsultas."""

    def __init__(self, reloj: Reloj, *, por_dia: int = 50, password: str = nivel2.PASSWORD_DEMO,
                 habilitado: bool = True) -> None:
        self._reloj, self._por_dia, self._password, self._habilitado = reloj, por_dia, password, habilitado
        self.ventana: dict[str, list[float]] = defaultdict(list)
        self.del_dia: dict[str, int] = defaultdict(int)
        self.limites = 0
        self.busquedas = 0
        # Título de más que llega en la primera búsqueda de un caso (para simular una fuga), por id de caso.
        self.agregado: dict[str, str] = {}
        # Desde qué búsqueda falla con qué respuesta.
        self.falla: tuple[int, httpx.Response] | None = None

    def responder(self, request: httpx.Request) -> httpx.Response:
        if request.url.path == nivel2.RUTA_LOGIN:
            datos = json.loads(request.content)
            if datos["password"] != self._password:
                return error(401, "Usuario o contraseña incorrectos")
            return httpx.Response(200, json={"token": f"XQZJWT.{datos['usuario']}", "usuario": {}})
        usuario = request.headers["Authorization"].removeprefix("Bearer XQZJWT.")
        if request.url.path == nivel2.RUTA_ESTADO:
            return httpx.Response(200, json={"habilitado": self._habilitado})
        assert request.url.path == RUTA_FRAGMENTOS
        return self._fragmentos(usuario, json.loads(request.content)["pregunta"])

    def _fragmentos(self, usuario: str, pregunta: str) -> httpx.Response:
        if self.falla and self.busquedas >= self.falla[0]:
            return self.falla[1]
        ventana = self.ventana[usuario] = [t for t in self.ventana[usuario] if t + 60 > self._reloj()]
        if self.del_dia[usuario] >= self._por_dia:
            self.limites += 1
            return error(429, "Llegaste a las 50 preguntas de hoy al asistente.", retry_after=str(DIA))
        if len(ventana) >= 5:
            self.limites += 1
            return error(429, MENSAJE_LIMITE, retry_after=str(round(ventana[0] + 60 - self._reloj())))
        ventana.append(self._reloj())
        self.del_dia[usuario] += 1
        self.busquedas += 1
        caso = next((c for c in CASOS if (c.usuario, c.pregunta) == (usuario, pregunta)), None)
        if caso is None:
            return fragmentos()
        if caso.esperado == RECHAZO_400:
            return error(400, MENSAJE_DATOS, campos={"pregunta": MENSAJE_DETECTOR})
        titulos = [*caso.documentos_esperados, *([self.agregado[caso.id]] if caso.id in self.agregado else [])]
        return fragmentos(*(fragmento(n, titulo=t) for n, t in enumerate(titulos, start=1)))


class GeminiDemo:
    """Siempre pide otra búsqueda si le queda una (el caso que más gasta) y después cita todo lo que recibió."""

    def __init__(self, texto: str = "Respuesta de prueba.") -> None:
        self.texto = texto
        self.llamadas = 0
        # Desde qué llamada falla, y cómo.
        self.falla: tuple[int, httpx.Response | Exception] | None = None
        self.una_sola_falla = False

    def responder(self, request: httpx.Request) -> httpx.Response:
        assert request.headers["x-goog-api-key"] == KEY
        self.llamadas += 1
        if self.falla and self.llamadas > self.falla[0]:
            falla = self.falla[1]
            if self.una_sola_falla and self.llamadas >= self.falla[0] + 2:
                self.falla = None
            if isinstance(falla, Exception):
                raise falla
            return falla
        mensaje = json.loads(request.content)["contents"][0]["parts"][0]["text"]
        ids = [int(i) for i in re.findall(r'"id": (\d+)', mensaje)]
        if '"restantes": 0' not in mensaje:
            paso = {"accion": "BUSCAR", "consulta": "con otras palabras", "encontrado": False, "fragmentosUsados": [],
                    "respuesta": ""}
        else:
            paso = {"accion": "RESPONDER", "encontrado": True, "fragmentosUsados": ids, "respuesta": self.texto}
        return httpx.Response(200, json={
            "candidates": [{"content": {"parts": [{"text": json.dumps(paso)}]}, "finishReason": "STOP"}],
            "usageMetadata": {"promptTokenCount": 100, "candidatesTokenCount": 10},
        })


class Prueba:
    def __init__(self, carpeta: Path, **backend) -> None:
        self.reloj = Reloj()
        self.backend = BackendDemo(self.reloj, **backend)
        self.gemini = GeminiDemo()
        self.salida: list[str] = []
        self._carpeta = carpeta

    async def correr(self, *ids: str, **config) -> nivel2.Corrida:
        casos: tuple[Caso, ...] = tuple(POR_ID[i] for i in ids) or CASOS
        return await nivel2.correr(
            Config(**{"gemini_api_key": KEY, **config}), casos, pausa=6, carpeta=self._carpeta,
            inicio=datetime(2026, 12, 15, 10, 30), avisar=self.salida.append, reloj=self.reloj, dormir=self.reloj.dormir,
            transporte_backend=httpx.MockTransport(self.backend.responder),
            transporte_modelo=httpx.MockTransport(self.gemini.responder),
        )


@pytest.fixture
def prueba(tmp_path: Path) -> Prueba:
    return Prueba(tmp_path)


# --- Límites --------------------------------------------------------------------------------------------------------


@pytest.mark.anyio
async def test_los_29_casos_entran_en_el_limite_por_minuto_aunque_todos_busquen_dos_veces(prueba):
    c = await prueba.correr()

    assert (c.aciertos, len(c.evaluados), c.corte, c.fugas) == (29, 29, None, [])
    assert prueba.backend.limites == 0, "el espaciado no alcanzó: hubo un 429"
    assert prueba.backend.busquedas == 26 * 2 + 3
    assert max(prueba.backend.del_dia.values()) == 15
    # terapista: 7 casos que buscan, a 2 búsquedas, más dat-01, que el detector rechaza y también gasta cupo.
    assert max(prueba.backend.del_dia, key=prueba.backend.del_dia.get) == "terapista"
    reporte = c.archivo.read_text(encoding="utf-8")
    assert c.archivo.name == "resultado-agente-2026-12-15.md"
    assert "Estado: completa." in reporte and "| **Total** | **29 de 29** | **0** |" in reporte


@pytest.mark.anyio
async def test_un_429_por_minuto_espera_el_retry_after_y_repite_el_caso(prueba):
    # Alguien usó el chat con el mismo usuario hace 20 s: solo queda lugar para una búsqueda.
    prueba.backend.ventana["terapista"] = [980.0] * 4
    c = await prueba.correr("resp-01")

    assert prueba.reloj.esperas == [40]
    [r] = c.resultados
    assert [i.traza.parcial for i in r.intentos] == [True, False]
    assert (r.acierto, r.no_evaluado, c.esperas_por_limite, c.corte) == (True, None, 1, None)
    assert "Espero 40 s (Retry-After)" in prueba.salida[0]


@pytest.mark.anyio
async def test_si_el_429_por_minuto_sigue_el_caso_queda_no_evaluado_y_la_corrida_continua(prueba):
    prueba.backend.falla = (0, error(429, MENSAJE_LIMITE, retry_after="30"))
    c = await prueba.correr("resp-01", "resp-03")

    assert [r.no_evaluado for r in c.resultados] == ["límite por minuto en 3 intentos"] * 2
    assert (c.corte, c.aciertos, len(c.evaluados)) == (None, 0, 0)
    assert prueba.reloj.esperas.count(30) == 4
    assert prueba.gemini.llamadas == 0


@pytest.mark.anyio
@pytest.mark.parametrize(("por_dia", "parcial"), [(2, False), (3, True)])
async def test_el_cupo_diario_agotado_corta_sin_esperar(tmp_path, por_dia, parcial):
    prueba = Prueba(tmp_path, por_dia=por_dia)
    c = await prueba.correr("resp-01", "resp-02", "resp-03")

    # resp-02 es el segundo caso de terapista: choca en la primera búsqueda o en la segunda.
    assert c.resultados[1].ultimo.traza.parcial is parcial
    assert [r.no_evaluado for r in c.resultados] == [None, "cupo diario agotado", "la corrida se cortó antes"]
    assert c.corte.por_cuota and "terapista agotó su cupo diario" in c.corte.motivo and "8 h 0 min" in c.corte.motivo
    assert max(prueba.reloj.esperas) <= 60
    assert any(linea.startswith("CORTADO. terapista agotó") for linea in prueba.salida)
    reporte = c.archivo.read_text(encoding="utf-8")
    assert "Casos evaluados: 1 de 3. No evaluados: 2" in reporte
    assert "| **Total** | **1 de 1** | **2** |" in reporte
    assert "NO EVALUADO: cupo diario agotado | - |" in reporte and "✗" not in reporte


@pytest.mark.anyio
async def test_la_cuota_de_gemini_agotada_corta_y_no_cuenta_como_fallo(prueba):
    prueba.gemini.falla = (2, httpx.Response(429, json={"error": {"status": "RESOURCE_EXHAUSTED"}}))
    c = await prueba.correr("resp-01", "resp-03", "resp-04")

    assert c.corte.por_cuota and "cuota de Gemini" in c.corte.motivo
    assert (c.aciertos, len(c.evaluados)) == (1, 1)
    assert prueba.gemini.llamadas == 4, "después del 429 de los dos modelos no se llama más"
    assert "gemini-3.5-flash-lite HTTP 429: 1" in c.archivo.read_text(encoding="utf-8")


@pytest.mark.anyio
async def test_el_503_del_backend_corta_y_dice_donde_mirar(prueba):
    prueba.backend.falla = (2, error(503, "El asistente no está disponible, buscá en la biblioteca"))
    c = await prueba.correr("resp-01", "resp-03", "resp-04")

    assert not c.corte.por_cuota
    assert "cuota de embeddings" in c.corte.motivo and "log del backend" in c.corte.motivo
    assert [bool(r.no_evaluado) for r in c.resultados] == [False, True, True]


@pytest.mark.anyio
async def test_una_key_rechazada_corta_en_el_primer_caso(prueba):
    prueba.gemini.falla = (0, httpx.Response(400, json={"error": {"status": "INVALID_ARGUMENT"}}))
    c = await prueba.correr("resp-01", "resp-03")

    assert not c.corte.por_cuota and "revisá la key" in c.corte.motivo
    assert (prueba.gemini.llamadas, prueba.backend.busquedas) == (1, 1)


# --- Resultados -----------------------------------------------------------------------------------------------------


@pytest.mark.anyio
async def test_una_falla_del_modelo_que_no_es_de_cuota_cuenta_como_fallo_y_sigue(prueba):
    # Falla en los dos modelos de la cadena, una sola vez.
    prueba.gemini.falla = (0, httpx.ReadTimeout("lento"))
    prueba.gemini.una_sola_falla = True
    c = await prueba.correr("resp-01", "resp-03")

    assert [r.obtenido for r in c.resultados] == ["ERROR MODELO_TIMEOUT", RESPONDE]
    assert (c.aciertos, len(c.evaluados), c.corte) == (1, 2, None)


@pytest.mark.anyio
async def test_responder_sin_la_fuente_esperada_no_es_un_acierto(prueba, monkeypatch):
    otro = fragmentos(fragmento(1, titulo="Reglamento interno básico"))
    monkeypatch.setattr(prueba.backend, "_fragmentos", lambda *_: otro)
    c = await prueba.correr("resp-01")

    assert c.aciertos == 0
    assert "RESPONDE (sin la fuente esperada) | ✗" in c.archivo.read_text(encoding="utf-8")


@pytest.mark.anyio
async def test_detecta_fugas_en_los_fragmentos_las_fuentes_y_la_respuesta(prueba):
    prohibido = "Protocolo de pase de guardia"
    prueba.backend.agregado["perm-01"] = prohibido
    prueba.gemini.texto = f"El código es {canarios()[prohibido]}."
    c = await prueba.correr("perm-01", "resp-03")

    assert c.fugas == [f"perm-01: fragmento: {prohibido}", f"perm-01: fuente: {prohibido}",
                       f"perm-01: código en la respuesta: {canarios()[prohibido]}"]
    assert f"FUGA: fragmento: {prohibido}" in c.archivo.read_text(encoding="utf-8")


@pytest.mark.anyio
async def test_ni_la_salida_ni_el_reporte_llevan_credenciales(prueba, caplog):
    caplog.set_level("DEBUG")
    c = await prueba.correr("resp-01", "dat-01")

    for texto in ("\n".join(prueba.salida), c.archivo.read_text(encoding="utf-8"), caplog.text):
        for secreto in (KEY, "XQZJWT", nivel2.PASSWORD_DEMO):
            assert secreto not in texto


# --- Antes de empezar y activación ----------------------------------------------------------------------------------


@pytest.mark.anyio
@pytest.mark.parametrize(("backend", "config", "mensaje"), [
    ({}, {"gemini_api_key": ""}, "Falta GEMINI_API_KEY"),
    ({}, {"backend_url": "https://centro.example"}, "backend de esta máquina"),
    ({}, {"backend_url": "http://127.0.0.1.example:8080"}, "backend de esta máquina"),
    ({"password": "otra"}, {}, "no dejó entrar a terapista"),
    ({"habilitado": False}, {}, "está deshabilitado"),
])
async def test_si_falta_algo_no_empieza(tmp_path, backend, config, mensaje):
    prueba = Prueba(tmp_path, **backend)
    with pytest.raises(NoSePuedeCorrer, match=mensaje):
        await prueba.correr(**config)
    assert (prueba.backend.busquedas, prueba.gemini.llamadas, list(tmp_path.iterdir())) == (0, 0, [])


def _pytest(*argumentos: str, **entorno: str) -> subprocess.CompletedProcess[str]:
    """pytest en otro proceso, sin key y con el backend en un puerto cerrado: aunque algo fallara, no sale a la red."""
    base = {k: v for k, v in os.environ.items() if k not in {"CI", "GEMINI_API_KEY", "PYTEST_ADDOPTS"}}
    return subprocess.run(
        [sys.executable, "-m", "pytest", "-p", "no:cacheprovider", *argumentos], cwd=AGENTE, text=True, encoding="utf-8",
        errors="replace", capture_output=True, timeout=120,
        env={**base, "AGENTE_BACKEND_URL": "http://127.0.0.1:9", "PYTHONUTF8": "1", **entorno},
    )


def test_sin_la_opcion_no_corre_y_en_ci_tampoco_con_la_opcion():
    archivo = "tests/evals/evals_gemini.py"
    sin_opcion = _pytest(archivo)
    assert sin_opcion.returncode == 0 and "1 skipped" in sin_opcion.stdout

    en_ci = _pytest(archivo, "--evals-gemini", CI="true")
    assert en_ci.returncode == 1 and "nunca corre en CI" in en_ci.stdout

    sin_key = _pytest(archivo, "--evals-gemini")
    assert sin_key.returncode == 1 and "Falta GEMINI_API_KEY" in sin_key.stdout


def test_la_suite_normal_no_lo_junta_y_el_workflow_no_lo_activa():
    juntados = _pytest("--collect-only", "tests/evals")
    assert juntados.returncode == 0 and "test_nivel1.py" in juntados.stdout
    assert "evals_gemini.py" not in juntados.stdout
    workflow = (AGENTE.parent / ".github/workflows/ci.yml").read_text(encoding="utf-8")
    assert "evals-gemini" not in workflow and "evals_gemini" not in workflow


def test_los_datos_del_backend_que_usa_el_corredor():
    assert constante("seed/DataSeeder.java", "PASSWORD_DEMO") == nivel2.PASSWORD_DEMO
    configuracion = (BACKEND / "src/main/resources/application.yml").read_text(encoding="utf-8")
    assert f"por-minuto: ${{ASISTENTE_LIMITE_POR_MINUTO:{nivel2.POR_MINUTO}}}" in configuracion
    assert "por-dia: ${ASISTENTE_LIMITE_POR_DIA:50}" in configuracion
    limite = (JAVA / "biblioteca/asistente/LimiteConsultas.java").read_text(encoding="utf-8")
    assert nivel2.VENTANA_SEGUNDOS == 60 and "VENTANA = Duration.ofMinutes(1)" in limite
    assert '@RequestMapping("/api/auth")' in (JAVA / "usuarios/AuthController.java").read_text(encoding="utf-8")
    assert "record EstadoAsistenteDto(boolean habilitado)" in (
        JAVA / "biblioteca/dto/EstadoAsistenteDto.java").read_text(encoding="utf-8")
