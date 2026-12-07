"""Auditoría append-only y configuración del negocio."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import (
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    SmallInteger,
    String,
    Text,
    Uuid,
    func,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base


class Auditoria(Base):
    __tablename__ = "auditoria"
    __table_args__ = (
        CheckConstraint("actor_tipo IN ('OWNER','ADMIN','SISTEMA')", name="ck_auditoria_actor"),
        Index("ix_auditoria_fecha", "fecha_servidor", "id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    usuario_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey(f"{ESQUEMA}.usuarios.id"))
    dispositivo_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id")
    )
    actor_tipo: Mapped[str] = mapped_column(String(10), nullable=False)
    accion: Mapped[str] = mapped_column(String(80), nullable=False)
    entidad: Mapped[str] = mapped_column(String(50), nullable=False)
    entidad_id: Mapped[str | None] = mapped_column(String(64))
    valor_anterior: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    valor_nuevo: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    motivo: Mapped[str | None] = mapped_column(Text)
    fecha_operacion: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    fecha_servidor: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    operacion_id: Mapped[uuid.UUID | None] = mapped_column(Uuid)


class ConfiguracionNegocio(Base):
    __tablename__ = "configuracion_negocio"
    __table_args__ = (
        CheckConstraint("id = 1", name="ck_configuracion_singleton"),
        CheckConstraint("moneda = 'PEN'", name="ck_configuracion_moneda"),
        CheckConstraint("zona_horaria = 'America/Lima'", name="ck_configuracion_zona"),
        CheckConstraint("version > 0", name="ck_configuracion_version"),
        {"schema": ESQUEMA},
    )

    id: Mapped[int] = mapped_column(SmallInteger, primary_key=True, default=1)
    nombre_negocio: Mapped[str] = mapped_column(String(200), nullable=False)
    moneda: Mapped[str] = mapped_column(String(3), nullable=False, default="PEN")
    zona_horaria: Mapped[str] = mapped_column(String(50), nullable=False, default="America/Lima")
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )
