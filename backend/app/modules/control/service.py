"""Dispositivos, vinculación QR y transferencia segura de autoridad."""

from __future__ import annotations

import secrets
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.errors import ErrorMotoStock
from app.core.operaciones import (
    Contexto,
    bloquear_control,
    epoca_origen_drenaje,
    registrar_auditoria,
    validar_generacion,
)
from app.core.security import hash_token
from app.models.auth import Dispositivo, Sesion
from app.models.control import (
    ControlOperativo,
    SesionEscaner,
    TokenVinculacion,
    Vinculacion,
)
from app.models.sync import OperacionSincronizacion
from app.modules.control.schemas import (
    ControlActivate,
    ControlActivateInicial,
    ControlCancel,
    ControlRelease,
    ControlRequest,
    ControlStatusRespuesta,
    TransferenciaInfo,
    VinculacionRespuesta,
)
from app.realtime.notificaciones import encolar, encolar_control, encolar_revocacion


def _ahora() -> datetime:
    return datetime.now(UTC)


def serializar_control(control: ControlOperativo) -> dict[str, Any]:
    transferencia = None
    if control.transferencia_id is not None:
        transferencia = TransferenciaInfo(
            transferencia_id=control.transferencia_id,
            origen_id=control.origen_id,
            destino_id=control.destino_id,
            etapa=control.etapa,
            cursor_requerido=control.cursor_requerido,
            secuencia_liberada=control.secuencia_liberada,
        )
    return ControlStatusRespuesta(
        estado=control.estado,
        dispositivo_autorizado_id=control.dispositivo_autorizado_id,
        version_control=control.version_control,
        generacion_servidor=control.generacion_servidor,
        ultimo_cursor=control.ultimo_cursor,
        transferencia=transferencia,
    ).model_dump()


def listar_dispositivos(sesion: Session, contexto: Contexto) -> list[dict[str, Any]]:
    filas = sesion.scalars(
        select(Dispositivo)
        .where(Dispositivo.usuario_id == contexto.usuario.id)
        .order_by(Dispositivo.creado_en, Dispositivo.id)
    ).all()
    ahora = _ahora()
    items: list[dict[str, Any]] = []
    for dispositivo in filas:
        conectado = dispositivo.ultima_conexion is not None and (
            ahora - dispositivo.ultima_conexion
        ) < timedelta(seconds=90)
        items.append(
            {
                "id": dispositivo.id,
                "nombre": dispositivo.nombre,
                "tipo": dispositivo.tipo,
                "activo": dispositivo.activo,
                "ultima_conexion": dispositivo.ultima_conexion,
                "estado_conexion": ("EN_LINEA" if conectado else "DESCONOCIDO"),
            }
        )
    return items


def crear_token_vinculacion(sesion: Session, contexto: Contexto) -> tuple[uuid.UUID, str, datetime]:
    if contexto.dispositivo.tipo != "DESKTOP":
        raise ErrorMotoStock("SOLO_DESKTOP", "Solo una PC puede generar el token.", status_code=403)
    token = secrets.token_urlsafe(48)
    expiracion = _ahora() + timedelta(minutes=5)
    entidad = TokenVinculacion(
        desktop_id=contexto.dispositivo.id,
        usuario_id=contexto.usuario.id,
        token_hash=hash_token(token),
        expiracion=expiracion,
    )
    sesion.add(entidad)
    sesion.commit()
    return entidad.id, token, expiracion


