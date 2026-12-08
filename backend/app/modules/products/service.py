"""Reglas de catálogo, códigos y stock inicial."""

from __future__ import annotations

import uuid
from collections.abc import Iterable
from datetime import UTC, datetime
from decimal import Decimal
from typing import Any

from app.core.codigos import limpiar_transporte, variantes_equivalentes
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
from app.models.catalog import Categoria, CodigoBarras, Producto
from app.models.inventory import MovimientoInventario, OperacionInventario
from app.modules.products.schemas import (
    CategoriaAlta,
    CategoriaPatch,
    CodigoAlta,
    CodigoEntrada,
    ConfiguracionPatch,
    ProductoAlta,
    ProductoPatch,
    VersionEsperada,
)
from sqlalchemy import String, cast, func, or_, select
from sqlalchemy.orm import Session

CENTIMOS_MAX = 999_999_999_999


def _ahora() -> datetime:
    return datetime.now(UTC)


def a_decimal(centimos: int) -> Decimal:
    return Decimal(centimos) / Decimal(100)


def a_centimos(valor: Decimal) -> int:
    return int(valor * 100)


def _serializar_codigo(codigo: CodigoBarras) -> dict[str, Any]:
    return {
        "id": codigo.id,
        "producto_id": codigo.producto_id,
        "codigo": codigo.codigo,
        "tipo": codigo.tipo,
        "formato": codigo.formato,
        "activo": codigo.activo,
        "version": codigo.version,
    }


def _serializar_categoria(categoria: Categoria) -> dict[str, Any]:
    return {
        "id": categoria.id,
        "nombre": categoria.nombre,
        "descripcion": categoria.descripcion,
        "activo": categoria.activo,
        "version": categoria.version,
        "creado_en": categoria.creado_en,
        "actualizado_en": categoria.actualizado_en,
    }


def serializar_producto(sesion: Session, producto: Producto) -> dict[str, Any]:
    codigos = sesion.scalars(
        select(CodigoBarras)
        .where(CodigoBarras.producto_id == producto.id)
        .order_by(CodigoBarras.creado_en, CodigoBarras.id)
    ).all()
    return {
        "id": producto.id,
        "categoria_id": producto.categoria_id,
        "codigo_interno": producto.codigo_interno,
        "nombre": producto.nombre,
        "marca": producto.marca,
        "numero_parte": producto.numero_parte,
        "descripcion": producto.descripcion,
        "precio_venta_centimos": a_centimos(producto.precio_venta),
        "stock_actual": producto.stock_actual,
        "stock_minimo": producto.stock_minimo,
        "activo": producto.activo,
        "version": producto.version,
        "version_stock": producto.version_stock,
        "creado_en": producto.creado_en,
        "actualizado_en": producto.actualizado_en,
        "codigos": [_serializar_codigo(c) for c in codigos],
    }


def emitir_snapshots_producto(
    sesion: Session, op: OperacionComercial, producto_ids: Iterable[uuid.UUID]
) -> None:
    """Añade al grupo de la operación el estado resultante de cada producto afectado.

    docs/07: cada grupo incluye los cambios de producto/stock pertinentes, para que el
    móvil actualice su base sincronizada sin bootstrap. Orden por UUID, determinista.
    """
    for producto_id in sorted(set(producto_ids), key=str):
        producto = sesion.get(Producto, producto_id)
        if producto is None:
            continue
        registrar_cambio(
            sesion,
            op.control_actual,
            operacion_id=op.clave,
            grupo_id=op.grupo_id,
            entidad="producto",
            entidad_id=str(producto.id),
            tipo_cambio="UPSERT",
            version=producto.version,
            contenido=serializar_producto(sesion, producto),
        )


def _obtener_categoria(sesion: Session, categoria_id: uuid.UUID) -> Categoria:
    categoria = sesion.get(Categoria, categoria_id)
    if categoria is None:
        raise ErrorMotoStock("CATEGORIA_NO_EXISTE", "Categoría no encontrada.", status_code=404)
    return categoria


