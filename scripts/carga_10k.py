"""AC-33: carga de 10 000 SKU y latencia de identificación por código (línea base local).

Uso (lo invoca scripts/carga_local.sh contra un backend sobre la base *_test):
    uv run --project backend python scripts/carga_10k.py URL USUARIO PASSWORD [N]

Mide en el servidor local, por HTTP real con conexión persistente, la latencia de
`GET /codigos/buscar` (identificación de un código escaneado) y de la búsqueda por
texto. No mide cámara, Wi-Fi ni el teléfono: no es el SLA de docs/10 y no debe
presentarse como tal.
"""

from __future__ import annotations

import http.client
import json
import random
import statistics
import sys
import time
import uuid
from typing import Any
from urllib.parse import quote, urlsplit


class Cliente:
    def __init__(self, base: str) -> None:
        partes = urlsplit(base)
        self.prefijo = partes.path.rstrip("/")
        self.conexion = http.client.HTTPConnection(partes.hostname, partes.port, timeout=30)
        self.cabeceras: dict[str, str] = {"Content-Type": "application/json"}

    def pedir(
        self, metodo: str, ruta: str, cuerpo: Any = None, extra: dict[str, str] | None = None
    ) -> tuple[int, Any]:
        datos = None if cuerpo is None else json.dumps(cuerpo)
        self.conexion.request(
            metodo, self.prefijo + ruta, body=datos, headers={**self.cabeceras, **(extra or {})}
        )
        respuesta = self.conexion.getresponse()
        texto = respuesta.read()
        return respuesta.status, (json.loads(texto) if texto else None)


def percentiles(muestras: list[float]) -> dict[str, float]:
    ordenadas = sorted(muestras)

    def p(q: float) -> float:
        return round(ordenadas[min(len(ordenadas) - 1, int(q * len(ordenadas)))], 2)

    return {
        "n": len(ordenadas),
        "p50_ms": p(0.50),
        "p95_ms": p(0.95),
        "p99_ms": p(0.99),
        "max_ms": round(ordenadas[-1], 2),
        "media_ms": round(statistics.fmean(ordenadas), 2),
    }


def main() -> None:
    base, usuario, password = sys.argv[1:4]
    total = int(sys.argv[4]) if len(sys.argv) > 4 else 10_000
    cliente = Cliente(base)
    estado, sesion = cliente.pedir(
        "POST",
        "/auth/login",
        {
            "nombre_usuario": usuario,
            "password": password,
            "dispositivo": {"tipo": "DESKTOP", "nombre": "PC carga"},
        },
    )
    assert estado == 200, sesion
    cliente.cabeceras["Authorization"] = f"Bearer {sesion['access_token']}"
    control = sesion["control"]
    estado, activo = cliente.pedir(
        "POST",
        "/control/activate-inicial",
        {
            "version_control": control["version_control"],
            "generacion_servidor": control["generacion_servidor"],
            "cursor_aplicado": control["ultimo_cursor"],
        },
    )
    assert estado == 200, activo
    comercial = {
        "X-Control-Version": str(activo["version_control"]),
        "X-Generacion-Servidor": control["generacion_servidor"],
    }

    def mutar(ruta: str, cuerpo: dict[str, Any]) -> Any:
        estado, datos = cliente.pedir(
            "POST", ruta, cuerpo, {**comercial, "Idempotency-Key": str(uuid.uuid4())}
        )
        assert estado in (200, 201), datos
        return datos

    categoria = mutar("/categorias", {"id": str(uuid.uuid4()), "nombre": "Carga"})
    inicio = time.perf_counter()
    codigos: list[str] = []
    for i in range(total):
        producto = mutar(
            "/productos",
            {
                "id": str(uuid.uuid4()),
                "categoria_id": categoria["id"],
                "nombre": f"Repuesto de carga {i:05d}",
                "precio_venta_centimos": 1000 + i,
                "stock_inicial": i % 7,
            },
        )
        codigos.append(producto["codigos"][0]["codigo"])
    alta_s = time.perf_counter() - inicio

    random.seed(33)
    identificacion: list[float] = []
    for codigo in random.choices(codigos, k=1000):
        t0 = time.perf_counter()
        estado, _ = cliente.pedir("GET", f"/codigos/buscar?codigo={quote(codigo)}")
        identificacion.append((time.perf_counter() - t0) * 1000)
        assert estado == 200
    busqueda: list[float] = []
    for _ in range(300):
        termino = f"{random.randrange(total):05d}"
        t0 = time.perf_counter()
        estado, _ = cliente.pedir("GET", f"/productos?buscar={termino}&limite=20")
        busqueda.append((time.perf_counter() - t0) * 1000)
        assert estado == 200

    print(
        json.dumps(
            {
                "sku": total,
                "alta_total_s": round(alta_s, 1),
                "identificacion_por_codigo": percentiles(identificacion),
                "busqueda_por_texto": percentiles(busqueda),
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
