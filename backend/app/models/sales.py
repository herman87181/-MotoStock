"""Ventas, pagos, devoluciones y reembolsos."""

from __future__ import annotations

import uuid
from datetime import datetime
from decimal import Decimal

from sqlalchemy import (
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    Numeric,
    String,
    Text,
    UniqueConstraint,
    Uuid,
    func,
)
from sqlalchemy.orm import Mapped, mapped_column

from app.models.base import ESQUEMA, Base

MONTO = Numeric(12, 2)


class Venta(Base):
    __tablename__ = "ventas"
    __table_args__ = (
        CheckConstraint(
            "estado IN ('CONFIRMADA','ANULADA','DEVUELTA_PARCIAL','DEVUELTA_TOTAL')",
            name="ck_ventas_estado",
        ),
        CheckConstraint("subtotal >= 0 AND descuento >= 0 AND total >= 0", name="ck_ventas_montos"),
        CheckConstraint("descuento <= subtotal", name="ck_ventas_descuento"),
        CheckConstraint("total = subtotal - descuento", name="ck_ventas_total"),
        CheckConstraint("version > 0", name="ck_ventas_version"),
        CheckConstraint(
            "estado <> 'ANULADA' OR (motivo_anulacion IS NOT NULL "
            "AND btrim(motivo_anulacion) <> '')",
            name="ck_ventas_motivo_anulacion",
        ),
        Index("ux_ventas_codigo", "codigo_venta", unique=True),
        Index("ux_ventas_operacion", "operacion_inventario_id", unique=True),
        Index("ix_ventas_fecha", "fecha", "id"),
        Index("ix_ventas_estado_fecha", "estado", "fecha", "id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    codigo_venta: Mapped[str] = mapped_column(String(64), nullable=False)
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    operacion_inventario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.operaciones_inventario.id"), nullable=False
    )
    subtotal: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    descuento: Mapped[Decimal] = mapped_column(MONTO, nullable=False, default=0)
    total: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    estado: Mapped[str] = mapped_column(String(20), nullable=False, default="CONFIRMADA")
    motivo_anulacion: Mapped[str | None] = mapped_column(Text)
    nombre_negocio_snapshot: Mapped[str] = mapped_column(String(200), nullable=False)
    fecha: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    registrado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)


