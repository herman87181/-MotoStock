"""CLI administrativa mínima. No crea contraseñas por defecto."""

from __future__ import annotations

import argparse
import getpass
import os
import sys
import uuid
from datetime import UTC, datetime

from sqlalchemy import func, select

from app.core.db import get_session_factory
from app.core.operaciones import bloquear_control
from app.core.security import hash_password
from app.models.audit import Auditoria, ConfiguracionNegocio
from app.models.auth import Dispositivo, Sesion, Usuario
from app.models.sync import OperacionSincronizacion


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


def _estado_control(control: object) -> dict[str, object]:
    return {
        clave: str(getattr(control, clave))
        for clave in (
            "estado",
            "dispositivo_autorizado_id",
            "version_control",
            "generacion_servidor",
            "transferencia_id",
            "etapa",
        )
    }


def reasignar_control(dispositivo_id: str | None, motivo: str, *, confirmar: bool) -> None:
    """ADR-0003 B: salida administrativa de una transferencia atascada o de un
    dispositivo perdido. Época nueva; la autoridad pasa al dispositivo indicado o queda
    sin asignar. Puede dejar pendientes del móvil sin enviar: exige confirmación."""
    if not motivo.strip():
        raise SystemExit("El motivo es obligatorio")
    with get_session_factory()() as sesion:
        control = bloquear_control(sesion)
        destino: Dispositivo | None = None
        if dispositivo_id is not None:
            destino = sesion.get(Dispositivo, uuid.UUID(dispositivo_id))
            if destino is None or not destino.activo or destino.revocado_en is not None:
                raise SystemExit("Dispositivo destino no disponible")
        conflictos = int(
            sesion.scalar(
                select(func.count())
                .select_from(OperacionSincronizacion)
                .where(OperacionSincronizacion.estado == "CONFLICTO")
            )
            or 0
        )
        anterior = _estado_control(control)
        print(f"Estado actual: {anterior}")
        print(f"Conflictos abiertos: {conflictos}")
        if control.estado in {"MOBILE_ACTIVE", "TRANSFERRING"}:
            print(
                "ADVERTENCIA: un móvil con permiso offline puede tener ventas sin enviar. "
                "Se conservarán en su cola como operaciones de otra época, para "
                "conciliación manual; no se aceptarán automáticamente."
            )
        if not confirmar:
            raise SystemExit("Sin cambios: repite con --confirmar para aplicar.")
        if destino is None:
            control.estado = "UNASSIGNED"
            control.dispositivo_autorizado_id = None
        else:
            control.estado = "MOBILE_ACTIVE" if destino.tipo == "MOBILE" else "DESKTOP_ACTIVE"
            control.dispositivo_autorizado_id = destino.id
        if control.transferencia_id is not None and control.etapa != "COMPLETADA":
            control.etapa = "CANCELADA"
        control.version_control += 1
        sesion.add(
            Auditoria(
                actor_tipo="ADMIN",
                accion="REASIGNAR_CONTROL",
                entidad="control",
                entidad_id="1",
                valor_anterior=anterior,
                valor_nuevo=_estado_control(control),
                motivo=motivo,
                fecha_operacion=datetime.now(UTC),
            )
        )
        sesion.commit()
        print(f"Control reasignado: {_estado_control(control)}")


def nueva_generacion(motivo: str, *, confirmar: bool) -> None:
    """ADR-0004: tras restaurar un backup en una base aislada y validada. Invalida
    épocas y sesiones previas; los clientes rehacen login y bootstrap."""
    if not motivo.strip():
        raise SystemExit("El motivo es obligatorio")
    if not confirmar:
        raise SystemExit("Sin cambios: repite con --confirmar tras validar la restauración.")
    with get_session_factory()() as sesion:
        control = bloquear_control(sesion)
        anterior = _estado_control(control)
        control.generacion_servidor = uuid.uuid4()
        control.version_control += 1
        control.estado = "UNASSIGNED"
        control.dispositivo_autorizado_id = None
        if control.transferencia_id is not None and control.etapa != "COMPLETADA":
            control.etapa = "CANCELADA"
        ahora = datetime.now(UTC)
        sesion.query(Sesion).filter(Sesion.revocado_en.is_(None)).update(
            {Sesion.revocado_en: ahora}
        )
        sesion.add(
            Auditoria(
                actor_tipo="ADMIN",
                accion="NUEVA_GENERACION_SERVIDOR",
                entidad="control",
                entidad_id="1",
                valor_anterior=anterior,
                valor_nuevo=_estado_control(control),
                motivo=motivo,
                fecha_operacion=ahora,
            )
        )
        sesion.commit()
        print(f"Nueva generación: {control.generacion_servidor}; sesiones revocadas.")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="motostock")
    sub = parser.add_subparsers(dest="comando", required=True)

    crear = sub.add_parser("crear-propietario", help="Crea la única cuenta activa")
    crear.add_argument("--usuario", required=True)
    crear.add_argument("--nombre-negocio", default="MotoStock")

    restablecer = sub.add_parser("restablecer-password", help="Reset administrativo")
    restablecer.add_argument("--usuario", required=True)

    reasignar = sub.add_parser(
        "control-reasignar",
        help="Cancela una transferencia atascada o reasigna la autoridad (admin técnico)",
    )
    destino = reasignar.add_mutually_exclusive_group(required=True)
    destino.add_argument("--dispositivo", help="UUID del dispositivo que recibe la autoridad")
    destino.add_argument("--sin-asignar", action="store_true")
    reasignar.add_argument("--motivo", required=True)
    reasignar.add_argument("--confirmar", action="store_true")

    generacion = sub.add_parser(
        "restauracion-nueva-generacion",
        help="Tras restaurar un backup: nueva generación, época y revocación de sesiones",
    )
    generacion.add_argument("--motivo", required=True)
    generacion.add_argument("--confirmar", action="store_true")

    args = parser.parse_args(argv)
    if args.comando == "crear-propietario":
        crear_propietario(args.usuario, args.nombre_negocio)
    elif args.comando == "restablecer-password":
        restablecer_password(args.usuario)
    elif args.comando == "control-reasignar":
        reasignar_control(args.dispositivo, args.motivo, confirmar=args.confirmar)
    elif args.comando == "restauracion-nueva-generacion":
        nueva_generacion(args.motivo, confirmar=args.confirmar)
    return 0


if __name__ == "__main__":
    sys.exit(main())
