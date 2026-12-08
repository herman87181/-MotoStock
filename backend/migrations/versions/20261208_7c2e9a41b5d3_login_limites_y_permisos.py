"""límite de intentos de login y permisos sin DELETE

Auditoría de fases 1–4: H-16 (tabla `intentos_login`) y H-17 (el rol runtime no
puede borrar registros comerciales ni recibos; tampoco editar operaciones de
inventario ni devoluciones, que son append-only).

Revision ID: 7c2e9a41b5d3
Revises: 1f4843e4236c
Create Date: 2026-12-08 00:00:00+00:00
"""

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = "7c2e9a41b5d3"
down_revision: str | None = "1f4843e4236c"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

SOLO_INSERCION = ("operaciones_inventario", "devoluciones")


def upgrade() -> None:
    op.create_table(
        "intentos_login",
        sa.Column("clave", sa.String(length=100), nullable=False),
        sa.Column("fallos", sa.Integer(), nullable=False),
        sa.Column("bloqueado_hasta", sa.DateTime(timezone=True), nullable=True),
        sa.Column(
            "actualizado_en",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint("fallos >= 0", name="ck_intentos_login_fallos"),
        sa.PrimaryKeyConstraint("clave"),
        schema="motostock",
    )
    tablas = ", ".join(f"motostock.{t}" for t in SOLO_INSERCION)
    op.execute(
        f"""
        DO $$
        BEGIN
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'motostock_app') THEN
                GRANT SELECT, INSERT, UPDATE ON motostock.intentos_login TO motostock_app;
                REVOKE DELETE ON ALL TABLES IN SCHEMA motostock FROM motostock_app;
                REVOKE UPDATE ON {tablas} FROM motostock_app;
            END IF;
        END $$;
        """
    )


def downgrade() -> None:
    tablas = ", ".join(f"motostock.{t}" for t in SOLO_INSERCION)
    op.execute(
        f"""
        DO $$
        BEGIN
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'motostock_app') THEN
                GRANT UPDATE ON {tablas} TO motostock_app;
                GRANT DELETE ON ALL TABLES IN SCHEMA motostock TO motostock_app;
                REVOKE DELETE ON
                    motostock.auditoria,
                    motostock.movimientos_inventario,
                    motostock.cambios_sincronizacion,
                    motostock.detalles_venta,
                    motostock.pagos,
                    motostock.detalles_devolucion,
                    motostock.reembolsos
                    FROM motostock_app;
            END IF;
        END $$;
        """
    )
    op.drop_table("intentos_login", schema="motostock")
