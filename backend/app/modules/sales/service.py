"""Ventas, pagos, anulaciones y devoluciones con dinero entero en céntimos."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from decimal import ROUND_HALF_UP, Decimal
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
from app.models.audit import ConfiguracionNegocio
from app.models.auth import Dispositivo
from app.models.catalog import Producto
from app.models.inventory import MovimientoInventario, OperacionInventario
from app.models.sales import (
    DetalleDevolucion,
    DetalleVenta,
    Devolucion,
    Pago,
    Reembolso,
    Venta,
)
from app.modules.inventory.service import serializar_operacion
from app.modules.products.service import emitir_snapshots_producto
from app.modules.sales.schemas import (
    AnulacionAlta,
    DevolucionAlta,
    VentaAlta,
)

CENTIMOS = Decimal(100)
# Tope de NUMERIC(12,2) y del contrato (docs/05): 0..999999999999 céntimos.
CENTIMOS_MAX = 999_999_999_999


def _ahora() -> datetime:
    return datetime.now(UTC)


def a_decimal(centimos: int) -> Decimal:
    return (Decimal(centimos) / CENTIMOS).quantize(Decimal("0.01"))


def a_centimos(valor: Decimal) -> int:
    return int((valor * CENTIMOS).to_integral_value(rounding=ROUND_HALF_UP))


def repartir_descuento(
    subtotales: list[int], descuento: int, claves: list[str] | None = None
) -> list[int]:
    """Reparte el descuento proporcionalmente con el método del mayor resto.

    Empates de resto: por la clave UUID de la línea (docs/04), así el resultado no
    depende del orden de envío y coincide en Kotlin, Dart y Python (H-28).
    """
    claves = claves if claves is not None else [f"{i:08d}" for i in range(len(subtotales))]
    total = sum(subtotales)
    if descuento == 0:
        return [0 for _ in subtotales]
    if total <= 0:
        raise ErrorMotoStock(
            "DESCUENTO_INVALIDO", "No se puede descontar sobre un total cero.", status_code=409
        )
    if descuento > total:
        raise ErrorMotoStock(
            "DESCUENTO_INVALIDO", "El descuento supera el subtotal.", status_code=409
        )
    # Aritmética entera exacta: piso de la cuota racional y su resto.
    asignados = [s * descuento // total for s in subtotales]
    restos = [s * descuento % total for s in subtotales]
    restante = descuento - sum(asignados)
    orden = sorted(range(len(subtotales)), key=lambda i: (-restos[i], claves[i]))
    for indice in orden[:restante]:
        asignados[indice] += 1
    return asignados


def _validar_rango(importe: int, campo: str) -> None:
    if importe > CENTIMOS_MAX:
        raise ErrorMotoStock(
            "IMPORTE_FUERA_DE_RANGO",
            "El importe supera el máximo permitido.",
            status_code=422,
            detalles={"campo": campo, "maximo_centimos": CENTIMOS_MAX},
        )


def _obtener_venta_bloqueada(sesion: Session, venta_id: uuid.UUID) -> Venta:
    venta = sesion.execute(
        select(Venta)
        .where(Venta.id == venta_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if venta is None:
        raise ErrorMotoStock("VENTA_NO_EXISTE", "Venta no encontrada.", status_code=404)
    return venta


def _pedir_producto(sesion: Session, producto_id: uuid.UUID) -> Producto:
    producto = sesion.execute(
        select(Producto)
        .where(Producto.id == producto_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if producto is None:
        raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Producto no encontrado.", status_code=404)
    return producto


def _nombre_negocio(sesion: Session) -> str:
    configuracion = sesion.get(ConfiguracionNegocio, 1)
    if configuracion is None:
        raise ErrorMotoStock(
            "CONFIGURACION_AUSENTE", "Falta configuración del negocio.", status_code=503
        )
    return configuracion.nombre_negocio


def _codigo_venta(sesion: Session, dispositivo: Dispositivo, solicitado: str | None) -> str:
    sesion.execute(
        select(Dispositivo)
        .where(Dispositivo.id == dispositivo.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one()
    prefijo = f"V-{dispositivo.prefijo_codigo}-"
    if solicitado is not None:
        if not solicitado.startswith(prefijo):
            raise ErrorMotoStock(
                "PREFIJO_INVALIDO",
                "El código de venta no usa el prefijo del dispositivo.",
                status_code=409,
            )
        try:
            contador = int(solicitado[len(prefijo) :])
        except ValueError as exc:
            raise ErrorMotoStock(
                "CODIGO_VENTA_INVALIDO", "Código de venta inválido.", status_code=422
            ) from exc
        dispositivo.contador_venta = max(dispositivo.contador_venta, contador)
        return solicitado
    dispositivo.contador_venta += 1
    return f"V-{dispositivo.prefijo_codigo}-{dispositivo.contador_venta:06d}"


def _serializar_detalle(detalle: DetalleVenta) -> dict[str, Any]:
    return {
        "id": detalle.id,
        "producto_id": detalle.producto_id,
        "nombre_producto": detalle.nombre_producto,
        "codigo_producto": detalle.codigo_producto_snapshot,
        "cantidad": detalle.cantidad,
        "precio_unitario_centimos": a_centimos(detalle.precio_unitario),
        "subtotal_centimos": a_centimos(detalle.subtotal),
        "descuento_asignado_centimos": a_centimos(detalle.descuento_asignado),
        "total_centimos": a_centimos(detalle.total),
    }


def _serializar_pago(pago: Pago) -> dict[str, Any]:
    return {
        "id": pago.id,
        "metodo": pago.metodo,
        "importe_centimos": a_centimos(pago.importe),
        "recibido_centimos": (
            a_centimos(pago.efectivo_recibido) if pago.efectivo_recibido is not None else None
        ),
        "vuelto_centimos": (a_centimos(pago.vuelto) if pago.vuelto is not None else None),
    }


def _emitir_operacion_inventario(
    sesion: Session, op: OperacionComercial, operacion: OperacionInventario
) -> None:
    """Operación de inventario y stock resultante en el mismo grupo que la venta."""
    contenido = serializar_operacion(sesion, operacion)
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="operacion_inventario",
        entidad_id=str(operacion.id),
        tipo_cambio="UPSERT",
        version=1,
        contenido=contenido,
    )
    emitir_snapshots_producto(
        sesion, op, (uuid.UUID(str(m["producto_id"])) for m in contenido["movimientos"])
    )


def serializar_venta(sesion: Session, venta: Venta) -> dict[str, Any]:
    return serializar_ventas(sesion, [venta])[0]


def serializar_ventas(sesion: Session, ventas: list[Venta]) -> list[dict[str, Any]]:
    """Serializa varias ventas completas con dos consultas, no 2 por venta."""
    ids = [venta.id for venta in ventas]
    detalles_por_venta: dict[uuid.UUID, list[DetalleVenta]] = {i: [] for i in ids}
    pagos_por_venta: dict[uuid.UUID, list[Pago]] = {i: [] for i in ids}
    if ids:
        for detalle in sesion.scalars(
            select(DetalleVenta)
            .where(DetalleVenta.venta_id.in_(ids))
            .order_by(DetalleVenta.nombre_producto, DetalleVenta.id)
        ).all():
            detalles_por_venta[detalle.venta_id].append(detalle)
        for pago in sesion.scalars(
            select(Pago).where(Pago.venta_id.in_(ids)).order_by(Pago.metodo)
        ).all():
            pagos_por_venta[pago.venta_id].append(pago)
    return [
        _venta_a_dict(venta, detalles_por_venta[venta.id], pagos_por_venta[venta.id])
        for venta in ventas
    ]


def _venta_a_dict(venta: Venta, detalles: list[DetalleVenta], pagos: list[Pago]) -> dict[str, Any]:
    return {
        "id": venta.id,
        "codigo_venta": venta.codigo_venta,
        "fecha": venta.fecha,
        "registrado_en": venta.registrado_en,
        "estado": venta.estado,
        "nombre_negocio": venta.nombre_negocio_snapshot,
        "subtotal_centimos": a_centimos(venta.subtotal),
        "descuento_centimos": a_centimos(venta.descuento),
        "total_centimos": a_centimos(venta.total),
        "detalles": [_serializar_detalle(d) for d in detalles],
        "pagos": [_serializar_pago(p) for p in pagos],
        "operacion_inventario_id": venta.operacion_inventario_id,
        "sincronizacion": "SINCRONIZADA",
    }


def _validar_pagos(datos: VentaAlta, total: int) -> None:
    metodos: set[str] = set()
    for pago in datos.pagos:
        if pago.metodo in metodos:
            raise ErrorMotoStock(
                "PAGO_DUPLICADO",
                "Método de pago repetido; consolida los importes.",
                status_code=409,
                detalles={"metodo": pago.metodo},
            )
        metodos.add(pago.metodo)
        if pago.metodo == "EFECTIVO":
            if pago.recibido_centimos is None or pago.recibido_centimos < pago.importe_centimos:
                raise ErrorMotoStock(
                    "EFECTIVO_INSUFICIENTE",
                    "El efectivo recibido debe cubrir el importe.",
                    status_code=422,
                )
        elif pago.recibido_centimos is not None:
            raise ErrorMotoStock(
                "PAGO_INVALIDO",
                "Los pagos digitales no aceptan efectivo recibido.",
                status_code=422,
            )
    if total == 0:
        if not datos.confirmar_total_cero:
            raise ErrorMotoStock(
                "CONFIRMAR_TOTAL_CERO",
                "La venta tiene total cero; confirma explícitamente.",
                status_code=409,
            )
        if datos.pagos:
            raise ErrorMotoStock(
                "PAGO_INVALIDO", "Una venta de total cero no lleva pagos.", status_code=422
            )
        return
    if sum(p.importe_centimos for p in datos.pagos) != total:
        raise ErrorMotoStock(
            "PAGOS_NO_CUADRAN",
            "La suma de pagos debe igualar el total.",
            status_code=409,
            detalles={
                "total_centimos": total,
                "pagos_centimos": sum(p.importe_centimos for p in datos.pagos),
            },
        )


def registrar_venta(
    contexto: Contexto,
    op: OperacionComercial,
    datos: VentaAlta,
    *,
    validar_precio: bool = True,
) -> dict[str, Any]:
    sesion = contexto.sesion
    if sesion.get(Venta, datos.id) is not None:
        raise ErrorMotoStock("VENTA_DUPLICADA", "La venta ya existe.", status_code=409)

    vistos: set[uuid.UUID] = set()
    for linea in datos.productos:
        if linea.producto_id in vistos:
            raise ErrorMotoStock(
                "PRODUCTO_DUPLICADO",
                "Consolida las líneas del mismo producto antes de vender.",
                status_code=409,
            )
        vistos.add(linea.producto_id)

    # docs/07 paso 3: bloquear productos en orden de UUID para evitar interbloqueos.
    bloqueados = {
        producto_id: _pedir_producto(sesion, producto_id) for producto_id in sorted(vistos, key=str)
    }
    productos: dict[uuid.UUID, Producto] = {}
    subtotales: list[int] = []
    for linea in datos.productos:
        producto = bloqueados[linea.producto_id]
        if not producto.activo:
            raise ErrorMotoStock("PRODUCTO_INACTIVO", "El producto está inactivo.", status_code=409)
        precio_actual = a_centimos(producto.precio_venta)
        if validar_precio and (
            linea.version_producto != producto.version
            or linea.precio_unitario_centimos != precio_actual
        ):
            raise ErrorMotoStock(
                "PRECIO_CAMBIADO",
                "El precio o la versión del producto cambió; reconfirma la venta.",
                status_code=409,
                detalles={
                    "producto_id": str(producto.id),
                    "precio_actual_centimos": precio_actual,
                    "version_actual": producto.version,
                },
            )
        if producto.stock_actual < linea.cantidad:
            raise ErrorMotoStock(
                "STOCK_INSUFICIENTE",
                "No hay stock suficiente para confirmar la venta.",
                status_code=409,
                detalles={
                    "producto_id": str(producto.id),
                    "stock_actual": producto.stock_actual,
                    "solicitado": linea.cantidad,
                },
            )
        productos[producto.id] = producto
        subtotal_linea = linea.cantidad * linea.precio_unitario_centimos
        _validar_rango(subtotal_linea, "subtotal_linea")
        subtotales.append(subtotal_linea)

    subtotal = sum(subtotales)
    _validar_rango(subtotal, "subtotal")
    if datos.descuento_centimos > subtotal:
        raise ErrorMotoStock(
            "DESCUENTO_INVALIDO", "El descuento supera el subtotal.", status_code=409
        )
    total = subtotal - datos.descuento_centimos
    _validar_pagos(datos, total)
    descuentos = repartir_descuento(
        subtotales,
        datos.descuento_centimos,
        [str(linea.producto_id) for linea in datos.productos],
    )

    fecha = datos.fecha or _ahora()
    operacion = OperacionInventario(
        dispositivo_id=contexto.dispositivo.id,
        usuario_id=contexto.usuario.id,
        tipo="VENTA",
        motivo=None,
        fecha=fecha,
    )
    sesion.add(operacion)
    sesion.flush()

    venta = Venta(
        id=datos.id,
        codigo_venta=_codigo_venta(sesion, contexto.dispositivo, datos.codigo_venta),
        usuario_id=contexto.usuario.id,
        dispositivo_id=contexto.dispositivo.id,
        operacion_inventario_id=operacion.id,
        subtotal=a_decimal(subtotal),
        descuento=a_decimal(datos.descuento_centimos),
        total=a_decimal(total),
        estado="CONFIRMADA",
        nombre_negocio_snapshot=_nombre_negocio(sesion),
        fecha=fecha,
        version=1,
    )
    sesion.add(venta)
    sesion.flush()

    for indice, linea in enumerate(datos.productos):
        producto = productos[linea.producto_id]
        antes = producto.stock_actual
        despues = antes - linea.cantidad
        producto.stock_actual = despues
        producto.version_stock += 1
        descuento_linea = descuentos[indice]
        linea_subtotal = subtotales[indice]
        sesion.add(
            DetalleVenta(
                venta_id=venta.id,
                producto_id=producto.id,
                nombre_producto=producto.nombre,
                codigo_producto_snapshot=producto.codigo_interno,
                cantidad=linea.cantidad,
                precio_unitario=a_decimal(linea.precio_unitario_centimos),
                subtotal=a_decimal(linea_subtotal),
                descuento_asignado=a_decimal(descuento_linea),
                total=a_decimal(linea_subtotal - descuento_linea),
            )
        )
        sesion.add(
            MovimientoInventario(
                operacion_id=operacion.id,
                producto_id=producto.id,
                cantidad=-linea.cantidad,
                stock_anterior=antes,
                stock_resultante=despues,
            )
        )

    for pago in datos.pagos:
        vuelto = (
            pago.recibido_centimos - pago.importe_centimos
            if pago.recibido_centimos is not None
            else None
        )
        sesion.add(
            Pago(
                venta_id=venta.id,
                metodo=pago.metodo,
                importe=a_decimal(pago.importe_centimos),
                efectivo_recibido=(
                    a_decimal(pago.recibido_centimos)
                    if pago.recibido_centimos is not None
                    else None
                ),
                vuelto=a_decimal(vuelto) if vuelto is not None else None,
                fecha=fecha,
            )
        )
    sesion.flush()

    resultado = serializar_venta(sesion, venta)
    registrar_auditoria(
        sesion,
        contexto,
        accion="REGISTRAR_VENTA",
        entidad="venta",
        entidad_id=str(venta.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    _emitir_operacion_inventario(sesion, op, operacion)
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="venta",
        entidad_id=str(venta.id),
        tipo_cambio="UPSERT",
        version=venta.version,
        contenido=resultado,
    )
    return resultado


def ventas_desde(sesion: Session, desde: datetime) -> list[dict[str, Any]]:
    """Todas las ventas con fecha >= desde, completas, en orden estable (bootstrap)."""
    ventas = list(
        sesion.scalars(
            select(Venta).where(Venta.fecha >= desde).order_by(Venta.fecha, Venta.id)
        ).all()
    )
    return serializar_ventas(sesion, ventas)


def listar_ventas(
    sesion: Session,
    *,
    desde: datetime | None,
    hasta: datetime | None,
    producto_id: uuid.UUID | None,
    metodo: str | None,
    estado: str | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Venta)
    if desde is not None:
        consulta = consulta.where(Venta.fecha >= desde)
    if hasta is not None:
        consulta = consulta.where(Venta.fecha <= hasta)
    if estado is not None:
        consulta = consulta.where(Venta.estado == estado)
    if producto_id is not None:
        consulta = consulta.where(
            Venta.id.in_(
                select(DetalleVenta.venta_id).where(DetalleVenta.producto_id == producto_id)
            )
        )
    if metodo is not None:
        consulta = consulta.where(Venta.id.in_(select(Pago.venta_id).where(Pago.metodo == metodo)))
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            or_(
                Venta.fecha > fecha,
                ((Venta.fecha == fecha) & (cast(Venta.id, String) > ident)),
            )
        )
    consulta = consulta.order_by(Venta.fecha, cast(Venta.id, String)).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"f": ultima.fecha.isoformat(), "id": str(ultima.id)})
    items: list[dict[str, Any]] = []
    for venta in filas:
        detalles = sesion.scalars(
            select(DetalleVenta).where(DetalleVenta.venta_id == venta.id)
        ).all()
        metodos = sesion.scalars(
            select(Pago.metodo).where(Pago.venta_id == venta.id).order_by(Pago.metodo)
        ).all()
        items.append(
            {
                "id": venta.id,
                "codigo_venta": venta.codigo_venta,
                "fecha": venta.fecha,
                "estado": venta.estado,
                "total_centimos": a_centimos(venta.total),
                "unidades": sum(d.cantidad for d in detalles),
                "metodos": list(metodos),
            }
        )
    return items, siguiente


def obtener_venta(sesion: Session, venta_id: uuid.UUID) -> dict[str, Any]:
    venta = sesion.get(Venta, venta_id)
    if venta is None:
        raise ErrorMotoStock("VENTA_NO_EXISTE", "Venta no encontrada.", status_code=404)
    return serializar_venta(sesion, venta)


def _devuelto_por_detalle(sesion: Session, venta_id: uuid.UUID) -> dict[uuid.UUID, tuple[int, int]]:
    """Cantidad e importe (céntimos) ya devueltos de cada línea de la venta."""
    filas = sesion.execute(
        select(
            DetalleDevolucion.detalle_venta_id,
            func.sum(DetalleDevolucion.cantidad),
            func.sum(DetalleDevolucion.importe),
        )
        .join(Devolucion, Devolucion.id == DetalleDevolucion.devolucion_id)
        .where(Devolucion.venta_id == venta_id)
        .group_by(DetalleDevolucion.detalle_venta_id)
    ).all()
    return {fila[0]: (int(fila[1]), a_centimos(Decimal(fila[2]))) for fila in filas}


def importe_devolucion(
    total_linea: int, cantidad_vendida: int, devueltas_antes: int, importe_antes: int, cantidad: int
) -> int:
    """Importe acumulado determinista de docs/04.

    floor(total_linea × acumuladas / cantidad_vendida) − importe ya devuelto. Al devolver
    todas las unidades la suma es exactamente total_linea y ningún prefijo la supera.
    """
    acumuladas = devueltas_antes + cantidad
    return total_linea * acumuladas // cantidad_vendida - importe_antes


def _estado_tras_devolucion(sesion: Session, venta: Venta, devueltos: dict[uuid.UUID, int]) -> str:
    detalles = sesion.scalars(select(DetalleVenta).where(DetalleVenta.venta_id == venta.id)).all()
    completo = all(devueltos.get(d.id, 0) >= d.cantidad for d in detalles)
    return "DEVUELTA_TOTAL" if completo else "DEVUELTA_PARCIAL"


def _validar_reembolsos(importe_total: int, reembolsos: list[Any]) -> None:
    metodos: set[str] = set()
    for reembolso in reembolsos:
        if reembolso.metodo in metodos:
            raise ErrorMotoStock(
                "REEMBOLSO_DUPLICADO",
                "Método de reembolso repetido; consolida los importes.",
                status_code=409,
            )
        metodos.add(reembolso.metodo)
    suma = sum(r.importe_centimos for r in reembolsos)
    if importe_total == 0:
        if suma != 0:
            raise ErrorMotoStock(
                "REEMBOLSO_INVALIDO",
                "No hay importe que reembolsar.",
                status_code=409,
            )
        return
    if suma != importe_total:
        raise ErrorMotoStock(
            "REEMBOLSO_NO_COINCIDE",
            "Los reembolsos deben igualar el importe calculado.",
            status_code=409,
            detalles={
                "importe_calculado_centimos": importe_total,
                "reembolsos_centimos": suma,
            },
        )


def _validar_cubre_pendiente(
    detalles_venta: dict[uuid.UUID, DetalleVenta],
    devueltos: dict[uuid.UUID, int],
    lineas: list[tuple[DetalleVenta, int, bool, int]],
) -> None:
    """La anulación aplica a todas las cantidades pendientes (docs/05)."""
    declarado: dict[uuid.UUID, int] = {}
    for detalle, cantidad, _, _ in lineas:
        declarado[detalle.id] = declarado.get(detalle.id, 0) + cantidad
    faltantes = [
        {
            "detalle_venta_id": str(detalle.id),
            "pendiente": detalle.cantidad - devueltos.get(detalle.id, 0),
            "declarado": declarado.get(detalle.id, 0),
        }
        for detalle in detalles_venta.values()
        if detalle.cantidad - devueltos.get(detalle.id, 0) != declarado.get(detalle.id, 0)
    ]
    if faltantes:
        raise ErrorMotoStock(
            "ANULACION_INCOMPLETA",
            "La anulación debe incluir todas las unidades pendientes de la venta.",
            status_code=422,
            detalles={"lineas": faltantes},
        )


def _registrar_devolucion(
    contexto: Contexto,
    op: OperacionComercial,
    venta: Venta,
    *,
    devolucion_id: uuid.UUID,
    tipo: str,
    motivo: str,
    detalles_entrada: list[Any],
    reembolsos_entrada: list[Any],
    fecha: datetime | None,
    permitir_anulacion: bool,
    exigir_todo_pendiente: bool = False,
) -> dict[str, Any]:
    sesion = contexto.sesion
    if venta.estado == "ANULADA":
        raise ErrorMotoStock("VENTA_ANULADA", "La venta ya fue anulada.", status_code=409)
    detalles_venta = {
        d.id: d
        for d in sesion.scalars(select(DetalleVenta).where(DetalleVenta.venta_id == venta.id)).all()
    }
    previos = _devuelto_por_detalle(sesion, venta.id)
    devueltos = {detalle_id: cantidad for detalle_id, (cantidad, _) in previos.items()}
    # Una línea puede aparecer dos veces: unidades aptas (reingresan) y dañadas (no),
    # docs/04 y H-21. El acumulado avanza dentro de la misma devolución para que la
    # fórmula de piso siga siendo exacta.
    acumulado = dict(previos)
    vistos: set[tuple[uuid.UUID, bool]] = set()
    lineas: list[tuple[DetalleVenta, int, bool, int]] = []
    importe_total = 0
    for entrada in detalles_entrada:
        clave = (entrada.detalle_venta_id, entrada.reingresa_stock)
        if clave in vistos:
            raise ErrorMotoStock(
                "DETALLE_DUPLICADO",
                "Detalle de venta repetido en la devolución con el mismo destino de stock.",
                status_code=409,
            )
        vistos.add(clave)
        detalle = detalles_venta.get(entrada.detalle_venta_id)
        if detalle is None:
            raise ErrorMotoStock(
                "DETALLE_NO_EXISTE",
                "El detalle no pertenece a la venta.",
                status_code=404,
            )
        devueltas_antes, importe_antes = acumulado.get(detalle.id, (0, 0))
        pendiente = detalle.cantidad - devueltas_antes
        if entrada.cantidad > pendiente:
            raise ErrorMotoStock(
                "CANTIDAD_EXCEDIDA",
                "La devolución supera la cantidad pendiente.",
                status_code=409,
                detalles={"detalle_venta_id": str(detalle.id), "pendiente": pendiente},
            )
        total_linea = a_centimos(detalle.subtotal) - a_centimos(detalle.descuento_asignado)
        importe = importe_devolucion(
            total_linea, detalle.cantidad, devueltas_antes, importe_antes, entrada.cantidad
        )
        acumulado[detalle.id] = (devueltas_antes + entrada.cantidad, importe_antes + importe)
        lineas.append((detalle, entrada.cantidad, entrada.reingresa_stock, importe))
        importe_total += importe
    if tipo == "ANULACION" and not permitir_anulacion:
        raise ErrorMotoStock(
            "DEVOLUCION_REQUERIDA",
            "Ya hay devoluciones parciales; completa como devolución.",
            status_code=409,
        )
    if exigir_todo_pendiente:
        _validar_cubre_pendiente(detalles_venta, devueltos, lineas)
    _validar_reembolsos(importe_total, reembolsos_entrada)

    operacion_id: uuid.UUID | None = None
    operacion_reingreso: OperacionInventario | None = None
    movimientos: list[tuple[DetalleVenta, int]] = sorted(
        ((detalle, cantidad) for detalle, cantidad, reingresa, _ in lineas if reingresa),
        key=lambda par: str(par[0].producto_id),
    )
    if movimientos:
        operacion = OperacionInventario(
            dispositivo_id=contexto.dispositivo.id,
            usuario_id=contexto.usuario.id,
            tipo="DEVOLUCION_CLIENTE",
            motivo=motivo,
            fecha=fecha or _ahora(),
        )
        sesion.add(operacion)
        sesion.flush()
        for detalle, cantidad in movimientos:
            producto = _pedir_producto(sesion, detalle.producto_id)
            antes = producto.stock_actual
            despues = antes + cantidad
            producto.stock_actual = despues
            producto.version_stock += 1
            sesion.add(
                MovimientoInventario(
                    operacion_id=operacion.id,
                    producto_id=producto.id,
                    cantidad=cantidad,
                    stock_anterior=antes,
                    stock_resultante=despues,
                )
            )
        operacion_id = operacion.id
        operacion_reingreso = operacion

    devolucion = Devolucion(
        id=devolucion_id,
        venta_id=venta.id,
        dispositivo_id=contexto.dispositivo.id,
        usuario_id=contexto.usuario.id,
        operacion_inventario_id=operacion_id,
        tipo=tipo,
        motivo=motivo,
        importe_total=a_decimal(importe_total),
        fecha=fecha or _ahora(),
    )
    sesion.add(devolucion)
    sesion.flush()
    for detalle, cantidad, reingresa, importe in lineas:
        sesion.add(
            DetalleDevolucion(
                devolucion_id=devolucion.id,
                detalle_venta_id=detalle.id,
                cantidad=cantidad,
                reingresa_stock=reingresa,
                importe=a_decimal(importe),
            )
        )
    for reembolso in reembolsos_entrada:
        sesion.add(
            Reembolso(
                devolucion_id=devolucion.id,
                metodo=reembolso.metodo,
                importe=a_decimal(reembolso.importe_centimos),
                fecha=fecha or _ahora(),
            )
        )
    for detalle, cantidad, _, _ in lineas:
        devueltos[detalle.id] = devueltos.get(detalle.id, 0) + cantidad
    # La anulación fija su estado aquí, antes de publicar el cambio de la venta,
    # para que el feed de sincronización no muestre DEVUELTA_TOTAL.
    venta.estado = (
        "ANULADA" if tipo == "ANULACION" else _estado_tras_devolucion(sesion, venta, devueltos)
    )
    venta.version += 1
    if tipo == "ANULACION":
        venta.motivo_anulacion = motivo
    sesion.flush()

    resultado = serializar_devolucion(sesion, devolucion)
    resultado["estado_venta"] = venta.estado
    registrar_auditoria(
        sesion,
        contexto,
        accion=f"REGISTRAR_{tipo}",
        entidad="devolucion",
        entidad_id=str(devolucion.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    if operacion_reingreso is not None:
        sesion.flush()
        _emitir_operacion_inventario(sesion, op, operacion_reingreso)
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="devolucion",
        entidad_id=str(devolucion.id),
        tipo_cambio="UPSERT",
        version=1,
        contenido=resultado,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="venta",
        entidad_id=str(venta.id),
        tipo_cambio="UPSERT",
        version=venta.version,
        contenido={"id": str(venta.id), "estado": venta.estado},
    )
    return resultado


def registrar_devolucion(
    contexto: Contexto, op: OperacionComercial, venta_id: uuid.UUID, datos: DevolucionAlta
) -> dict[str, Any]:
    venta = _obtener_venta_bloqueada(contexto.sesion, venta_id)
    return _registrar_devolucion(
        contexto,
        op,
        venta,
        devolucion_id=datos.id,
        tipo="PARCIAL",
        motivo=datos.motivo,
        detalles_entrada=datos.detalles,
        reembolsos_entrada=datos.reembolsos,
        fecha=datos.fecha,
        permitir_anulacion=False,
    )


def anular_venta(
    contexto: Contexto, op: OperacionComercial, venta_id: uuid.UUID, datos: AnulacionAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    venta = _obtener_venta_bloqueada(sesion, venta_id)
    previas = sesion.scalar(
        select(func.count()).select_from(Devolucion).where(Devolucion.venta_id == venta.id)
    )
    tipo = "ANULACION" if not previas else "TOTAL"
    resultado = _registrar_devolucion(
        contexto,
        op,
        venta,
        devolucion_id=datos.id_anulacion,
        tipo=tipo,
        motivo=datos.motivo,
        detalles_entrada=datos.detalles,
        reembolsos_entrada=datos.reembolsos,
        fecha=datos.fecha,
        permitir_anulacion=not previas,
        exigir_todo_pendiente=True,
    )
    if tipo == "ANULACION":
        venta.estado = "ANULADA"
        sesion.flush()
        resultado["estado_venta"] = "ANULADA"
    return resultado


def serializar_devolucion(sesion: Session, devolucion: Devolucion) -> dict[str, Any]:
    detalles = sesion.execute(
        select(DetalleDevolucion, DetalleVenta.producto_id)
        .join(DetalleVenta, DetalleVenta.id == DetalleDevolucion.detalle_venta_id)
        .where(DetalleDevolucion.devolucion_id == devolucion.id)
    ).all()
    reembolsos = sesion.scalars(
        select(Reembolso).where(Reembolso.devolucion_id == devolucion.id).order_by(Reembolso.metodo)
    ).all()
    venta = sesion.get(Venta, devolucion.venta_id)
    return {
        "id": devolucion.id,
        "venta_id": devolucion.venta_id,
        "tipo": devolucion.tipo,
        "motivo": devolucion.motivo,
        "importe_total_centimos": a_centimos(devolucion.importe_total),
        "detalles": [
            {
                "detalle_venta_id": detalle.id,
                "producto_id": producto_id,
                "cantidad": detalle.cantidad,
                "reingresa_stock": detalle.reingresa_stock,
                "importe_centimos": a_centimos(detalle.importe),
            }
            for detalle, producto_id in detalles
        ],
        "reembolsos": [
            {
                "id": reembolso.id,
                "metodo": reembolso.metodo,
                "importe_centimos": a_centimos(reembolso.importe),
                "fecha": reembolso.fecha,
            }
            for reembolso in reembolsos
        ],
        "operacion_inventario_id": devolucion.operacion_inventario_id,
        "fecha": devolucion.fecha,
        "estado_venta": venta.estado if venta is not None else "DESCONOCIDA",
    }


def listar_devoluciones_venta(sesion: Session, venta_id: uuid.UUID) -> list[dict[str, Any]]:
    if sesion.get(Venta, venta_id) is None:
        raise ErrorMotoStock("VENTA_NO_EXISTE", "Venta no encontrada.", status_code=404)
    devoluciones = sesion.scalars(
        select(Devolucion)
        .where(Devolucion.venta_id == venta_id)
        .order_by(Devolucion.fecha, Devolucion.id)
    ).all()
    return [serializar_devolucion(sesion, d) for d in devoluciones]


def obtener_devolucion(sesion: Session, devolucion_id: uuid.UUID) -> dict[str, Any]:
    devolucion = sesion.get(Devolucion, devolucion_id)
    if devolucion is None:
        raise ErrorMotoStock("DEVOLUCION_NO_EXISTE", "Devolución no encontrada.", status_code=404)
    return serializar_devolucion(sesion, devolucion)