def confirmar_vinculacion(sesion: Session, contexto: Contexto, token: str) -> dict[str, Any]:
    if contexto.dispositivo.tipo != "MOBILE":
        raise ErrorMotoStock(
            "SOLO_MOVIL", "Solo el móvil confirma la vinculación.", status_code=403
        )
    # FOR UPDATE: dos confirmaciones simultáneas del mismo código se serializan y la
    # segunda ve el token usado (409) en vez de chocar con el índice único (500).
    entidad = sesion.scalar(
        select(TokenVinculacion)
        .where(TokenVinculacion.token_hash == hash_token(token))
        .with_for_update()
    )
    if entidad is None or entidad.utilizado_en is not None or entidad.expiracion <= _ahora():
        raise ErrorMotoStock(
            "TOKEN_VINCULACION_INVALIDO", "Token inválido o vencido.", status_code=409
        )
    if entidad.usuario_id != contexto.usuario.id:
        raise ErrorMotoStock(
            "TOKEN_VINCULACION_INVALIDO", "Token inválido o vencido.", status_code=409
        )
    desktop = sesion.get(Dispositivo, entidad.desktop_id)
    if desktop is None or not desktop.activo or desktop.revocado_en is not None:
        raise ErrorMotoStock("DESKTOP_INVALIDO", "La PC ya no está disponible.", status_code=409)
    activa = sesion.scalar(select(Vinculacion).where(Vinculacion.revocado_en.is_(None)))
    if activa is not None:
        raise ErrorMotoStock(
            "VINCULACION_EXISTENTE",
            "Ya existe una vinculación activa; revócala primero.",
            status_code=409,
            detalles={"vinculacion_id": str(activa.id)},
        )
    vinculacion = Vinculacion(movil_id=contexto.dispositivo.id, desktop_id=desktop.id)
    entidad.utilizado_en = _ahora()
    sesion.add(vinculacion)
    sesion.flush()
    registrar_auditoria(
        sesion,
        contexto,
        accion="CONFIRMAR_VINCULACION",
        entidad="vinculacion",
        entidad_id=str(vinculacion.id),
    )
    sesion.commit()
    return serializar_vinculacion(vinculacion)


def serializar_vinculacion(vinculacion: Vinculacion) -> dict[str, Any]:
    return VinculacionRespuesta(
        id=vinculacion.id,
        movil_id=vinculacion.movil_id,
        desktop_id=vinculacion.desktop_id,
        fecha=vinculacion.fecha,
        revocado_en=vinculacion.revocado_en,
    ).model_dump()


def obtener_vinculacion(sesion: Session, contexto: Contexto) -> dict[str, Any] | None:
    vinculacion = sesion.scalar(
        select(Vinculacion).where(
            Vinculacion.revocado_en.is_(None),
            (
                (Vinculacion.movil_id == contexto.dispositivo.id)
                | (Vinculacion.desktop_id == contexto.dispositivo.id)
            ),
        )
    )
    return serializar_vinculacion(vinculacion) if vinculacion is not None else None


def _cerrar_sesiones_escaner(sesion: Session, vinculacion_id: uuid.UUID) -> None:
    sesiones = sesion.scalars(
        select(SesionEscaner).where(
            SesionEscaner.vinculacion_id == vinculacion_id,
            SesionEscaner.estado != "CERRADA",
        )
    ).all()
    for sesion_escaner in sesiones:
        sesion_escaner.estado = "CERRADA"
        sesion_escaner.finalizado_en = _ahora()
        encolar(sesion, "scanner.stopped", {"motivo": "VINCULO_REVOCADO"}, sesion_escaner.id)


def revocar_vinculacion(
    sesion: Session, contexto: Contexto, vinculacion_id: uuid.UUID, motivo: str
) -> dict[str, Any]:
    vinculacion = sesion.get(Vinculacion, vinculacion_id)
    if vinculacion is None or vinculacion.revocado_en is not None:
        raise ErrorMotoStock("VINCULACION_NO_EXISTE", "Vinculación no encontrada.", status_code=404)
    if contexto.dispositivo.id not in {vinculacion.movil_id, vinculacion.desktop_id}:
        raise ErrorMotoStock(
            "SIN_ACCESO", "La vinculación no pertenece a este dispositivo.", status_code=403
        )
    vinculacion.revocado_en = _ahora()
    _cerrar_sesiones_escaner(sesion, vinculacion.id)
    registrar_auditoria(
        sesion,
        contexto,
        accion="REVOCAR_VINCULACION",
        entidad="vinculacion",
        entidad_id=str(vinculacion.id),
        motivo=motivo,
    )
    sesion.commit()
    return serializar_vinculacion(vinculacion)


