"""Servicio de autenticación y sesiones."""

from __future__ import annotations

import secrets
import string
import uuid
from datetime import UTC, datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ErrorMotoStock
from app.core.operaciones import Contexto, registrar_auditoria
from app.core.security import (
    crear_access_token,
    generar_refresh_token,
    hash_password,
    hash_token,
    verificar_password,
)
from app.models.auth import Dispositivo, Sesion, Usuario
from app.models.control import ControlOperativo
from app.models.sync import OperacionSincronizacion
from app.modules.auth.schemas import (
    ControlRespuesta,
    DispositivoRespuesta,
    LoginEntrada,
    SesionRespuesta,
    UsuarioRespuesta,
)

ALFABETO_PREFIJO = string.ascii_uppercase + string.digits


def _ahora() -> datetime:
    return datetime.now(UTC)


def control_respuesta(control: ControlOperativo) -> ControlRespuesta:
    return ControlRespuesta(
        estado=control.estado,
        dispositivo_autorizado_id=control.dispositivo_autorizado_id,
        version_control=control.version_control,
        generacion_servidor=control.generacion_servidor,
        ultimo_cursor=control.ultimo_cursor,
    )


def dispositivo_respuesta(dispositivo: Dispositivo) -> DispositivoRespuesta:
    return DispositivoRespuesta(
        id=dispositivo.id,
        nombre=dispositivo.nombre,
        tipo=dispositivo.tipo,
        activo=dispositivo.activo,
        prefijo_codigo=dispositivo.prefijo_codigo,
        contador_producto=dispositivo.contador_producto,
        contador_venta=dispositivo.contador_venta,
    )


def _nuevo_prefijo(sesion: Session) -> str:
    for _ in range(50):
        prefijo = "".join(secrets.choice(ALFABETO_PREFIJO) for _ in range(4))
        existe = sesion.scalar(select(Dispositivo.id).where(Dispositivo.prefijo_codigo == prefijo))
        if existe is None:
            return prefijo
    raise ErrorMotoStock("PREFIJO_NO_DISPONIBLE", "No se pudo reservar prefijo.", status_code=503)


def _crear_sesion(
    sesion: Session, usuario: Usuario, dispositivo: Dispositivo
) -> tuple[Sesion, str]:
    settings = get_settings()
    refresh = generar_refresh_token()
    ahora = _ahora()
    entidad = Sesion(
        usuario_id=usuario.id,
        dispositivo_id=dispositivo.id,
        token_hash=hash_token(refresh),
        familia_id=uuid.uuid4(),
        expiracion=ahora + timedelta(days=settings.refresh_token_dias),
        ultimo_uso=ahora,
    )
    sesion.add(entidad)
    return entidad, refresh


def _respuesta_sesion(
    sesion: Session, usuario: Usuario, dispositivo: Dispositivo, entidad: Sesion
) -> SesionRespuesta:
    control = sesion.get(ControlOperativo, 1)
    assert control is not None
    access, expira_access = crear_access_token(
        usuario_id=str(usuario.id),
        sesion_id=str(entidad.id),
        dispositivo_id=str(dispositivo.id),
    )
    # El refresh plano solo vive en memoria hasta responder; se guarda su hash.
    return SesionRespuesta(
        access_token=access,
        refresh_token="",
        expiracion=expira_access,
        usuario=UsuarioRespuesta(
            id=usuario.id,
            nombre_usuario=usuario.nombre_usuario,
            debe_cambiar_password=usuario.debe_cambiar_password,
        ),
        dispositivo=dispositivo_respuesta(dispositivo),
        control=control_respuesta(control),
    )


