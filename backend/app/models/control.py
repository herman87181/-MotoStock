"""Vinculación PC/móvil, control exclusivo y sesiones de escáner."""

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
    Integer,
    SmallInteger,
    String,
    Text,
    Uuid,
    func,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base


class Vinculacion(Base):
    __tablename__ = "vinculaciones"
    __table_args__ = (
        CheckConstraint("movil_id <> desktop_id", name="ck_vinculaciones_distintos"),
        Index(
            "ux_vinculaciones_activa",
            text("(true)"),
            unique=True,
            postgresql_where=text("revocado_en IS NULL"),
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    movil_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    desktop_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    fecha: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    revocado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class TokenVinculacion(Base):
    __tablename__ = "tokens_vinculacion"
    __table_args__ = (
        Index("ux_tokens_vinculacion_hash", "token_hash", unique=True),
        Index("ix_tokens_vinculacion_expiracion", "expiracion"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    desktop_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    token_hash: Mapped[str] = mapped_column(Text, nullable=False)
    expiracion: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    utilizado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class ControlOperativo(Base):
    __tablename__ = "control_operativo"
    __table_args__ = (
        CheckConstraint("id = 1", name="ck_control_singleton"),
        CheckConstraint(
            "estado IN ('UNASSIGNED','MOBILE_ACTIVE','DESKTOP_ACTIVE','TRANSFERRING')",
            name="ck_control_estado",
        ),
        CheckConstraint("version_control >= 0", name="ck_control_version"),
        CheckConstraint("ultimo_cursor >= 0", name="ck_control_cursor"),
        {"schema": ESQUEMA},
    )

    id: Mapped[int] = mapped_column(SmallInteger, primary_key=True, default=1)
    dispositivo_autorizado_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id")
    )
    estado: Mapped[str] = mapped_column(String(20), nullable=False, default="UNASSIGNED")
    version_control: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    generacion_servidor: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, default=uuid.uuid4)
    ultimo_cursor: Mapped[int] = mapped_column(BigInteger, nullable=False, default=0)
    transferencia_id: Mapped[uuid.UUID | None] = mapped_column(Uuid)
    origen_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey(f"{ESQUEMA}.dispositivos.id"))
    destino_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey(f"{ESQUEMA}.dispositivos.id"))
    etapa: Mapped[str | None] = mapped_column(String(40))
    cursor_requerido: Mapped[int | None] = mapped_column(BigInteger)
    secuencia_liberada: Mapped[int | None] = mapped_column(BigInteger)
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )


class SesionEscaner(Base):
    __tablename__ = "sesiones_escaner"
    __table_args__ = (
        CheckConstraint(
            "estado IN ('SOLICITADA','ACTIVA','PAUSADA','CERRADA')", name="ck_sesiones_estado"
        ),
        Index(
            "ux_sesiones_escaner_abierta",
            text("(true)"),
            unique=True,
            postgresql_where=text("estado <> 'CERRADA'"),
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    vinculacion_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.vinculaciones.id"), nullable=False
    )
    operacion_cliente_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False)
    estado: Mapped[str] = mapped_column(String(15), nullable=False, default="SOLICITADA")
    iniciado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    vence_en: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    finalizado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class EventoEscaner(Base):
    __tablename__ = "eventos_escaner"
    __table_args__ = (
        CheckConstraint("estado IN ('PENDIENTE','ACEPTADO','RECHAZADO')", name="ck_eventos_estado"),
        Index("ix_eventos_sesion_fecha", "sesion_id", "creado_en"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True)
    sesion_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.sesiones_escaner.id"), nullable=False
    )
    codigo: Mapped[str] = mapped_column(String(128), nullable=False)
    formato: Mapped[str] = mapped_column(String(20), nullable=False)
    estado: Mapped[str] = mapped_column(String(10), nullable=False, default="PENDIENTE")
    resultado: Mapped[dict[str, Any] | None] = mapped_column(JSONB)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    confirmado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    hash_contenido: Mapped[str] = mapped_column(Text, nullable=False)