def revocar_dispositivo(
    sesion: Session, contexto: Contexto, dispositivo_id: uuid.UUID, motivo: str
) -> dict[str, Any]:
    dispositivo = sesion.get(Dispositivo, dispositivo_id)
    if dispositivo is None or dispositivo.usuario_id != contexto.usuario.id:
        raise ErrorMotoStock("DISPOSITIVO_NO_EXISTE", "Dispositivo no encontrado.", status_code=404)
    if dispositivo.revocado_en is not None:
        return {
            "id": dispositivo.id,
            "activo": dispositivo.activo,
            "revocado_en": dispositivo.revocado_en,
        }
    control = bloquear_control(sesion)
    if control.dispositivo_autorizado_id == dispositivo.id and control.estado in {
        "MOBILE_ACTIVE",
        "DESKTOP_ACTIVE",
        "TRANSFERRING",
    }:
        raise ErrorMotoStock(
            "DISPOSITIVO_CON_AUTORIDAD",
            "Transfiere el control antes de revocar este dispositivo.",
            status_code=409,
        )
    ahora = _ahora()
    dispositivo.activo = False
    dispositivo.revocado_en = ahora
    encolar_revocacion(sesion, dispositivo_id=dispositivo.id)
    sesion.query(Sesion).filter(Sesion.dispositivo_id == dispositivo.id).update(
        {Sesion.revocado_en: ahora}
    )
    registrar_auditoria(
        sesion,
        contexto,
        accion="REVOCAR_DISPOSITIVO",
        entidad="dispositivo",
        entidad_id=str(dispositivo.id),
        motivo=motivo,
    )
    sesion.commit()
    return {
        "id": dispositivo.id,
        "activo": dispositivo.activo,
        "revocado_en": dispositivo.revocado_en,
    }


def _validar_version(control: ControlOperativo, version: int) -> None:
    if control.version_control != version:
        raise ErrorMotoStock(
            "CONTROL_VERSION_OBSOLETA",
            "La versión de control no es la vigente.",
            status_code=409,
            detalles={"version_control": control.version_control},
        )


def solicitar_transferencia(contexto: Contexto, datos: ControlRequest) -> dict[str, Any]:
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    if control.transferencia_id == datos.transferencia_id:
        return serializar_control(control)
    if control.estado == "UNASSIGNED":
        raise ErrorMotoStock("SIN_AUTORIDAD", "No hay autoridad que transferir.", status_code=409)
    if control.estado == "TRANSFERRING":
        raise ErrorMotoStock(
            "TRANSFERENCIA_EN_CURSO",
            "Ya hay una transferencia en curso.",
            status_code=409,
            detalles={"transferencia_id": str(control.transferencia_id)},
        )
    validar_generacion(control, datos.generacion_servidor)
    _validar_version(control, datos.version_esperada)
    destino = sesion.get(Dispositivo, datos.destino_id)
    if destino is None or not destino.activo or destino.revocado_en is not None:
        raise ErrorMotoStock(
            "DESTINO_INVALIDO", "El dispositivo destino no está disponible.", status_code=404
        )
    origen = sesion.get(Dispositivo, control.dispositivo_autorizado_id or uuid.uuid4())
    if origen is None:
        raise ErrorMotoStock(
            "CONTROL_INCONSISTENTE", "Control sin dispositivo autorizado.", status_code=503
        )
    if datos.destino_id == origen.id:
        raise ErrorMotoStock(
            "DESTINO_INVALIDO", "El destino ya tiene la autoridad.", status_code=409
        )
    if contexto.dispositivo.id not in {origen.id, destino.id}:
        raise ErrorMotoStock(
            "SIN_ACCESO", "El dispositivo no participa en la transferencia.", status_code=403
        )
    if origen.tipo == "MOBILE":
        if destino.tipo != "DESKTOP":
            raise ErrorMotoStock(
                "TRANSFERENCIA_INVALIDA",
                "La autoridad móvil solo puede transferirse a una PC.",
                status_code=409,
            )
        etapa = "DRENANDO_MOVIL"
    else:
        if destino.tipo != "MOBILE":
            raise ErrorMotoStock(
                "TRANSFERENCIA_INVALIDA",
                "La autoridad de PC solo puede transferirse a un móvil.",
                status_code=409,
            )
        etapa = "PREPARANDO_DESTINO"
    control.estado = "TRANSFERRING"
    control.transferencia_id = datos.transferencia_id
    control.origen_id = origen.id
    control.destino_id = destino.id
    control.etapa = etapa
    control.cursor_requerido = control.ultimo_cursor
    control.secuencia_liberada = None
    control.version_control += 1
    registrar_auditoria(
        sesion,
        contexto,
        accion="SOLICITAR_TRANSFERENCIA",
        entidad="control",
        entidad_id=str(control.transferencia_id),
        valor_nuevo=serializar_control(control),
    )
    encolar(
        sesion,
        "control.transfer_requested",
        {
            "transferencia_id": str(control.transferencia_id),
            "destino_id": str(destino.id),
            "version_control": control.version_control,
        },
    )
    respuesta = serializar_control(control)
    encolar_control(sesion, control)
    sesion.commit()
    return respuesta