def login(sesion: Session, datos: LoginEntrada) -> SesionRespuesta:
    usuario = sesion.scalar(
        select(Usuario).where(func.lower(Usuario.nombre_usuario) == datos.nombre_usuario.lower())
    )
    if (
        usuario is None
        or not usuario.activo
        or not verificar_password(usuario.password_hash, datos.password)
    ):
        raise ErrorMotoStock(
            "CREDENCIALES_INVALIDAS", "Usuario o contraseña incorrectos.", status_code=401
        )

    # Serializa el registro de dispositivos del usuario (fuera de Argon2): dos
    # primeros logins simultáneos no deben chocar en el índice único.
    sesion.execute(
        select(Usuario.id).where(Usuario.id == usuario.id).with_for_update()
    ).scalar_one()

    dispositivo: Dispositivo | None = None
    if datos.dispositivo.id is not None:
        dispositivo = sesion.get(Dispositivo, datos.dispositivo.id)
        if (
            dispositivo is None
            or dispositivo.usuario_id != usuario.id
            or dispositivo.revocado_en is not None
        ):
            raise ErrorMotoStock("DISPOSITIVO_INVALIDO", "Dispositivo no válido.", status_code=404)
    else:
        existente = sesion.scalar(
            select(Dispositivo).where(
                Dispositivo.usuario_id == usuario.id,
                Dispositivo.tipo == datos.dispositivo.tipo,
                Dispositivo.activo.is_(True),
                Dispositivo.revocado_en.is_(None),
            )
        )
        if existente is not None:
            raise ErrorMotoStock(
                "DISPOSITIVO_YA_REGISTRADO",
                "Ya existe una instalación activa de este tipo.",
                status_code=409,
                detalles={"dispositivo_id": str(existente.id)},
            )
        dispositivo = Dispositivo(
            usuario_id=usuario.id,
            nombre=datos.dispositivo.nombre,
            tipo=datos.dispositivo.tipo,
            prefijo_codigo=_nuevo_prefijo(sesion),
        )
        sesion.add(dispositivo)
        sesion.flush()

    dispositivo.nombre = datos.dispositivo.nombre
    dispositivo.ultima_conexion = _ahora()

    control = sesion.execute(
        select(ControlOperativo)
        .where(ControlOperativo.id == 1)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one()
    if control.estado == "UNASSIGNED":
        control.dispositivo_autorizado_id = dispositivo.id
        control.estado = "MOBILE_ACTIVE" if dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
        control.version_control += 1

    entidad, refresh = _crear_sesion(sesion, usuario, dispositivo)
    sesion.flush()
    registrar_auditoria(
        sesion,
        Contexto(sesion=sesion, usuario=usuario, dispositivo=dispositivo, sesion_actual=entidad),
        accion="LOGIN",
        entidad="sesion",
        entidad_id=str(entidad.id),
    )
    respuesta = _respuesta_sesion(sesion, usuario, dispositivo, entidad)
    respuesta.refresh_token = refresh
    sesion.commit()
    return respuesta


def refresh(sesion: Session, token: str) -> SesionRespuesta:
    # Bloqueo de la fila: dos renovaciones simultáneas del mismo token no pueden
    # rotar ambas; la segunda ve el token ya rotado y se trata como reutilización.
    entidad = sesion.scalar(
        select(Sesion)
        .where(Sesion.token_hash == hash_token(token))
        .with_for_update()
        .execution_options(populate_existing=True)
    )
    if entidad is None:
        raise ErrorMotoStock("REFRESH_INVALIDO", "Token de renovación inválido.", status_code=401)
    if entidad.revocado_en is not None and entidad.rotado_en is not None:
        # Reutilización de un token rotado: se revoca toda la familia.
        sesion.query(Sesion).filter(Sesion.familia_id == entidad.familia_id).update(
            {Sesion.revocado_en: _ahora()}
        )
        sesion.commit()
        raise ErrorMotoStock(
            "REFRESH_REUTILIZADO", "Token de renovación reutilizado.", status_code=401
        )
    if entidad.revocado_en is not None or entidad.expiracion <= _ahora():
        raise ErrorMotoStock("REFRESH_INVALIDO", "Token de renovación inválido.", status_code=401)

    usuario = sesion.get(Usuario, entidad.usuario_id)
    dispositivo = sesion.get(Dispositivo, entidad.dispositivo_id)
    if (
        usuario is None
        or not usuario.activo
        or dispositivo is None
        or not dispositivo.activo
        or dispositivo.revocado_en is not None
    ):
        raise ErrorMotoStock("SESION_REVOCADA", "La sesión no está vigente.", status_code=401)

    ahora = _ahora()
    entidad.rotado_en = ahora
    entidad.revocado_en = ahora
    nueva, refresh_plano = _crear_sesion(sesion, usuario, dispositivo)
    nueva.familia_id = entidad.familia_id
    sesion.flush()
    respuesta = _respuesta_sesion(sesion, usuario, dispositivo, nueva)
    respuesta.refresh_token = refresh_plano
    sesion.commit()
    return respuesta


def logout(sesion: Session, contexto: Contexto) -> None:
    pendientes = sesion.scalar(
        select(func.count())
        .select_from(OperacionSincronizacion)
        .where(
            OperacionSincronizacion.dispositivo_id == contexto.dispositivo.id,
            OperacionSincronizacion.estado == "CONFLICTO",
        )
    )
    if pendientes:
        raise ErrorMotoStock(
            "PENDIENTES_SINCRONIZACION",
            "Resuelve los conflictos antes de cerrar sesión.",
            status_code=409,
            detalles={"conflictos": pendientes},
        )
    control = sesion.get(ControlOperativo, 1)
    if (
        control is not None
        and control.dispositivo_autorizado_id == contexto.dispositivo.id
        and control.estado in {"MOBILE_ACTIVE", "DESKTOP_ACTIVE"}
    ):
        raise ErrorMotoStock(
            "CONTROL_ACTIVO",
            "Transfiere el control antes de cerrar sesión.",
            status_code=409,
        )
    contexto.sesion_actual.revocado_en = _ahora()
    registrar_auditoria(
        sesion,
        contexto,
        accion="LOGOUT",
        entidad="sesion",
        entidad_id=str(contexto.sesion_actual.id),
    )
    sesion.commit()


def cambiar_password(sesion: Session, contexto: Contexto, actual: str, nuevo: str) -> None:
    if not verificar_password(contexto.usuario.password_hash, actual):
        raise ErrorMotoStock(
            "PASSWORD_INCORRECTA", "Contraseña actual incorrecta.", status_code=401
        )
    contexto.usuario.password_hash = hash_password(nuevo)
    contexto.usuario.debe_cambiar_password = False
    ahora = _ahora()
    sesion.query(Sesion).filter(Sesion.usuario_id == contexto.usuario.id).update(
        {Sesion.revocado_en: ahora}
    )
    registrar_auditoria(
        sesion,
        contexto,
        accion="CAMBIAR_PASSWORD",
        entidad="usuario",
        entidad_id=str(contexto.usuario.id),
    )
    sesion.commit()
