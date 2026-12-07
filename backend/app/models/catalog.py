"""Catálogo: categorías, productos y códigos de barras."""

from __future__ import annotations

import uuid
from datetime import datetime
from decimal import Decimal

from sqlalchemy import (
    Boolean,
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
    text,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.models.base import ESQUEMA, Base


class Categoria(Base):
    __tablename__ = "categorias"
    __table_args__ = (
        CheckConstraint("btrim(nombre) <> ''", name="ck_categorias_nombre_no_vacio"),
        CheckConstraint("version > 0", name="ck_categorias_version_positiva"),
        Index("ux_categorias_nombre", text("lower(btrim(nombre))"), unique=True),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    nombre: Mapped[str] = mapped_column(String(100), nullable=False)
    descripcion: Mapped[str | None] = mapped_column(Text)
    activo: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )

    productos: Mapped[list[Producto]] = relationship(back_populates="categoria")


class Producto(Base):
    __tablename__ = "productos"
    __table_args__ = (
        CheckConstraint("btrim(nombre) <> ''", name="ck_productos_nombre_no_vacio"),
        CheckConstraint("precio_venta > 0", name="ck_productos_precio_positivo"),
        CheckConstraint("stock_actual >= 0", name="ck_productos_stock_no_negativo"),
        CheckConstraint("stock_minimo IS NULL OR stock_minimo >= 0", name="ck_productos_minimo"),
        CheckConstraint("version > 0", name="ck_productos_version_positiva"),
        CheckConstraint("version_stock > 0", name="ck_productos_version_stock_positiva"),
        Index("ix_productos_categoria_id", "categoria_id"),
        Index("ix_productos_nombre", text("lower(btrim(nombre))")),
        Index("ix_productos_marca", text("lower(btrim(marca))")),
        Index(
            "ix_productos_stock_bajo",
            "stock_actual",
            postgresql_where=text(
                "activo AND stock_minimo IS NOT NULL AND stock_actual <= stock_minimo"
            ),
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    categoria_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.categorias.id"), nullable=False
    )
    codigo_interno: Mapped[str] = mapped_column(String(64), nullable=False, unique=True)
    nombre: Mapped[str] = mapped_column(String(200), nullable=False)
    marca: Mapped[str | None] = mapped_column(String(100))
    numero_parte: Mapped[str | None] = mapped_column(String(100))
    descripcion: Mapped[str | None] = mapped_column(Text)
    precio_venta: Mapped[Decimal] = mapped_column(Numeric(12, 2), nullable=False)
    stock_actual: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    stock_minimo: Mapped[int | None] = mapped_column(Integer)
    activo: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    version_stock: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )

    categoria: Mapped[Categoria] = relationship(back_populates="productos")
    codigos: Mapped[list[CodigoBarras]] = relationship(back_populates="producto")


class CodigoBarras(Base):
    __tablename__ = "codigos_barras"
    __table_args__ = (
        CheckConstraint("tipo IN ('FABRICA', 'INTERNO')", name="ck_codigos_tipo"),
        CheckConstraint("btrim(codigo) <> ''", name="ck_codigos_codigo_no_vacio"),
        CheckConstraint("version > 0", name="ck_codigos_version_positiva"),
        UniqueConstraint("codigo", name="ux_codigos_codigo"),
        Index("ix_codigos_producto_id", "producto_id"),
        Index(
            "ux_codigos_interno_por_producto",
            "producto_id",
            unique=True,
            postgresql_where="tipo = 'INTERNO'",
        ),
        {"schema": ESQUEMA},
    )

    id: Mapped[uuid.UUID] = mapped_column(Uuid, primary_key=True, default=uuid.uuid4)
    producto_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey(f"{ESQUEMA}.productos.id"), nullable=False
    )
    codigo: Mapped[str] = mapped_column(String(128), nullable=False)
    tipo: Mapped[str] = mapped_column(String(10), nullable=False)
    formato: Mapped[str] = mapped_column(String(20), nullable=False)
    activo: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)
    version: Mapped[int] = mapped_column(Integer, nullable=False, default=1)
    creado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    actualizado_en: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), onupdate=func.now()
    )

    producto: Mapped[Producto] = relationship(back_populates="codigos")