def _verificar_drenaje_completo(
    sesion: Session,
    control: ControlOperativo,
    dispositivo_id: uuid.UUID,
    secuencia_final: int | None,
) -> None:
    """docs/07 Móvil→PC paso 3: todas las secuencias 1..final de la época con recibo.

    No basta `sin_pendientes` del cliente (docs/05). Se cuentan solo recibos PROCESADA
    (incluye conflictos ya resueltos) de la época que el móvil drena.
    """
    if secuencia_final is None:
        raise ErrorMotoStock(
            "SECUENCIA_FINAL_REQUERIDA",
            "El móvil debe declarar la secuencia final de su época.",
            status_code=422,
        )
    epoca = epoca_origen_drenaje(control)
    filtro = (
        OperacionSincronizacion.dispositivo_id == dispositivo_id,
        OperacionSincronizacion.version_control == epoca,
        OperacionSincronizacion.secuencia_local.is_not(None),
    )
    maxima = int(
        sesion.scalar(select(func.max(OperacionSincronizacion.secuencia_local)).where(*filtro)) or 0
    )
    procesadas = int(
        sesion.scalar(
            select(func.count())
            .select_from(OperacionSincronizacion)
            .where(
                *filtro,
                OperacionSincronizacion.estado == "PROCESADA",
                OperacionSincronizacion.secuencia_local <= secuencia_final,
            )
        )
        or 0
    )
    if procesadas != secuencia_final or maxima != secuencia_final:
        raise ErrorMotoStock(
            "SECUENCIA_INCOMPLETA",
            "Los recibos del servidor no cubren la secuencia final declarada.",
            status_code=409,
            detalles={
                "epoca": epoca,
                "secuencia_declarada": secuencia_final,
                "secuencia_maxima_servidor": maxima,
                "procesadas": procesadas,
            },
        )


def liberar_transferencia(contexto: Contexto, datos: ControlRelease) -> dict[str, Any]:
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    if control.transferencia_id != datos.transferencia_id:
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_EXISTE", "Transferencia no encontrada.", status_code=404
        )
    if (
        control.estado == "TRANSFERRING"
        and control.dispositivo_autorizado_id == contexto.dispositivo.id
        and control.etapa in {"ORIGEN_LIBERADO", "COMPLETADA"}
    ):
        return serializar_control(control)
    if control.estado != "TRANSFERRING":
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_ACTIVA", "La transferencia no está en curso.", status_code=409
        )
    if control.origen_id != contexto.dispositivo.id:
        raise ErrorMotoStock("SIN_ACCESO", "Solo el dispositivo origen libera.", status_code=403)
    validar_generacion(control, datos.generacion_servidor)
    _validar_version(control, datos.version_control)
    if not datos.sin_pendientes:
        raise ErrorMotoStock(
            "PENDIENTES_LOCALES",
            "El origen declara operaciones pendientes.",
            status_code=409,
        )
    conflictos = sesion.scalar(
        select(OperacionSincronizacion.id)
        .where(
            OperacionSincronizacion.dispositivo_id == contexto.dispositivo.id,
            OperacionSincronizacion.estado == "CONFLICTO",
        )
        .limit(1)
    )
    if conflictos is not None:
        raise ErrorMotoStock(
            "CONFLICTOS_ABIERTOS",
            "Hay conflictos sin resolver; no se puede liberar.",
            status_code=409,
        )
    if contexto.dispositivo.tipo == "MOBILE":
        _verificar_drenaje_completo(sesion, control, contexto.dispositivo.id, datos.secuencia_final)
    control.etapa = "ORIGEN_LIBERADO"
    control.secuencia_liberada = datos.secuencia_final
    registrar_auditoria(
        sesion,
        contexto,
        accion="LIBERAR_TRANSFERENCIA",
        entidad="control",
        entidad_id=str(control.transferencia_id),
        valor_nuevo=serializar_control(control),
    )
    respuesta = serializar_control(control)
    encolar_control(sesion, control)
    sesion.commit()
    return respuesta


