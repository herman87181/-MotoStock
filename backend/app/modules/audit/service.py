"""Consulta paginada de auditoría append-only."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import String, cast, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ErrorMotoStock
from app.core.paginacion import codificar_cursor, decodificar_cursor, limite_valido
from app.models.audit import Auditoria


def serializar(evento: Auditoria) -> dict[str, Any]:
    return {
        "id": evento.id,
        "usuario_id": evento.usuario_id,
        "dispositivo_id": evento.dispositivo_id,
        "actor_tipo": evento.actor_tipo,
        "accion": evento.accion,
        "entidad": evento.entidad,
        "entidad_id": evento.entidad_id,
        "valor_anterior": evento.valor_anterior,
        "valor_nuevo": evento.valor_nuevo,
        "motivo": evento.motivo,
        "fecha_operacion": evento.fecha_operacion,
        "fecha_servidor": evento.fecha_servidor,
        "operacion_id": evento.operacion_id,
    }


def listar(
    sesion: Session,
    *,
    accion: str | None,
    entidad: str | None,
    dispositivo_id: uuid.UUID | None,
    desde: datetime | None,
    hasta: datetime | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Auditoria)
    if accion is not None:
        consulta = consulta.where(Auditoria.accion == accion)
    if entidad is not None:
        consulta = consulta.where(Auditoria.entidad == entidad)
    if dispositivo_id is not None:
        consulta = consulta.where(Auditoria.dispositivo_id == dispositivo_id)
    if desde is not None:
        consulta = consulta.where(Auditoria.fecha_servidor >= desde)
    if hasta is not None:
        consulta = consulta.where(Auditoria.fecha_servidor <= hasta)
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                Auditoria.fecha_servidor > fecha,
                ((Auditoria.fecha_servidor == fecha) & (cast(Auditoria.id, String) > ident)),
            )
        )
    consulta = consulta.order_by(Auditoria.fecha_servidor, cast(Auditoria.id, String)).limit(
        limite + 1
    )
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"f": ultima.fecha_servidor.isoformat(), "id": str(ultima.id)})
    return [serializar(evento) for evento in filas], siguiente


def obtener(sesion: Session, evento_id: uuid.UUID) -> dict[str, Any]:
    evento = sesion.get(Auditoria, evento_id)
    if evento is None:
        raise ErrorMotoStock("AUDITORIA_NO_EXISTE", "Evento no encontrado.", status_code=404)
    return serializar(evento)
