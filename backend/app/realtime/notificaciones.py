"""Notificaciones WebSocket publicadas solo después de un commit (docs/06).

Los servicios encolan en `sesion.info` durante la transacción; un listener de
SQLAlchemy las publica al confirmar y las descarta si hay rollback. Así una venta
revertida nunca se anuncia y una notificación perdida no afecta los datos: el cliente
refresca por REST o pull. Los eventos llevan IDs y cursor, nunca autoridad.
"""

from __future__ import annotations

import uuid
from typing import Any

from sqlalchemy import event
from sqlalchemy.orm import Session

from app.models.control import ControlOperativo
from app.realtime.hub import hub, sobre

_CLAVE = "ws_pendientes"
MAX_IDS_POR_EVENTO = 200


def _pendientes(sesion: Session) -> dict[str, Any]:
    pendientes: dict[str, Any] = sesion.info.setdefault(
        _CLAVE, {"eventos": [], "cambios": {}, "cursor": None, "revocar": []}
    )
    return pendientes


def encolar(
    sesion: Session, evento: str, datos: dict[str, Any], sesion_id: uuid.UUID | None = None
) -> None:
    _pendientes(sesion)["eventos"].append((evento, datos, sesion_id))


def encolar_cambio(
    sesion: Session, entidad: str, entidad_id: str, contenido: dict[str, Any], cursor: int
) -> None:
    """Lo llama `registrar_cambio`: agrupa IDs por evento para un solo aviso por commit."""
    pendientes = _pendientes(sesion)
    pendientes["cursor"] = cursor
    cambios: dict[str, list[str]] = pendientes["cambios"]
    if entidad == "producto":
        cambios.setdefault("products.updated", []).append(entidad_id)
    elif entidad == "codigo" and contenido.get("producto_id"):
        cambios.setdefault("products.updated", []).append(str(contenido["producto_id"]))
    elif entidad == "operacion_inventario":
        movimientos = contenido.get("movimientos", [])
        ids = [str(m["producto_id"]) for m in movimientos if "producto_id" in m]
        cambios.setdefault("inventory.updated", []).extend(ids)
    elif entidad == "venta" and contenido.get("estado") != "ANULADA":
        cambios.setdefault("sales.created", []).append(entidad_id)


def encolar_control(sesion: Session, control: ControlOperativo) -> None:
    encolar(
        sesion,
        "control.changed",
        {
            "estado": control.estado,
            "dispositivo_autorizado_id": (
                str(control.dispositivo_autorizado_id)
                if control.dispositivo_autorizado_id
                else None
            ),
            "version_control": control.version_control,
            "cursor": control.ultimo_cursor,
        },
    )


def encolar_revocacion(
    sesion: Session,
    *,
    sesion_id: uuid.UUID | None = None,
    dispositivo_id: uuid.UUID | None = None,
    usuario_id: uuid.UUID | None = None,
) -> None:
    _pendientes(sesion)["revocar"].append((sesion_id, dispositivo_id, usuario_id))


def _mensajes(pendientes: dict[str, Any]) -> list[dict[str, Any]]:
    mensajes = [sobre(e, datos, sid) for e, datos, sid in pendientes["eventos"]]
    cursor = pendientes["cursor"]
    for evento, ids in pendientes["cambios"].items():
        unicos = list(dict.fromkeys(ids))
        if evento == "sales.created":
            for venta_id in unicos[:MAX_IDS_POR_EVENTO]:
                mensajes.append(sobre(evento, {"venta_id": venta_id, "cursor": cursor}))
            continue
        acotados = unicos[:MAX_IDS_POR_EVENTO]
        mensajes.append(
            sobre(
                evento,
                {
                    "producto_ids": acotados,
                    "completo": len(acotados) == len(unicos),
                    "cursor": cursor,
                },
            )
        )
    if cursor is not None:
        mensajes.append(sobre("sync.required", {"cursor": cursor}))
    return mensajes


@event.listens_for(Session, "after_commit")
def _publicar(sesion: Session) -> None:
    pendientes = sesion.info.pop(_CLAVE, None)
    if not pendientes:
        return
    for mensaje in _mensajes(pendientes):
        hub.publicar_desde_hilo(None, mensaje)
    for sesion_id, dispositivo_id, usuario_id in pendientes["revocar"]:
        hub.revocar_desde_hilo(
            sesion_id=sesion_id, dispositivo_id=dispositivo_id, usuario_id=usuario_id
        )


@event.listens_for(Session, "after_rollback")
def _descartar(sesion: Session) -> None:
    sesion.info.pop(_CLAVE, None)