def _obtener_producto(sesion: Session, producto_id: uuid.UUID) -> Producto:
    producto = sesion.get(Producto, producto_id)
    if producto is None:
        raise ErrorMotoStock("PRODUCTO_NO_EXISTE", "Producto no encontrado.", status_code=404)
    return producto


def _verificar_nombre_categoria(
    sesion: Session, nombre: str, excluir: uuid.UUID | None = None
) -> None:
    consulta = select(Categoria.id).where(
        func.lower(func.btrim(Categoria.nombre)) == nombre.strip().lower()
    )
    if excluir is not None:
        consulta = consulta.where(Categoria.id != excluir)
    if sesion.scalar(consulta) is not None:
        raise ErrorMotoStock(
            "CATEGORIA_DUPLICADA", "Ya existe una categoría con ese nombre.", status_code=409
        )


def crear_categoria(
    contexto: Contexto, op: OperacionComercial, datos: CategoriaAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    _verificar_nombre_categoria(sesion, datos.nombre)
    categoria = Categoria(
        id=datos.id,
        nombre=datos.nombre.strip(),
        descripcion=datos.descripcion,
        activo=True,
        version=1,
    )
    sesion.add(categoria)
    sesion.flush()
    resultado = _serializar_categoria(categoria)
    registrar_auditoria(
        sesion,
        contexto,
        accion="CREAR_CATEGORIA",
        entidad="categoria",
        entidad_id=str(categoria.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="categoria",
        entidad_id=str(categoria.id),
        tipo_cambio="UPSERT",
        version=categoria.version,
        contenido=resultado,
    )
    return resultado


def editar_categoria(
    contexto: Contexto, op: OperacionComercial, categoria_id: uuid.UUID, datos: CategoriaPatch
) -> dict[str, Any]:
    sesion = contexto.sesion
    categoria = _obtener_categoria(sesion, categoria_id)
    if categoria.version != datos.version_esperada:
        raise ErrorMotoStock(
            "VERSION_OBSOLETA",
            "La categoría cambió; recarga antes de editar.",
            status_code=409,
            detalles={"version": categoria.version},
        )
    anterior = _serializar_categoria(categoria)
    if datos.nombre is not None:
        _verificar_nombre_categoria(sesion, datos.nombre, excluir=categoria.id)
        categoria.nombre = datos.nombre.strip()
    if datos.descripcion is not None:
        categoria.descripcion = datos.descripcion
    categoria.version += 1
    categoria.actualizado_en = _ahora()
    sesion.flush()
    resultado = _serializar_categoria(categoria)
    registrar_auditoria(
        sesion,
        contexto,
        accion="EDITAR_CATEGORIA",
        entidad="categoria",
        entidad_id=str(categoria.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="categoria",
        entidad_id=str(categoria.id),
        tipo_cambio="UPSERT",
        version=categoria.version,
        contenido=resultado,
    )
    return resultado


def desactivar_categoria(
    contexto: Contexto, op: OperacionComercial, categoria_id: uuid.UUID, datos: VersionEsperada
) -> dict[str, Any]:
    sesion = contexto.sesion
    categoria = _obtener_categoria(sesion, categoria_id)
    if categoria.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "La categoría cambió.", status_code=409)
    activos = sesion.scalar(
        select(func.count())
        .select_from(Producto)
        .where(Producto.categoria_id == categoria.id, Producto.activo.is_(True))
    )
    if activos:
        raise ErrorMotoStock(
            "CATEGORIA_CON_PRODUCTOS",
            "No se puede desactivar una categoría con productos activos.",
            status_code=409,
            detalles={"productos_activos": activos},
        )
    anterior = _serializar_categoria(categoria)
    categoria.activo = False
    categoria.version += 1
    categoria.actualizado_en = _ahora()
    sesion.flush()
    resultado = _serializar_categoria(categoria)
    registrar_auditoria(
        sesion,
        contexto,
        accion="DESACTIVAR_CATEGORIA",
        entidad="categoria",
        entidad_id=str(categoria.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="categoria",
        entidad_id=str(categoria.id),
        tipo_cambio="DESACTIVAR",
        version=categoria.version,
        contenido=resultado,
    )
    return resultado


def listar_categorias(
    sesion: Session,
    *,
    buscar: str | None,
    activo: bool | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Categoria)
    if buscar:
        patron = f"%{buscar.strip()}%"
        consulta = consulta.where(Categoria.nombre.ilike(patron))
    if activo is not None:
        consulta = consulta.where(Categoria.activo == activo)
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        nombre = str(datos_cursor["n"])
        ident = cast(datos_cursor["id"], String)
        consulta = consulta.where(
            or_(
                func.lower(func.btrim(Categoria.nombre)) > nombre,
                (
                    (func.lower(func.btrim(Categoria.nombre)) == nombre)
                    & (cast(Categoria.id, String) > ident)
                ),
            )
        )
    consulta = consulta.order_by(
        func.lower(func.btrim(Categoria.nombre)), cast(Categoria.id, String)
    ).limit(limite + 1)
    filas = sesion.scalars(consulta).all()
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"n": ultima.nombre.strip().lower(), "id": str(ultima.id)})
    return [_serializar_categoria(c) for c in filas], siguiente


def _validar_codigos(
    sesion: Session, codigos: list[CodigoEntrada], excluir_producto: uuid.UUID | None = None
) -> None:
    vistos: set[str] = set()
    for codigo in codigos:
        variantes = variantes_equivalentes(codigo.codigo)
        if vistos.intersection(variantes):
            raise ErrorMotoStock(
                "CODIGO_DUPLICADO", "Código repetido en la solicitud.", status_code=409
            )
        vistos.update(variantes)
        # Unicidad global, incluso inactivos, y con la equivalencia UPC-A/EAN-13.
        consulta = select(CodigoBarras.id).where(CodigoBarras.codigo.in_(variantes))
        if excluir_producto is not None:
            consulta = consulta.where(CodigoBarras.producto_id != excluir_producto)
        if sesion.scalar(consulta) is not None:
            raise ErrorMotoStock(
                "CODIGO_DUPLICADO",
                "El código ya está asociado a otro producto.",
                status_code=409,
                detalles={"codigo": codigo.codigo},
            )


def _siguiente_codigo_interno(
    sesion: Session, dispositivo: Dispositivo, solicitado: str | None
) -> str:
    sesion.execute(
        select(Dispositivo)
        .where(Dispositivo.id == dispositivo.id)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one()
    if solicitado:
        prefijo = f"MS-{dispositivo.prefijo_codigo}-"
        if not solicitado.startswith(prefijo):
            raise ErrorMotoStock(
                "PREFIJO_INVALIDO",
                "El código interno no usa el prefijo reservado del dispositivo.",
                status_code=409,
            )
        try:
            contador = int(solicitado[len(prefijo) :])
        except ValueError as exc:
            raise ErrorMotoStock(
                "CODIGO_INTERNO_INVALIDO", "Código interno inválido.", status_code=422
            ) from exc
        dispositivo.contador_producto = max(dispositivo.contador_producto, contador)
        return solicitado
    dispositivo.contador_producto += 1
    return f"MS-{dispositivo.prefijo_codigo}-{dispositivo.contador_producto:06d}"


def crear_producto(
    contexto: Contexto, op: OperacionComercial, datos: ProductoAlta
) -> dict[str, Any]:
    sesion = contexto.sesion
    categoria = _obtener_categoria(sesion, datos.categoria_id)
    if not categoria.activo:
        raise ErrorMotoStock("CATEGORIA_INACTIVA", "La categoría está inactiva.", status_code=409)
    if sesion.get(Producto, datos.id) is not None:
        raise ErrorMotoStock("PRODUCTO_DUPLICADO", "El producto ya existe.", status_code=409)
    _validar_codigos(
        sesion,
        datos.codigos_fabrica
        + ([datos.codigo_interno_barra] if datos.codigo_interno_barra else []),
    )
    codigo_interno = _siguiente_codigo_interno(sesion, contexto.dispositivo, datos.codigo_interno)
    if sesion.scalar(select(Producto.id).where(Producto.codigo_interno == codigo_interno)):
        raise ErrorMotoStock("CODIGO_DUPLICADO", "Código interno ya usado.", status_code=409)

    producto = Producto(
        id=datos.id,
        categoria_id=categoria.id,
        codigo_interno=codigo_interno,
        nombre=datos.nombre,
        marca=datos.marca,
        numero_parte=datos.numero_parte,
        descripcion=datos.descripcion,
        precio_venta=a_decimal(datos.precio_venta_centimos),
        stock_actual=datos.stock_inicial,
        stock_minimo=datos.stock_minimo,
        activo=True,
        version=1,
        version_stock=1,
    )
    sesion.add(producto)
    sesion.flush()

    codigos: list[CodigoBarras] = []
    for entrada in datos.codigos_fabrica:
        codigos.append(
            CodigoBarras(
                id=entrada.id,
                producto_id=producto.id,
                codigo=entrada.codigo,
                tipo="FABRICA",
                formato=entrada.formato,
                activo=True,
                version=1,
            )
        )
    if datos.codigo_interno_barra is not None:
        codigos.append(
            CodigoBarras(
                id=datos.codigo_interno_barra.id,
                producto_id=producto.id,
                codigo=datos.codigo_interno_barra.codigo,
                tipo="INTERNO",
                formato=datos.codigo_interno_barra.formato,
                activo=True,
                version=1,
            )
        )
    elif not datos.codigos_fabrica:
        codigos.append(
            CodigoBarras(
                producto_id=producto.id,
                codigo=codigo_interno,
                tipo="INTERNO",
                formato="CODE_128",
                activo=True,
                version=1,
            )
        )
    sesion.add_all(codigos)
    sesion.flush()

    operacion_id: uuid.UUID | None = None
    if datos.stock_inicial > 0:
        operacion = OperacionInventario(
            dispositivo_id=contexto.dispositivo.id,
            usuario_id=contexto.usuario.id,
            tipo="STOCK_INICIAL",
            motivo="Stock inicial",
            fecha=_ahora(),
        )
        sesion.add(operacion)
        sesion.flush()
        movimiento = MovimientoInventario(
            operacion_id=operacion.id,
            producto_id=producto.id,
            cantidad=datos.stock_inicial,
            stock_anterior=0,
            stock_resultante=datos.stock_inicial,
        )
        sesion.add(movimiento)
        sesion.flush()
        operacion_id = operacion.id
        registrar_cambio(
            sesion,
            op.control_actual,
            operacion_id=op.clave,
            grupo_id=op.grupo_id,
            entidad="operacion_inventario",
            entidad_id=str(operacion.id),
            tipo_cambio="UPSERT",
            version=1,
            contenido={"id": str(operacion.id), "tipo": operacion.tipo},
        )

    resultado = serializar_producto(sesion, producto)
    resultado["operacion_inventario_id"] = operacion_id
    registrar_auditoria(
        sesion,
        contexto,
        accion="CREAR_PRODUCTO",
        entidad="producto",
        entidad_id=str(producto.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="producto",
        entidad_id=str(producto.id),
        tipo_cambio="UPSERT",
        version=producto.version,
        contenido=resultado,
    )
    return resultado


def editar_producto(
    contexto: Contexto, op: OperacionComercial, producto_id: uuid.UUID, datos: ProductoPatch
) -> dict[str, Any]:
    sesion = contexto.sesion
    producto = _obtener_producto(sesion, producto_id)
    if producto.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El producto cambió.", status_code=409)
    anterior = serializar_producto(sesion, producto)
    if datos.categoria_id is not None:
        categoria = _obtener_categoria(sesion, datos.categoria_id)
        if not categoria.activo:
            raise ErrorMotoStock("CATEGORIA_INACTIVA", "Categoría inactiva.", status_code=409)
        producto.categoria_id = categoria.id
    if datos.nombre is not None:
        producto.nombre = datos.nombre.strip()
    if datos.marca is not None:
        producto.marca = datos.marca
    if datos.numero_parte is not None:
        producto.numero_parte = datos.numero_parte
    if datos.descripcion is not None:
        producto.descripcion = datos.descripcion
    if datos.precio_venta_centimos is not None:
        producto.precio_venta = a_decimal(datos.precio_venta_centimos)
    if datos.stock_minimo is not None:
        producto.stock_minimo = datos.stock_minimo
    producto.version += 1
    producto.actualizado_en = _ahora()
    sesion.flush()
    resultado = serializar_producto(sesion, producto)
    registrar_auditoria(
        sesion,
        contexto,
        accion="EDITAR_PRODUCTO",
        entidad="producto",
        entidad_id=str(producto.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="producto",
        entidad_id=str(producto.id),
        tipo_cambio="UPSERT",
        version=producto.version,
        contenido=resultado,
    )
    return resultado


def cambiar_activo_producto(
    contexto: Contexto,
    op: OperacionComercial,
    producto_id: uuid.UUID,
    datos: VersionEsperada,
    *,
    activar: bool,
) -> dict[str, Any]:
    sesion = contexto.sesion
    producto = _obtener_producto(sesion, producto_id)
    if producto.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El producto cambió.", status_code=409)
    if activar:
        categoria = _obtener_categoria(sesion, producto.categoria_id)
        if not categoria.activo:
            raise ErrorMotoStock(
                "CATEGORIA_INACTIVA", "Activa la categoría antes del producto.", status_code=409
            )
    anterior = serializar_producto(sesion, producto)
    producto.activo = activar
    producto.version += 1
    producto.actualizado_en = _ahora()
    sesion.flush()
    resultado = serializar_producto(sesion, producto)
    registrar_auditoria(
        sesion,
        contexto,
        accion="ACTIVAR_PRODUCTO" if activar else "DESACTIVAR_PRODUCTO",
        entidad="producto",
        entidad_id=str(producto.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="producto",
        entidad_id=str(producto.id),
        tipo_cambio="UPSERT" if activar else "DESACTIVAR",
        version=producto.version,
        contenido=resultado,
    )
    return resultado


def listar_productos(
    sesion: Session,
    *,
    buscar: str | None,
    categoria_id: uuid.UUID | None,
    activo: bool | None,
    limite: int,
    cursor: str | None,
) -> tuple[list[dict[str, Any]], str | None]:
    limite = limite_valido(limite)
    consulta = select(Producto)
    if buscar:
        patron = f"%{buscar.strip()}%"
        consulta = consulta.where(
            or_(
                Producto.nombre.ilike(patron),
                Producto.marca.ilike(patron),
                Producto.codigo_interno.ilike(patron),
                Producto.numero_parte.ilike(patron),
            )
        )
    if categoria_id is not None:
        consulta = consulta.where(Producto.categoria_id == categoria_id)
    if activo is not None:
        consulta = consulta.where(Producto.activo == activo)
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
    filas = sesion.scalars(consulta).all()
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultimo = filas[-1]
        siguiente = codificar_cursor({"n": ultimo.nombre.strip().lower(), "id": str(ultimo.id)})
    return [serializar_producto(sesion, p) for p in filas], siguiente


def obtener_producto(sesion: Session, producto_id: uuid.UUID) -> dict[str, Any]:
    return serializar_producto(sesion, _obtener_producto(sesion, producto_id))


def buscar_por_codigo(sesion: Session, codigo: str) -> dict[str, Any]:
    fila = None
    # Coincidencia exacta primero; luego la representación equivalente UPC-A/EAN-13.
    for variante in variantes_equivalentes(limpiar_transporte(codigo)):
        fila = sesion.scalar(select(CodigoBarras).where(CodigoBarras.codigo == variante))
        if fila is not None:
            break
    if fila is None:
        raise ErrorMotoStock("CODIGO_DESCONOCIDO", "Código no registrado.", status_code=404)
    producto = _obtener_producto(sesion, fila.producto_id)
    return {
        "producto": serializar_producto(sesion, producto),
        "codigo": _serializar_codigo(fila),
    }


def listar_codigos(
    sesion: Session, producto_id: uuid.UUID, activo: bool | None
) -> list[dict[str, Any]]:
    _obtener_producto(sesion, producto_id)
    consulta = select(CodigoBarras).where(CodigoBarras.producto_id == producto_id)
    if activo is not None:
        consulta = consulta.where(CodigoBarras.activo == activo)
    return [_serializar_codigo(c) for c in sesion.scalars(consulta).all()]


def asociar_codigo(
    contexto: Contexto,
    op: OperacionComercial,
    producto_id: uuid.UUID,
    datos: CodigoAlta,
) -> dict[str, Any]:
    sesion = contexto.sesion
    producto = _obtener_producto(sesion, producto_id)
    if producto.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El producto cambió.", status_code=409)
    _validar_codigos(
        sesion,
        [CodigoEntrada(id=datos.id, codigo=datos.codigo, formato=datos.formato)],
    )
    codigo = CodigoBarras(
        id=datos.id,
        producto_id=producto.id,
        codigo=datos.codigo,
        tipo="FABRICA",
        formato=datos.formato,
        activo=True,
        version=1,
    )
    sesion.add(codigo)
    producto.version += 1
    producto.actualizado_en = _ahora()
    sesion.flush()
    resultado = _serializar_codigo(codigo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="ASOCIAR_CODIGO",
        entidad="codigo",
        entidad_id=str(codigo.id),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="codigo",
        entidad_id=str(codigo.id),
        tipo_cambio="UPSERT",
        version=codigo.version,
        contenido=resultado,
    )
    return resultado


def generar_codigo_interno(
    contexto: Contexto,
    op: OperacionComercial,
    producto_id: uuid.UUID,
    datos: VersionEsperada,
) -> dict[str, Any]:
    sesion = contexto.sesion
    producto = _obtener_producto(sesion, producto_id)
    if producto.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El producto cambió.", status_code=409)
    fabrica = sesion.scalar(
        select(func.count())
        .select_from(CodigoBarras)
        .where(CodigoBarras.producto_id == producto.id, CodigoBarras.tipo == "FABRICA")
    )
    if fabrica:
        raise ErrorMotoStock(
            "TIENE_CODIGO_FABRICA",
            "El producto ya tiene código de fábrica.",
            status_code=409,
        )
    interno = sesion.scalar(
        select(CodigoBarras).where(
            CodigoBarras.producto_id == producto.id, CodigoBarras.tipo == "INTERNO"
        )
    )
    if interno is not None:
        interno.activo = True
        interno.version += 1
        sesion.flush()
        resultado = _serializar_codigo(interno)
    else:
        codigo = CodigoBarras(
            producto_id=producto.id,
            codigo=producto.codigo_interno,
            tipo="INTERNO",
            formato="CODE_128",
            activo=True,
            version=1,
        )
        sesion.add(codigo)
        sesion.flush()
        resultado = _serializar_codigo(codigo)
    producto.version += 1
    producto.actualizado_en = _ahora()
    sesion.flush()
    registrar_auditoria(
        sesion,
        contexto,
        accion="GENERAR_CODIGO",
        entidad="codigo",
        entidad_id=str(resultado["id"]),
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="codigo",
        entidad_id=str(resultado["id"]),
        tipo_cambio="UPSERT",
        version=1,
        contenido=resultado,
    )
    return resultado


def desactivar_codigo(
    contexto: Contexto, op: OperacionComercial, codigo_id: uuid.UUID, datos: VersionEsperada
) -> dict[str, Any]:
    sesion = contexto.sesion
    codigo = sesion.get(CodigoBarras, codigo_id)
    if codigo is None:
        raise ErrorMotoStock("CODIGO_NO_EXISTE", "Código no encontrado.", status_code=404)
    if codigo.version != datos.version_esperada:
        raise ErrorMotoStock("VERSION_OBSOLETA", "El código cambió.", status_code=409)
    otros = sesion.scalar(
        select(func.count())
        .select_from(CodigoBarras)
        .where(
            CodigoBarras.producto_id == codigo.producto_id,
            CodigoBarras.id != codigo.id,
            CodigoBarras.activo.is_(True),
        )
    )
    if not otros:
        raise ErrorMotoStock(
            "UNICA_IDENTIFICACION",
            "El producto quedaría sin código activo.",
            status_code=409,
        )
    anterior = _serializar_codigo(codigo)
    codigo.activo = False
    codigo.version += 1
    codigo.actualizado_en = _ahora()
    sesion.flush()
    resultado = _serializar_codigo(codigo)
    registrar_auditoria(
        sesion,
        contexto,
        accion="DESACTIVAR_CODIGO",
        entidad="codigo",
        entidad_id=str(codigo.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="codigo",
        entidad_id=str(codigo.id),
        tipo_cambio="DESACTIVAR",
        version=codigo.version,
        contenido=resultado,
    )
    return resultado


def _serializar_configuracion(configuracion: ConfiguracionNegocio) -> dict[str, Any]:
    return {
        "nombre_negocio": configuracion.nombre_negocio,
        "moneda": configuracion.moneda,
        "zona_horaria": configuracion.zona_horaria,
        "version": configuracion.version,
    }


def obtener_configuracion(sesion: Session) -> dict[str, Any]:
    configuracion = sesion.get(ConfiguracionNegocio, 1)
    if configuracion is None:
        raise ErrorMotoStock(
            "CONFIGURACION_AUSENTE", "Falta configuración del negocio.", status_code=503
        )
    return _serializar_configuracion(configuracion)


def editar_configuracion(
    contexto: Contexto, op: OperacionComercial, datos: ConfiguracionPatch
) -> dict[str, Any]:
    sesion = contexto.sesion
    configuracion = sesion.execute(
        select(ConfiguracionNegocio)
        .where(ConfiguracionNegocio.id == 1)
        .with_for_update()
        .execution_options(populate_existing=True)
    ).scalar_one_or_none()
    if configuracion is None:
        raise ErrorMotoStock(
            "CONFIGURACION_AUSENTE", "Falta configuración del negocio.", status_code=503
        )
    if configuracion.version != datos.version_esperada:
        raise ErrorMotoStock(
            "VERSION_OBSOLETA",
            "La configuración cambió; recarga antes de editar.",
            status_code=409,
            detalles={"version": configuracion.version},
        )
    anterior = _serializar_configuracion(configuracion)
    if datos.nombre_negocio is not None:
        configuracion.nombre_negocio = datos.nombre_negocio.strip()
    configuracion.version += 1
    sesion.flush()
    resultado = _serializar_configuracion(configuracion)
    registrar_auditoria(
        sesion,
        contexto,
        accion="EDITAR_CONFIGURACION",
        entidad="configuracion_negocio",
        entidad_id=str(configuracion.id),
        valor_anterior=anterior,
        valor_nuevo=resultado,
        operacion_id=op.clave,
    )
    registrar_cambio(
        sesion,
        op.control_actual,
        operacion_id=op.clave,
        grupo_id=op.grupo_id,
        entidad="configuracion",
        entidad_id=str(configuracion.id),
        tipo_cambio="UPSERT",
        version=configuracion.version,
        contenido=resultado,
    )
    return resultado