def activar_transferencia(contexto: Contexto, datos: ControlActivate) -> dict[str, Any]:
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    if control.transferencia_id != datos.transferencia_id:
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_EXISTE", "Transferencia no encontrada.", status_code=404
        )
    if (
        control.dispositivo_autorizado_id == contexto.dispositivo.id
        and control.etapa == "COMPLETADA"
    ):
        return serializar_control(control)
    if control.estado != "TRANSFERRING":
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_ACTIVA", "La transferencia no está en curso.", status_code=409
        )
    if control.destino_id != contexto.dispositivo.id:
        raise ErrorMotoStock("SIN_ACCESO", "Solo el dispositivo destino activa.", status_code=403)
    validar_generacion(control, datos.generacion_servidor)
    _validar_version(control, datos.version_control)
    origen = sesion.get(Dispositivo, control.origen_id or uuid.uuid4())
    if origen is not None and origen.tipo == "MOBILE":
        if control.etapa != "ORIGEN_LIBERADO":
            raise ErrorMotoStock(
                "ORIGEN_NO_LIBERADO",
                "El móvil aún no liberó la autoridad.",
                status_code=409,
            )
    elif datos.cursor_aplicado < (control.cursor_requerido or 0):
        raise ErrorMotoStock(
            "CURSOR_INSUFICIENTE",
            "El destino debe aplicar los cambios requeridos.",
            status_code=409,
            detalles={"cursor_requerido": control.cursor_requerido},
        )
    control.dispositivo_autorizado_id = contexto.dispositivo.id
    control.estado = "MOBILE_ACTIVE" if contexto.dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
    control.etapa = "COMPLETADA"
    control.version_control += 1
    vinculacion = sesion.scalar(select(Vinculacion).where(Vinculacion.revocado_en.is_(None)))
    if vinculacion is not None:
        _cerrar_sesiones_escaner(sesion, vinculacion.id)
    registrar_auditoria(
        sesion,
        contexto,
        accion="ACTIVAR_TRANSFERENCIA",
        entidad="control",
        entidad_id=str(control.transferencia_id),
        valor_nuevo=serializar_control(control),
    )
    respuesta = serializar_control(control)
    encolar_control(sesion, control)
    sesion.commit()
    return respuesta


