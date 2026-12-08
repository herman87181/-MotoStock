"""Entradas, salidas, ajustes, reversiones, kardex y conteos de inventario."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Any

from sqlalchemy import String, cast, func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ErrorMotoStock
from app.core.operaciones import (
    Contexto,
    OperacionComercial,
    registrar_auditoria,
    registrar_cambio,
)
from app.core.paginacion import codificar_cursor, decodificar_cursor, limite_valido
from app.models.catalog import Producto
from app.models.inventory import (
    ConteoInventario,
    DetalleConteo,
    MovimientoInventario,
    OperacionInventario,
)
from app.modules.inventory.schemas import (
    AjusteAlta,
    ConteoAlta,
    ConteoCancelar,
    ConteoConfirmar,
    ConteoDetallePatch,
    EntradaAlta,
    ProductoCantidad,
    RevertirAlta,
    SalidaAlta,
)
from app.modules.products.service import emitir_snapshots_producto

TIPOS_REVERSIBLES = {
    "STOCK_INICIAL",
    "ENTRADA",
    "PERDIDA_DANO",
    "DEVOLUCION_PROVEEDOR",
    "AJUSTE",
}


def _ahora() -> datetime:
    return datetime.now(UTC)


def _serializar_movimiento(movimiento: MovimientoInventario) -> dict[str, Any]:
    return {
        "id": movimiento.id,
        "producto_id": movimiento.producto_id,
        "cantidad": movimiento.cantidad,
        "stock_anterior": movimiento.stock_anterior,
        "stock_resultante": movimiento.stock_resultante,
        "creado_en": movimiento.creado_en,
    }


def serializar_operacion(sesion: Session, operacion: OperacionInventario) -> dict[str, Any]:
    movimientos = sesion.scalars(
        select(MovimientoInventario)
        .where(MovimientoInventario.operacion_id == operacion.id)
        .order_by(MovimientoInventario.creado_en, MovimientoInventario.id)
    ).all()
    return {
        "id": operacion.id,
        "tipo": operacion.tipo,
        "usuario_id": operacion.usuario_id,
        "dispositivo_id": operacion.dispositivo_id,
        "proveedor": operacion.proveedor,
        "motivo": operacion.motivo,
        "operacion_original_id": operacion.operacion_original_id,
        "fecha": operacion.fecha,
        "registrado_en": operacion.registrado_en,
        "movimientos": [_serializar_movimiento(m) for m in movimientos],
    }


def _obtener_producto_bloqueado(sesion: Session, producto_id: uuid.UUID) -> Producto:
    producto = sesion.execute(
        select(Producto)
        .where(Producto.id == producto_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if producto is None:
        raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Producto no encontrado.", status_code=404)
    return producto


def _bloquear_en_orden(sesion: Session, producto_ids: list[uuid.UUID]) -> None:
    """docs/07 paso 3: bloquear productos en orden de UUID antes de modificarlos, para
    que dos transacciones con los mismos productos no se interbloqueen (H-31)."""
    for producto_id in sorted(set(producto_ids), key=str):
        _obtener_producto_bloqueado(sesion, producto_id)


# Espacio de nombres para derivar el ID del ajuste de un conteo (H-25).
NAMESPACE_AJUSTE_CONTEO = uuid.UUID("5d0c3a5e-6f61-4c3c-9a9b-6d6f746f7374")


def _validar_sin_duplicados(productos: list[ProductoCantidad]) -> None:
    vistos: set[uuid.UUID] = set()
    for item in productos:
        if item.producto_id in vistos:
            raise ErrorMotoStock(
                "PRODUCTO_DUPLICADO",
                "Producto repetido en la operación.",
                status_code=409,
                detalles={"producto_id": str(item.producto_id)},
            )
        vistos.add(item.producto_id)


def _crear_operacion(
    contexto: Contexto,
    op: OperacionComercial,
    *,
    operacion_id: uuid.UUID,
    tipo: str,
    proveedor: str | None,
    motivo: str | None,
    fecha: datetime | None,
    movimientos: list[tuple[uuid.UUID, int, int, int]],
    operacion_original_id: uuid.UUID | None = None,
) -> dict[str, Any]:
    """Crea cabecera y movimientos; cada tupla es (producto, cantidad, antes, después)."""
    fecha_operacion = fecha or _ahora()
    operacion = OperacionInventario(
        id=operacion_id,
        dispositivo_id=contexto.dispositivo.id,
        usuario_id=contexto.usuario.id,
        tipo=tipo,
        proveedor=proveedor,
        motivo=motivo,
        operacion_original_id=operacion_original_id,
        fecha=fecha_operacion,
    )
    contexto.sesion.add(operacion)
    contexto.sesion.flush()
    for producto_id, cantidad, antes, despues in movimientos:
        contexto.sesion.add(
            MovimientoInventario(
                operacion_id=operacion.id,
                producto_id=producto_id,
                cantidad=cantidad,
                stock_anterior=antes,
                stock_resultante=despues,
            )
        )
    contexto.sesion.flush()
    resultado = serializar_operacion(contexto.sesion, operacion)
    registrar_auditoria(
        contexto.sesion,
        contexto,
        accion=f"INVENTARIO_{tipo}",
        entidad="operacion_inventario",
        entidad_id=str(operacion.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        contexto.sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="operacion_inventario",
        entidad_id=str(operacion.id),
        tipo_cambio="UPSERT",
        version=1,
        contenido=resultado,
    )
    emitir_snapshots_producto(contexto.sesion, op, (m[0] for m in movimientos))
    return resultado


def registrar_entrada(
    contexto: Contexto, op: OperacionComercial, datos: EntradaAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    _validar_sin_duplicados(datos.productos)
    _bloquear_en_orden(sesion, [item.producto_id for item in datos.productos])
    movimientos: list[tuple[uuid.UUID, int, int, int]] = []
    for item in datos.productos:
        producto = _obtener_producto_bloqueado(sesion, item.producto_id)
        if not producto.activo:
            raise ErrorMotoStock(
                "PRODUCTO_INACTIVO", "No se ingresa stock de un producto inactivo.", status_code=409
            )
        antes = producto.stock_actual
        despues = antes + item.cantidad
        producto.stock_actual = despues
        producto.version_stock += 1
        movimientos.append((producto.id, item.cantidad, antes, despues))
    return _crear_operacion(
        contexto,
        op,
        operacion_id=datos.id,
        tipo="ENTRADA",
        proveedor=datos.proveedor,
        motivo=datos.motivo,
        fecha=datos.fecha,
        movimientos=movimientos,
    )


def registrar_salida(
    contexto: Contexto, op: OperacionComercial, datos: SalidaAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    _validar_sin_duplicados(datos.productos)
    _bloquear_en_orden(sesion, [item.producto_id for item in datos.productos])
    movimientos: list[tuple[uuid.UUID, int, int, int]] = []
    for item in datos.productos:
        producto = _obtener_producto_bloqueado(sesion, item.producto_id)
        antes = producto.stock_actual
        if item.cantidad > antes:
            raise ErrorMotoStock(
                "STOCK_INSUFICIENTE",
                "La salida supera el stock disponible.",
                status_code=409,
                detalles={
                    "producto_id": str(producto.id),
                    "stock_actual": antes,
                    "solicitado": item.cantidad,
                },
            )
        despues = antes - item.cantidad
        producto.stock_actual = despues
        producto.version_stock += 1
        movimientos.append((producto.id, -item.cantidad, antes, despues))
    return _crear_operacion(
        contexto,
        op,
        operacion_id=datos.id,
        tipo=datos.tipo,
        proveedor=None,
        motivo=datos.motivo,
        fecha=datos.fecha,
        movimientos=movimientos,
    )


def registrar_ajuste(
    contexto: Contexto, op: OperacionComercial, datos: AjusteAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    vistos: set[uuid.UUID] = set()
    movimientos: list[tuple[uuid.UUID, int, int, int]] = []
    _bloquear_en_orden(sesion, [item.producto_id for item in datos.productos])
    for item in datos.productos:
        if item.producto_id in vistos:
            raise ErrorMotoStock(
                "PRODUCTO_DUPLICADO", "Producto repetido en el ajuste.", status_code=409
            )
        vistos.add(item.producto_id)
        producto = _obtener_producto_bloqueado(sesion, item.producto_id)
        if producto.version_stock != item.version_stock:
            raise ErrorMotoStock(
                "VERSION_STOCK_OBSOLETA",
                "El stock cambió; recarga antes de ajustar.",
                status_code=409,
                detalles={
                    "producto_id": str(producto.id),
                    "version_stock": producto.version_stock,
                },
            )
        antes = producto.stock_actual
        despues = antes + item.delta
        if despues < 0:
            raise ErrorMotoStock(
                "STOCK_INSUFICIENTE",
                "El ajuste dejaría stock negativo.",
                status_code=409,
                detalles={"producto_id": str(producto.id), "stock_actual": antes},
            )
        producto.stock_actual = despues
        producto.version_stock += 1
        movimientos.append((producto.id, item.delta, antes, despues))
    return _crear_operacion(
        contexto,
        op,
        operacion_id=datos.id,
        tipo="AJUSTE",
        proveedor=None,
        motivo=datos.motivo,
        fecha=datos.fecha,
        movimientos=movimientos,
    )


def revertir_operacion(
    contexto: Contexto, op: OperacionComercial, operacion_id: uuid.UUID, datos: RevertirAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    original = sesion.get(OperacionInventario, operacion_id)
    if original is None:
        raise ErrorMotoStock("OPERACION_NO_EXISTE", "Operación no encontrada.", status_code=404)
    if original.tipo not in TIPOS_REVERSIBLES:
        raise ErrorMotoStock(
            "OPERACION_NO_REVERSIBLE",
            "Solo se revierten operaciones no comerciales.",
            status_code=409,
        )
    existente = sesion.scalar(
        select(OperacionInventario.id).where(
            OperacionInventario.operacion_original_id == original.id
        )
    )
    if existente is not None:
        raise ErrorMotoStock(
            "OPERACION_YA_REVERTIDA", "La operación ya fue revertida.", status_code=409
        )
    movimientos_originales = sesion.scalars(
        select(MovimientoInventario)
        .where(MovimientoInventario.operacion_id == original.id)
        .order_by(MovimientoInventario.creado_en, MovimientoInventario.id)
    ).all()
    movimientos: list[tuple[uuid.UUID, int, int, int]] = []
    _bloquear_en_orden(sesion, [m.producto_id for m in movimientos_originales])
    for movimiento in movimientos_originales:
        producto = _obtener_producto_bloqueado(sesion, movimiento.producto_id)
        antes = producto.stock_actual
        despues = antes - movimiento.cantidad
        if despues < 0:
            raise ErrorMotoStock(
                "STOCK_INSUFICIENTE",
                "La reversión dejaría stock negativo.",
                status_code=409,
                detalles={"producto_id": str(producto.id), "stock_actual": antes},
            )
        producto.stock_actual = despues
        producto.version_stock += 1
        movimientos.append((producto.id, -movimiento.cantidad, antes, despues))
    return _crear_operacion(
        contexto,
        op,
        operacion_id=datos.id_reversa,
        tipo="REVERSA",
        proveedor=None,
        motivo=datos.motivo,
        fecha=_ahora(),
        movimientos=movimientos,
        operacion_original_id=original.id,
    )


def listar_operaciones(
    sesion: Session,
    *,
    tipo: str | None,
    desde: datetime | None,
    hasta: datetime | None,
    producto_id: uuid.UUID | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(OperacionInventario)
    if tipo is not None:
        consulta = consulta.where(OperacionInventario.tipo == tipo)
    if desde is not None:
        consulta = consulta.where(OperacionInventario.fecha >= desde)
    if hasta is not None:
        consulta = consulta.where(OperacionInventario.fecha <= hasta)
    if producto_id is not None:
        consulta = consulta.where(
            OperacionInventario.id.in_(
                select(MovimientoInventario.operacion_id).where(
                    MovimientoInventario.producto_id == producto_id
                )
            )
        )
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                OperacionInventario.fecha > fecha,
                (
                    (OperacionInventario.fecha == fecha)
                    & (cast(OperacionInventario.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        OperacionInventario.fecha, cast(OperacionInventario.id, String)
    ).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"f": ultima.fecha.isoformat(), "id": str(ultima.id)})
    return [serializar_operacion(sesion, o) for o in filas], siguiente


def obtener_operacion(sesion: Session, operacion_id: uuid.UUID) -> dict[str, Any]:
    operacion = sesion.get(OperacionInventario, operacion_id)
    if operacion is None:
        raise ErrorMotoStock("OPERACION_NO_EXISTE", "Operación no encontrada.", status_code=404)
    return serializar_operacion(sesion, operacion)


def kardex(
    sesion: Session,
    producto_id: uuid.UUID,
    *,
    desde: datetime | None,
    hasta: datetime | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    if sesion.get(Producto, producto_id) is None:
        raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Producto no encontrado.", status_code=404)
    consulta = (
        select(MovimientoInventario, OperacionInventario.tipo, OperacionInventario.motivo)
        .join(OperacionInventario, OperacionInventario.id == MovimientoInventario.operacion_id)
        .where(MovimientoInventario.producto_id == producto_id)
    )
    if desde is not None:
        consulta = consulta.where(MovimientoInventario.creado_en >= desde)
    if hasta is not None:
        consulta = consulta.where(MovimientoInventario.creado_en <= hasta)
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                MovimientoInventario.creado_en > fecha,
                (
                    (MovimientoInventario.creado_en == fecha)
                    & (cast(MovimientoInventario.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        MovimientoInventario.creado_en, cast(MovimientoInventario.id, String)
    ).limit(limite + 1)
    filas = list(sesion.execute(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1][0]
        siguiente = codificar_cursor({"f": ultima.creado_en.isoformat(), "id": str(ultima.id)})
    items = [
        {
            "movimiento_id": movimiento.id,
            "operacion_id": movimiento.operacion_id,
            "tipo_operacion": tipo,
            "motivo": motivo,
            "cantidad": movimiento.cantidad,
            "stock_anterior": movimiento.stock_anterior,
            "stock_resultante": movimiento.stock_resultante,
            "creado_en": movimiento.creado_en,
        }
        for movimiento, tipo, motivo in filas
    ]
    return items, siguiente


def listar_inventario(
    sesion: Session,
    *,
    buscar: str | None,
    categoria_id: uuid.UUID | None,
    stock_bajo: bool | None,
    agotado: bool | None,
    activo: bool | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Producto)
    if buscar:
        patron = f"%{buscar.strip()}%"
        consulta = consulta.where(
            or_(Producto.nombre.ilike(patron), Producto.codigo_interno.ilike(patron))
        )
    if categoria_id is not None:
        consulta = consulta.where(Producto.categoria_id == categoria_id)
    if activo is not None:
        consulta = consulta.where(Producto.activo == activo)
    if agotado:
        consulta = consulta.where(Producto.stock_actual == 0)
    if stock_bajo:
        consulta = consulta.where(
            Producto.stock_minimo.is_not(None),
            Producto.stock_actual > 0,
            Producto.stock_actual <= Producto.stock_minimo,
        )
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        nombre = str(datos_cursor["n"])
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                func.lower(func.btrim(Producto.nombre)) > nombre,
                (
                    (func.lower(func.btrim(Producto.nombre)) == nombre)
                    & (cast(Producto.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        func.lower(func.btrim(Producto.nombre)), cast(Producto.id, String)
    ).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"n": ultima.nombre.strip().lower(), "id": str(ultima.id)})
    items = [
        {
            "producto_id": p.id,
            "codigo_interno": p.codigo_interno,
            "nombre": p.nombre,
            "stock_actual": p.stock_actual,
            "stock_minimo": p.stock_minimo,
            "activo": p.activo,
            "version_stock": p.version_stock,
        }
        for p in filas
    ]
    return items, siguiente


def listar_alertas(
    sesion: Session, *, limite: int, cursor: str | None
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Producto).where(
        Producto.activo.is_(True),
        or_(
            Producto.stock_actual == 0,
            (Producto.stock_minimo.is_not(None) & (Producto.stock_actual <= Producto.stock_minimo)),
        ),
    )
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        nombre = str(datos_cursor["n"])
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                func.lower(func.btrim(Producto.nombre)) > nombre,
                (
                    (func.lower(func.btrim(Producto.nombre)) == nombre)
                    & (cast(Producto.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        func.lower(func.btrim(Producto.nombre)), cast(Producto.id, String)
    ).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"n": ultima.nombre.strip().lower(), "id": str(ultima.id)})
    items = [
        {
            "producto_id": p.id,
            "codigo_interno": p.codigo_interno,
            "nombre": p.nombre,
            "stock_actual": p.stock_actual,
            "stock_minimo": p.stock_minimo,
            "activo": p.activo,
            "version_stock": p.version_stock,
        }
        for p in filas
    ]
    return items, siguiente


def crear_conteo(contexto: Contexto, op: OperacionComercial, datos: ConteoAlta) -> dict[str, Any]:
    sesion = contexto.sesion
    if datos.tipo == "PARCIAL" and not datos.producto_ids:
        raise ErrorMotoStock(
            "PRODUCTOS_REQUERIDOS",
            "Un conteo parcial requiere productos.",
            status_code=422,
        )
    if datos.tipo == "GENERAL":
        productos = list(
            sesion.scalars(
                select(Producto).where(Producto.activo.is_(True)).order_by(Producto.id)
            ).all()
        )
    else:
        ids = list(dict.fromkeys(datos.producto_ids))
        productos = list(
            sesion.scalars(select(Producto).where(Producto.id.in_(ids)).order_by(Producto.id)).all()
        )
        if len(productos) != len(ids):
            raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Algún producto no existe.", status_code=404)
    conteo = ConteoInventario(
        id=datos.id,
        dispositivo_id=contexto.dispositivo.id,
        tipo=datos.tipo,
        estado="EN_CURSO",
        version=1,
    )
    sesion.add(conteo)
    sesion.flush()
    for producto in productos:
        sesion.add(
            DetalleConteo(
                conteo_id=conteo.id,
                producto_id=producto.id,
                stock_esperado=producto.stock_actual,
                cantidad_contada=None,
                version_stock=producto.version_stock,
            )
        )
    sesion.flush()
    resultado = serializar_conteo(sesion, conteo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="CREAR_CONTEO",
        entidad="conteo",
        entidad_id=str(conteo.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="conteo",
        entidad_id=str(conteo.id),
        tipo_cambio="UPSERT",
        version=1,
        contenido=resultado,
    )
    return resultado


def serializar_conteo(sesion: Session, conteo: ConteoInventario) -> dict[str, Any]:
    detalles = sesion.scalars(
        select(DetalleConteo)
        .where(DetalleConteo.conteo_id == conteo.id)
        .order_by(DetalleConteo.producto_id)
    ).all()
    return {
        "id": conteo.id,
        "tipo": conteo.tipo,
        "estado": conteo.estado,
        "iniciado_en": conteo.iniciado_en,
        "finalizado_en": conteo.finalizado_en,
        "operacion_ajuste_id": conteo.operacion_ajuste_id,
        "version": conteo.version,
        "detalles": [
            {
                "producto_id": d.producto_id,
                "stock_esperado": d.stock_esperado,
                "cantidad_contada": d.cantidad_contada,
                "version_stock": d.version_stock,
                "observacion": d.observacion,
            }
            for d in detalles
        ],
    }


def _obtener_conteo_bloqueado(sesion: Session, conteo_id: uuid.UUID) -> ConteoInventario:
    conteo = sesion.execute(
        select(ConteoInventario)
        .where(ConteoInventario.id == conteo_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if conteo is None:
        raise ErrorMotoStock("CONTEO_NO_EXISTE", "Conteo no encontrado.", status_code=404)
    return conteo


def editar_detalles(
    contexto: Contexto,
    op: OperacionComercial,
    conteo_id: uuid.UUID,
    datos: ConteoDetallePatch,
) -> dict[str, Any]:
    sesion = contexto.sesion
    conteo = _obtener_conteo_bloqueado(sesion, conteo_id)
    if conteo.estado != "EN_CURSO":
        raise ErrorMotoStock("CONTEO_CERRADO", "El conteo ya no está en curso.", status_code=409)
    if conteo.version != datos.version_esperada:
        raise ErrorMotoStock(
            "VERSION_OBSOLETA",
            "El conteo cambió; recarga antes de editar.",
            status_code=409,
            detalles={"version": conteo.version},
        )
    detalles = {
        d.producto_id: d
        for d in sesion.scalars(
            select(DetalleConteo).where(DetalleConteo.conteo_id == conteo.id)
        ).all()
    }
    _bloquear_en_orden(
        sesion,
        [e.producto_id for e in datos.detalles if e.cantidad_contada is not None],
    )
    for entrada in datos.detalles:
        detalle = detalles.get(entrada.producto_id)
        if detalle is None:
            raise ErrorMotoStock(
                "DETALLE_NO_EXISTE",
                "El producto no pertenece al conteo.",
                status_code=404,
                detalles={"producto_id": str(entrada.producto_id)},
            )
        detalle.cantidad_contada = entrada.cantidad_contada
        detalle.observacion = entrada.observacion
        if entrada.cantidad_contada is not None:
            # Registrar la cuenta fija la base vigente (H-22): si hubo ventas desde que
            # empezó el conteo, el delta se calcula contra el stock del momento de contar.
            # Una venta posterior a esta cuenta vuelve a invalidarla al confirmar.
            producto = _obtener_producto_bloqueado(sesion, detalle.producto_id)
            detalle.stock_esperado = producto.stock_actual
            detalle.version_stock = producto.version_stock
    conteo.version += 1
    sesion.flush()
    resultado = serializar_conteo(sesion, conteo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="EDITAR_CONTEO",
        entidad="conteo",
        entidad_id=str(conteo.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="conteo",
        entidad_id=str(conteo.id),
        tipo_cambio="UPSERT",
        version=conteo.version,
        contenido=resultado,
    )
    return resultado


def confirmar_conteo(
    contexto: Contexto,
    op: OperacionComercial,
    conteo_id: uuid.UUID,
    datos: ConteoConfirmar,
) -> dict[str, Any]:
    sesion = contexto.sesion
    conteo = _obtener_conteo_bloqueado(sesion, conteo_id)
    if conteo.estado != "EN_CURSO":
        raise ErrorMotoStock("CONTEO_CERRADO", "El conteo ya no está en curso.", status_code=409)
    if conteo.version != datos.version_esperada:
        raise ErrorMotoStock(
            "VERSION_OBSOLETA",
            "El conteo cambió; recarga antes de confirmar.",
            status_code=409,
            detalles={"version": conteo.version},
        )
    detalles = list(
        sesion.scalars(select(DetalleConteo).where(DetalleConteo.conteo_id == conteo.id)).all()
    )
    movimientos: list[tuple[uuid.UUID, int, int, int]] = []
    for detalle in detalles:
        if detalle.cantidad_contada is None:
            if datos.aceptar_no_contados:
                continue
            raise ErrorMotoStock(
                "PRODUCTOS_NO_CONTADOS",
                "Hay productos sin contar; confirma que deseas omitirlos.",
                status_code=409,
                detalles={"producto_id": str(detalle.producto_id)},
            )
    _bloquear_en_orden(sesion, [d.producto_id for d in detalles if d.cantidad_contada is not None])
    for detalle in detalles:
        if detalle.cantidad_contada is None:
            continue
        producto = _obtener_producto_bloqueado(sesion, detalle.producto_id)
        if producto.version_stock != detalle.version_stock:
            raise ErrorMotoStock(
                "VERSION_STOCK_OBSOLETA",
                "El stock cambió después de contar este producto; vuelve a contarlo.",
                status_code=409,
                detalles={
                    "producto_id": str(producto.id),
                    "version_stock": producto.version_stock,
                },
            )
        delta = detalle.cantidad_contada - detalle.stock_esperado
        if delta == 0:
            continue
        antes = producto.stock_actual
        despues = antes + delta
        if despues < 0:
            raise ErrorMotoStock(
                "STOCK_INSUFICIENTE",
                "El conteo dejaría stock negativo.",
                status_code=409,
                detalles={"producto_id": str(producto.id)},
            )
        producto.stock_actual = despues
        producto.version_stock += 1
        movimientos.append((producto.id, delta, antes, despues))
    operacion_ajuste_id: uuid.UUID | None = None
    if movimientos:
        resultado_operacion = _crear_operacion(
            contexto,
            op,
            # Determinista: un reintento o una reconciliación del mismo conteo produce
            # el mismo ID de ajuste (RN-66/67, H-25).
            operacion_id=uuid.uuid5(NAMESPACE_AJUSTE_CONTEO, str(conteo.id)),
            tipo="AJUSTE",
            proveedor=None,
            motivo=datos.motivo,
            fecha=_ahora(),
            movimientos=movimientos,
        )
        operacion_ajuste_id = resultado_operacion["id"]
    conteo.estado = "CONFIRMADO"
    conteo.finalizado_en = _ahora()
    conteo.operacion_ajuste_id = operacion_ajuste_id
    conteo.version += 1
    sesion.flush()
    resultado = serializar_conteo(sesion, conteo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="CONFIRMAR_CONTEO",
        entidad="conteo",
        entidad_id=str(conteo.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="conteo",
        entidad_id=str(conteo.id),
        tipo_cambio="UPSERT",
        version=conteo.version,
        contenido=resultado,
    )
    return resultado


def cancelar_conteo(
    contexto: Contexto,
    op: OperacionComercial,
    conteo_id: uuid.UUID,
    datos: ConteoCancelar,
) -> dict[str, Any]:
    sesion = contexto.sesion
    conteo = _obtener_conteo_bloqueado(sesion, conteo_id)
    if conteo.estado != "EN_CURSO":
        raise ErrorMotoStock("CONTEO_CERRADO", "El conteo ya no está en curso.", status_code=409)
    if conteo.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El conteo cambió.", status_code=409)
    conteo.estado = "CANCELADO"
    conteo.finalizado_en = _ahora()
    conteo.version += 1
    sesion.flush()
    resultado = serializar_conteo(sesion, conteo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="CANCELAR_CONTEO",
        entidad="conteo",
        entidad_id=str(conteo.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="conteo",
        entidad_id=str(conteo.id),
        tipo_cambio="UPSERT",
        version=conteo.version,
        contenido=resultado,
    )
    return resultado


def listar_conteos(
    sesion: Session,
    *,
    estado: str | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(ConteoInventario)
    if estado is not None:
        consulta = consulta.where(ConteoInventario.estado == estado)
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                ConteoInventario.iniciado_en > fecha,
                (
                    (ConteoInventario.iniciado_en == fecha)
                    & (cast(ConteoInventario.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        ConteoInventario.iniciado_en, cast(ConteoInventario.id, String)
    ).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"f": ultima.iniciado_en.isoformat(), "id": str(ultima.id)})
    return [serializar_conteo(sesion, c) for c in filas], siguiente


def obtener_conteo(sesion: Session, conteo_id: uuid.UUID) -> dict[str, Any]:
    conteo = sesion.get(ConteoInventario, conteo_id)
    if conteo is None:
        raise ErrorMotoStock("CONTEO_NO_EXISTE", "Conteo no encontrado.", status_code=404)
    return serializar_conteo(sesion, conteo)
