"""CLI administrativa mínima. No crea contraseñas por defecto."""

from __future__ import annotations

import argparse
import getpass
import os
import sys
from datetime import UTC, datetime

from sqlalchemy import select

from app.core.db import get_session_factory
from app.core.security import hash_password
from app.models.audit import Auditoria, ConfiguracionNegocio
from app.models.auth import Sesion, Usuario


def _leer_password() -> str:
    desde_env = os.environ.get("MOTOSTOCK_PASSWORD")
    if desde_env:
        return desde_env
    primera = getpass.getpass("Contraseña (mínimo 12 caracteres): ")
    segunda = getpass.getpass("Repetir contraseña: ")
    if primera != segunda:
        raise SystemExit("Las contraseñas no coinciden")
    return primera


def crear_propietario(usuario: str, nombre_negocio: str) -> None:
    password = _leer_password()
    if len(password) < 12:
        raise SystemExit("La contraseña debe tener al menos 12 caracteres")
    with get_session_factory()() as sesion:
        activo = sesion.scalar(select(Usuario).where(Usuario.activo.is_(True)))
        if activo is not None:
            raise SystemExit(f"Ya existe una cuenta activa: {activo.nombre_usuario}")
        entidad = Usuario(
            nombre_usuario=usuario.strip(),
            password_hash=hash_password(password),
            activo=True,
            debe_cambiar_password=False,
        )
        sesion.add(entidad)
        configuracion = sesion.get(ConfiguracionNegocio, 1)
        if configuracion is not None:
            configuracion.nombre_negocio = nombre_negocio
            configuracion.version += 1
        sesion.add(
            Auditoria(
                actor_tipo="SISTEMA",
                accion="CREAR_PROPIETARIO",
                entidad="usuario",
                entidad_id=str(entidad.id),
                fecha_operacion=datetime.now(UTC),
            )
        )
        sesion.commit()
        print(f"Cuenta creada: {entidad.nombre_usuario}")


def restablecer_password(usuario: str) -> None:
    password = _leer_password()
    if len(password) < 12:
        raise SystemExit("La contraseña debe tener al menos 12 caracteres")
    with get_session_factory()() as sesion:
        entidad = sesion.scalar(select(Usuario).where(Usuario.nombre_usuario == usuario))
        if entidad is None:
            raise SystemExit("Usuario no encontrado")
        entidad.password_hash = hash_password(password)
        entidad.debe_cambiar_password = True
        ahora = datetime.now(UTC)
        sesion.query(Sesion).filter(Sesion.usuario_id == entidad.id).update(
            {Sesion.revocado_en: ahora}
        )
        sesion.add(
            Auditoria(
                actor_tipo="ADMIN",
                accion="RESTABLECER_PASSWORD",
                entidad="usuario",
                entidad_id=str(entidad.id),
                fecha_operacion=ahora,
            )
        )
        sesion.commit()
        print("Contraseña restablecida; inicia sesión y cámbiala.")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="motostock")
    sub = parser.add_subparsers(dest="comando", required=True)

    crear = sub.add_parser("crear-propietario", help="Crea la única cuenta activa")
    crear.add_argument("--usuario", required=True)
    crear.add_argument("--nombre-negocio", default="MotoStock")

    restablecer = sub.add_parser("restablecer-password", help="Reset administrativo")
    restablecer.add_argument("--usuario", required=True)

    args = parser.parse_args(argv)
    if args.comando == "crear-propietario":
        crear_propietario(args.usuario, args.nombre_negocio)
    elif args.comando == "restablecer-password":
        restablecer_password(args.usuario)
    return 0


if __name__ == "__main__":
    sys.exit(main())
