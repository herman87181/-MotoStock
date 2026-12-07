"""Operaciones de inventario, movimientos y conteos."""

from __future__ import annotations

import uuid
from datetime import datetime

from sqlalchemy import (
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    func,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base


class OperacionInventario(Base):
    __tablename__ = "operaciones_inventario"
    __table_args__ = (
        CheckConstraint(
            "tipo IN ('STOCK_INICIAL','ENTRADA','VENTA','PERDIDA_DANO',"
            "'DEVOLUCION_PROVEEDOR','DEVOLUCION_CLIENTE','AJUSTE','REVERSA')",
            name="ck_operaciones_tipo",
        ),
        CheckConstraint(
            "tipo NOT IN ('PERDIDA_DANO','DEVOLUCION_PROVEEDOR','AJUSTE','REVERSA') "
            "OR (motivo IS NOT NULL AND btrim(motivo) <> '')",
            name="ck_operaciones_motivo",
        ),
        Index("ux_operaciones_reversa", "operacion_original_id", unique=True),
        Index("ix_operaciones_fecha", "fecha", "id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    tipo: Mapped[str] = mapped_column(String(30), nullable=False)
    proveedor: Mapped[str | None] = mapped_column(String(200))
    motivo: Mapped[str | None] = mapped_column(Text)
    operacion_original_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(f"{ESQUEMA}.operaciones_inventario.id")
    )
    fecha: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    registrado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class MovimientoInventario(Base):
    __tablename__ = "movimientos_inventario"
    __table_args__ = (
        CheckConstraint("cantidad <> 0", name="ck_movimientos_cantidad"),
        CheckConstraint("stock_anterior >= 0", name="ck_movimientos_anterior"),
        CheckConstraint("stock_resultante >= 0", name="ck_movimientos_resultante"),
        CheckConstraint(
            "stock_resultante = stock_anterior + cantidad", name="ck_movimientos_aritmetica"
        ),
        UniqueConstraint("operacion_id", "producto_id", name="ux_movimientos_operacion_producto"),
        Index("ix_movimientos_producto_fecha", "producto_id", "creado_en", "id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    operacion_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.operaciones_inventario.id"), nullable=False
    )
    producto_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.productos.id"), nullable=False
    )
    cantidad: Mapped[int] = mapped_column(Integer, nullable=False)
    stock_anterior: Mapped[int] = mapped_column(Integer, nullable=False)
    stock_resultante: Mapped[int] = mapped_column(Integer, nullable=False)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class ConteoInventario(Base):
    __tablename__ = "conteos_inventario"
    __table_args__ = (
        CheckConstraint("tipo IN ('GENERAL','PARCIAL')", name="ck_conteos_tipo"),
        CheckConstraint(
            "estado IN ('EN_CURSO','CONFIRMADO','CANCELADO')", name="ck_conteos_estado"
        ),
        CheckConstraint(
            "estado = 'EN_CURSO' OR finalizado_en IS NOT NULL", name="ck_conteos_finalizado"
        ),
        CheckConstraint("version > 0", name="ck_conteos_version"),
        Index("ux_conteos_ajuste", "operacion_ajuste_id", unique=True),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    tipo: Mapped[str] = mapped_column(String(10), nullable=False)
    estado: Mapped[str] = mapped_column(String(15), nullable=False, default="EN_CURSO")
    iniciado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    finalizado_en: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    operacion_ajuste_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(f"{ESQUEMA}.operaciones_inventario.id")
    )
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)


class DetalleConteo(Base):
    __tablename__ = "detalles_conteo"
    __table_args__ = (
        CheckConstraint("stock_esperado >= 0", name="ck_detalles_conteo_esperado"),
        CheckConstraint(
            "cantidad_contada IS NULL OR cantidad_contada >= 0",
            name="ck_detalles_conteo_contada",
        ),
        CheckConstraint("version_stock > 0", name="ck_detalles_conteo_version_stock"),
        UniqueConstraint("conteo_id", "producto_id", name="ux_detalles_conteo"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    conteo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.conteos_inventario.id"), nullable=False
    )
    producto_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.productos.id"), nullable=False
    )
    stock_esperado: Mapped[int] = mapped_column(Integer, nullable=False)
    cantidad_contada: Mapped[int | None] = mapped_column(Integer)
    version_stock: Mapped[int] = mapped_column(Integer, nullable=False)
    observacion: Mapped[str | None] = mapped_column(Text)