def activar_inicial(contexto: Contexto, datos: ControlActivateInicial) -> dict[str, Any]:
    """ADR-0006: primera autoridad, explícita y solo con el control sin asignar.

    El móvil debe haber aplicado el bootstrap (cursor ≥ cursor central); sin autoridad
    nadie escribe, así que el cursor central no avanza entre su bootstrap y esta
    llamada. Repetirla tras perder la respuesta devuelve el mismo estado.
    """
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    if control.estado != "UNASSIGNED":
        if (
            control.dispositivo_autorizado_id == contexto.dispositivo.id
            and control.transferencia_id is None
            and control.version_control == datos.version_control + 1
        ):
            return serializar_control(control)
        raise ErrorMotoStock(
            "CONTROL_YA_ASIGNADO",
            "El control ya está asignado; usa una transferencia.",
            status_code=409,
            detalles={"estado": control.estado},
        )
    validar_generacion(control, datos.generacion_servidor)
    _validar_version(control, datos.version_control)
    if contexto.dispositivo.tipo == "MOBILE" and datos.cursor_aplicado < control.ultimo_cursor:
        raise ErrorMotoStock(
            "CURSOR_INSUFICIENTE",
            "Aplica el bootstrap completo antes de activar el control.",
            status_code=409,
            detalles={"cursor_requerido": control.ultimo_cursor},
        )
    control.dispositivo_autorizado_id = contexto.dispositivo.id
    control.estado = "MOBILE_ACTIVE" if contexto.dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
    control.version_control += 1
    registrar_auditoria(
        sesion,
        contexto,
        accion="ACTIVAR_CONTROL_INICIAL",
        entidad="control",
        entidad_id="1",
        valor_nuevo=serializar_control(control),
    )
    respuesta = serializar_control(control)
    encolar_control(sesion, control)
    sesion.commit()
    return respuesta


def cancelar_transferencia(contexto: Contexto, datos: ControlCancel) -> dict[str, Any]:
    """ADR-0003 B: solo en etapas donde el origen no puede tener escrituras perdidas.

    - PC→móvil en PREPARANDO_DESTINO: cancela la PC origen (no opera offline).
    - Móvil→PC en DRENANDO_MOVIL: cancela el móvil origen, que descongela su cola.
    En ambos casos la autoridad vuelve al origen con una época nueva, de modo que un
    `activate` tardío del destino falla. ORIGEN_LIBERADO no se cancela por API.
    """
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    if control.transferencia_id != datos.transferencia_id:
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_EXISTE", "Transferencia no encontrada.", status_code=404
        )
    if (
        control.etapa == "CANCELADA"
        and control.dispositivo_autorizado_id == contexto.dispositivo.id
    ):
        return serializar_control(control)
    if control.estado != "TRANSFERRING":
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_ACTIVA", "La transferencia no está en curso.", status_code=409
        )
    if control.origen_id != contexto.dispositivo.id:
        raise ErrorMotoStock("SIN_ACCESO", "Solo el dispositivo origen cancela.", status_code=403)
    validar_generacion(control, datos.generacion_servidor)
    _validar_version(control, datos.version_control)
    seguras = {"PREPARANDO_DESTINO", "DRENANDO_MOVIL"}
    if control.etapa not in seguras:
        raise ErrorMotoStock(
            "CANCELACION_NO_SEGURA",
            "El origen ya liberó la autoridad; completa la activación en el destino.",
            status_code=409,
            detalles={"etapa": control.etapa},
        )
    anterior = serializar_control(control)
    control.estado = "MOBILE_ACTIVE" if contexto.dispositivo.tipo == "MOBILE" else "DESKTOP_ACTIVE"
    control.dispositivo_autorizado_id = contexto.dispositivo.id
    control.etapa = "CANCELADA"
    control.version_control += 1
    registrar_auditoria(
        sesion,
        contexto,
        accion="CANCELAR_TRANSFERENCIA",
        entidad="control",
        entidad_id=str(control.transferencia_id),
        valor_anterior=anterior,
        valor_nuevo=serializar_control(control),
        motivo=datos.motivo,
    )
    respuesta = serializar_control(control)
    encolar_control(sesion, control)
    sesion.commit()
    return respuesta


def estado_control(sesion: Session) -> dict[str, Any]:
    control = sesion.get(ControlOperativo, 1)
    if control is None:
        raise ErrorMotoStock("CONTROL_NO_INICIALIZADO", "Falta control operativo.", status_code=503)
    return serializar_control(control)


def obtener_transferencia(sesion: Session, transferencia_id: uuid.UUID) -> dict[str, Any]:
    control = sesion.get(ControlOperativo, 1)
    if control is None or control.transferencia_id != transferencia_id:
        raise ErrorMotoStock(
            "TRANSFERENCIA_NO_EXISTE",
            "Solo se conserva la transferencia actual.",
            status_code=404,
        )
    return serializar_control(control)
