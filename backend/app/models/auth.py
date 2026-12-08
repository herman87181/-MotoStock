"""Cuenta única, dispositivos y sesiones."""

from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    Uuid,
    func,
    text,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base


class Usuario(Base):
    __tablename__ = "usuarios"
    __table_args__ = (
        CheckConstraint("btrim(nombre_usuario) <> ''", name="ck_usuarios_nombre"),
        Index("ux_usuarios_nombre", text("lower(nombre_usuario)"), unique=True),
        Index(
            "ux_usuarios_unico_activo",
            "activo",
            unique=True,
            postgresql_where=text("activo"),
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    nombre_usuario: Mapped[str] = mapped_column(String(80), nullable=False)
    password_hash: Mapped[str] = mapped_column(Text, nullable=False)
    activo: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    debe_cambiar_password: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )


class Dispositivo(Base):
    __tablename__ = "dispositivos"
    __table_args__ = (
        CheckConstraint("tipo IN ('MOBILE', 'DESKTOP')", name="ck_dispositivos_tipo"),
        CheckConstraint("contador_producto >= 0", name="ck_dispositivos_contador_producto"),
        CheckConstraint("contador_venta >= 0", name="ck_dispositivos_contador_venta"),
        Index("ux_dispositivos_prefijo", "prefijo_codigo", unique=True),
        Index(
            "ux_dispositivos_tipo_activo",
            "tipo",
            unique=True,
            postgresql_where=text("activo AND revocado_en IS NULL"),
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    nombre: Mapped[str] = mapped_column(String(100), nullable=False)
    tipo: Mapped[str] = mapped_column(String(10), nullable=False)
    activo: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    prefijo_codigo: Mapped[str] = mapped_column(String(24), nullable=False)
    contador_producto: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    contador_venta: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    ultima_conexion: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    revocado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    token_push: Mapped[str | None] = mapped_column(Text)


class Sesion(Base):
    __tablename__ = "sesiones"
    __table_args__ = (
        Index("ux_sesiones_token_hash", "token_hash", unique=True),
        Index("ix_sesiones_dispositivo_revocado", "dispositivo_id", "revocado_en"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    token_hash: Mapped[str] = mapped_column(Text, nullable=False)
    familia_id: Mapped[uuid.UUID] = mapped_column(Uuid, nullable=False, default=uuid.uuid4)
    expiracion: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    ultimo_uso: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    rotado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    revocado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class IntentoLogin(Base):
    """Contador de fallos de login por clave (usuario normalizado con hash, o IP).

    H-16: bloqueo progresivo sin Redis. No guarda el nombre de usuario en claro.
    """

    __tablename__ = "intentos_login"
    __table_args__ = (
        CheckConstraint("fallos >= 0", name="ck_intentos_login_fallos"),
        {"schema": ESQUEMA},
    )

    clave: Mapped[str] = mapped_column(String(100), primary_key=True)
    fallos: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    bloqueado_hasta: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )
