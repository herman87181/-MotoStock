"""Esquema privado y utilidades comunes de los modelos."""

from __future__ import annotations

from app.core.db import Base

ESQUEMA = "motostock"

__all__ = ["Base", "ESQUEMA"]
