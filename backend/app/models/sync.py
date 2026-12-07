"""Recibos idempotentes y cambios para el cursor de sincronización."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from sqlalchemy import (
    BigInteger,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    func,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base


class OperacionSincronizacion(Base):
    __tablename__ = "operaciones_sincronizacion"
    __table_args__ = (
        CheckConstraint(
            "estado IN ('PROCESADA','CONFLICTO','RECHAZADA')", name="ck_operaciones_sync_estado"
        ),
        UniqueConstraint(
            "dispositivo_id",
            "version_control",
            "secuencia_local",
            name="ux_operaciones_sync_secuencia",
        ),
        Index("ix_operaciones_sync_dispositivo", "dispositivo_id", "estado", "recibido_en"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    tipo_operacion: Mapped[str] = mapped_column(String(60), nullable=False)
    secuencia_local: Mapped[int | None] = mapped_column(BigInteger)
    version_control: Mapped[int] = mapped_column(BigInteger, nullable=False)
    contenido: Mapped[dict[str, Any]] = mapped_column(JSONB, nullable=False)
    hash_contenido: Mapped[str] = mapped_column(Text, nullable=False)
    estado: Mapped[str] = mapped_column(String(12), nullable=False)
    resultado: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    error_codigo: Mapped[str | None] = mapped_column(String(80))
    error_detalle: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    resolucion_id: Mapped[uuid.UUID | None] = mapped_column(Uuid)
    creado_en_dispositivo: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    recibido_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    procesado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    resuelto_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class CambioSincronizacion(Base):
    __tablename__ = "cambios_sincronizacion"
    __table_args__ = (
        CheckConstraint(
            "tipo_cambio IN ('UPSERT','DESACTIVAR','ELIMINAR_TECNICO')",
            name="ck_cambios_tipo",
        ),
        CheckConstraint("version > 0", name="ck_cambios_version"),
        Index("ix_cambios_grupo", "grupo_id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True)
    operacion_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(
            f"{ESQUEMA}.operaciones_sincronizacion.id",
            deferrable=True,
            initially="DEFERRED",
        )
    )
    grupo_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    entidad: Mapped[str] = mapped_column(String(50), nullable=False)
    entidad_id: Mapped[str] = mapped_column(String(64), nullable=False)
    tipo_cambio: Mapped[str] = mapped_column(String(20), nullable=False)
    version: Mapped[int] = mapped_column(BigInteger, nullable=False)
    contenido: Mapped[dict[str, Any]] = mapped_column(JSONB, nullable=False)
    fecha: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