class DetalleVenta(Base):
    __tablename__ = "detalles_venta"
    __table_args__ = (
        CheckConstraint("cantidad > 0", name="ck_detalles_venta_cantidad"),
        CheckConstraint("precio_unitario > 0", name="ck_detalles_venta_precio"),
        CheckConstraint("descuento_asignado >= 0", name="ck_detalles_venta_descuento"),
        CheckConstraint("subtotal = cantidad * precio_unitario", name="ck_detalles_venta_subtotal"),
        CheckConstraint("descuento_asignado <= subtotal", name="ck_detalles_venta_descuento_max"),
        CheckConstraint("total = subtotal - descuento_asignado", name="ck_detalles_venta_total"),
        UniqueConstraint("venta_id", "producto_id", name="ux_detalles_venta_producto"),
        Index("ix_detalles_venta_producto", "producto_id", "venta_id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    venta_id: Mapped[uuid.UUID] = mapped_column(ForeignKey(f"{ESQUEMA}.ventas.id"), nullable=False)
    producto_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.productos.id"), nullable=False
    )
    nombre_producto: Mapped[str] = mapped_column(String(200), nullable=False)
    codigo_producto_snapshot: Mapped[str] = mapped_column(String(64), nullable=False)
    cantidad: Mapped[int] = mapped_column(Integer, nullable=False)
    precio_unitario: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    subtotal: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    descuento_asignado: Mapped[Decimal] = mapped_column(MONTO, nullable=False, default=0)
    total: Mapped[Decimal] = mapped_column(MONTO, nullable=False)


class Pago(Base):
    __tablename__ = "pagos"
    __table_args__ = (
        CheckConstraint("metodo IN ('EFECTIVO','YAPE','PLIN')", name="ck_pagos_metodo"),
        CheckConstraint("importe > 0", name="ck_pagos_importe"),
        CheckConstraint(
            "(metodo = 'EFECTIVO' AND efectivo_recibido IS NOT NULL "
            "AND efectivo_recibido >= importe AND vuelto = efectivo_recibido - importe) "
            "OR (metodo <> 'EFECTIVO' AND efectivo_recibido IS NULL AND vuelto IS NULL)",
            name="ck_pagos_efectivo",
        ),
        UniqueConstraint("venta_id", "metodo", name="ux_pagos_venta_metodo"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    venta_id: Mapped[uuid.UUID] = mapped_column(ForeignKey(f"{ESQUEMA}.ventas.id"), nullable=False)
    metodo: Mapped[str] = mapped_column(String(10), nullable=False)
    importe: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    efectivo_recibido: Mapped[Decimal | None] = mapped_column(MONTO)
    vuelto: Mapped[Decimal | None] = mapped_column(MONTO)
    fecha: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


class Devolucion(Base):
    __tablename__ = "devoluciones"
    __table_args__ = (
        CheckConstraint("tipo IN ('PARCIAL','TOTAL','ANULACION')", name="ck_devoluciones_tipo"),
        CheckConstraint("btrim(motivo) <> ''", name="ck_devoluciones_motivo"),
        CheckConstraint("importe_total >= 0", name="ck_devoluciones_importe"),
        Index("ix_devoluciones_venta_fecha", "venta_id", "fecha"),
        Index("ux_devoluciones_operacion", "operacion_inventario_id", unique=True),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    venta_id: Mapped[uuid.UUID] = mapped_column(ForeignKey(f"{ESQUEMA}.ventas.id"), nullable=False)
    dispositivo_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.dispositivos.id"), nullable=False
    )
    usuario_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.usuarios.id"), nullable=False
    )
    operacion_inventario_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey(f"{ESQUEMA}.operaciones_inventario.id")
    )
    tipo: Mapped[str] = mapped_column(String(10), nullable=False)
    motivo: Mapped[str] = mapped_column(Text, nullable=False)
    importe_total: Mapped[Decimal] = mapped_column(MONTO, nullable=False, default=0)
    fecha: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    registrado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class DetalleDevolucion(Base):
    __tablename__ = "detalles_devolucion"
    __table_args__ = (
        CheckConstraint("cantidad > 0", name="ck_detalles_devolucion_cantidad"),
        CheckConstraint("importe >= 0", name="ck_detalles_devolucion_importe"),
        UniqueConstraint(
            "devolucion_id",
            "detalle_venta_id",
            "reingresa_stock",
            name="ux_detalles_devolucion",
        ),
        Index("ix_detalles_devolucion_detalle", "detalle_venta_id"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    devolucion_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.devoluciones.id"), nullable=False
    )
    detalle_venta_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.detalles_venta.id"), nullable=False
    )
    cantidad: Mapped[int] = mapped_column(Integer, nullable=False)
    reingresa_stock: Mapped[bool] = mapped_column(nullable=False)
    importe: Mapped[Decimal] = mapped_column(MONTO, nullable=False)


class Reembolso(Base):
    __tablename__ = "reembolsos"
    __table_args__ = (
        CheckConstraint("metodo IN ('EFECTIVO','YAPE','PLIN')", name="ck_reembolsos_metodo"),
        CheckConstraint("importe > 0", name="ck_reembolsos_importe"),
        UniqueConstraint("devolucion_id", "metodo", name="ux_reembolsos_devolucion_metodo"),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    devolucion_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.devoluciones.id"), nullable=False
    )
    metodo: Mapped[str] = mapped_column(String(10), nullable=False)
    importe: Mapped[Decimal] = mapped_column(MONTO, nullable=False)
    fecha: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
