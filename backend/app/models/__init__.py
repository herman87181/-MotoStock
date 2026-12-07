"""Modelos de las 25 tablas de dominio/técnicas."""

from app.models.audit import Auditoria, ConfiguracionNegocio
from app.models.auth import Dispositivo, Sesion, Usuario
from app.models.catalog import Categoria, CodigoBarras, Producto
from app.models.control import (
    ControlOperativo,
    EventoEscaner,
    SesionEscaner,
    TokenVinculacion,
    Vinculacion,
)
from app.models.inventory import (
    ConteoInventario,
    DetalleConteo,
    MovimientoInventario,
    OperacionInventario,
)
from app.models.sales import (
    DetalleDevolucion,
    DetalleVenta,
    Devolucion,
    Pago,
    Reembolso,
    Venta,
)
from app.models.sync import CambioSincronizacion, OperacionSincronizacion

__all__ = [
    "Auditoria",
    "CambioSincronizacion",
    "Categoria",
    "CodigoBarras",
    "ConfiguracionNegocio",
    "ConteoInventario",
    "ControlOperativo",
    "DetalleConteo",
    "DetalleDevolucion",
    "DetalleVenta",
    "Devolucion",
    "Dispositivo",
    "EventoEscaner",
    "MovimientoInventario",
    "OperacionInventario",
    "OperacionSincronizacion",
    "Pago",
    "Producto",
    "Reembolso",
    "Sesion",
    "SesionEscaner",
    "TokenVinculacion",
    "Usuario",
    "Venta",
    "Vinculacion",
]
