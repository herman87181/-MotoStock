"""Rutas de catálogo, categorías y códigos."""

from __future__ import annotations

import uuid
from typing import Annotated, Any

from app.core.operaciones import (
    CabecerasComerciales,
    Contexto,
    OperacionComercial,
    exigir_headers_comerciales,
    obtener_contexto,
)
from app.modules.products import service
from app.modules.products.schemas import (
    BusquedaCodigoRespuesta,
    CategoriaAlta,
    CategoriaPatch,
    CategoriaRespuesta,
    CategoriasLista,
    CodigoAlta,
    CodigoRespuesta,
    CodigosLista,
    ConfiguracionPatch,
    ConfiguracionRespuesta,
    ProductoAlta,
    ProductoPatch,
    ProductoRespuesta,
    ProductosLista,
    VersionEsperada,
)
from fastapi import APIRouter, Depends, Query, status
from pydantic import BaseModel

router = APIRouter(tags=["catálogo"])
Headers = Annotated[CabecerasComerciales, Depends(exigir_headers_comerciales)]
Ctx = Annotated[Contexto, Depends(obtener_contexto)]


def _m[Modelo: BaseModel](clase: type[Modelo], datos: dict[str, Any]) -> Modelo:
    return clase.model_validate(datos)


def _nueva_operacion(
    contexto: Contexto, headers: CabecerasComerciales, tipo: str, contenido: dict[str, Any]
) -> OperacionComercial:
    return OperacionComercial(
        contexto, headers.clave, headers.version, tipo, contenido, generacion=headers.generacion
    )


@router.get("/categorias", response_model=CategoriasLista, summary="Listar categorías")
def listar_categorias(
    contexto: Ctx,
    buscar: str | None = None,
    activo: bool | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> CategoriasLista:
    items, siguiente = service.listar_categorias(
        contexto.sesion, buscar=buscar, activo=activo, limite=limite, cursor=cursor
    )
    return CategoriasLista(
        items=[_m(CategoriaRespuesta, i) for i in items], siguiente_cursor=siguiente
    )


@router.post("/categorias", response_model=CategoriaRespuesta, status_code=status.HTTP_201_CREATED)
def crear_categoria(datos: CategoriaAlta, contexto: Ctx, headers: Headers) -> CategoriaRespuesta:
    with _nueva_operacion(
        contexto, headers, "CREAR_CATEGORIA", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(CategoriaRespuesta, op.resultado_repetido)
        resultado = service.crear_categoria(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(CategoriaRespuesta, resultado)


@router.patch("/categorias/{categoria_id}", response_model=CategoriaRespuesta)
def editar_categoria(
    categoria_id: uuid.UUID,
    datos: CategoriaPatch,
    contexto: Ctx,
    headers: Headers,
) -> CategoriaRespuesta:
    with _nueva_operacion(
        contexto, headers, "EDITAR_CATEGORIA", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(CategoriaRespuesta, op.resultado_repetido)
        resultado = service.editar_categoria(contexto, op, categoria_id, datos)
        op.registrar_exito(resultado)
    return _m(CategoriaRespuesta, resultado)


@router.post("/categorias/{categoria_id}/desactivar", response_model=CategoriaRespuesta)
def desactivar_categoria(
    categoria_id: uuid.UUID,
    datos: VersionEsperada,
    contexto: Ctx,
    headers: Headers,
) -> CategoriaRespuesta:
    with _nueva_operacion(
        contexto, headers, "DESACTIVAR_CATEGORIA", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(CategoriaRespuesta, op.resultado_repetido)
        resultado = service.desactivar_categoria(contexto, op, categoria_id, datos)
        op.registrar_exito(resultado)
    return _m(CategoriaRespuesta, resultado)


@router.get("/productos", response_model=ProductosLista, summary="Listar productos")
def listar_productos(
    contexto: Ctx,
    buscar: str | None = None,
    categoria_id: uuid.UUID | None = None,
    activo: bool | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> ProductosLista:
    items, siguiente = service.listar_productos(
        contexto.sesion,
        buscar=buscar,
        categoria_id=categoria_id,
        activo=activo,
        limite=limite,
        cursor=cursor,
    )
    return ProductosLista(
        items=[_m(ProductoRespuesta, i) for i in items], siguiente_cursor=siguiente
    )


@router.post("/productos", response_model=ProductoRespuesta, status_code=status.HTTP_201_CREATED)
def crear_producto(datos: ProductoAlta, contexto: Ctx, headers: Headers) -> ProductoRespuesta:
    with _nueva_operacion(contexto, headers, "CREAR_PRODUCTO", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(ProductoRespuesta, op.resultado_repetido)
        resultado = service.crear_producto(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(ProductoRespuesta, resultado)


@router.get("/productos/{producto_id}", response_model=ProductoRespuesta)
def obtener_producto(producto_id: uuid.UUID, contexto: Ctx) -> ProductoRespuesta:
    return _m(ProductoRespuesta, service.obtener_producto(contexto.sesion, producto_id))


@router.patch("/productos/{producto_id}", response_model=ProductoRespuesta)
def editar_producto(
    producto_id: uuid.UUID, datos: ProductoPatch, contexto: Ctx, headers: Headers
) -> ProductoRespuesta:
    with _nueva_operacion(
        contexto, headers, "EDITAR_PRODUCTO", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(ProductoRespuesta, op.resultado_repetido)
        resultado = service.editar_producto(contexto, op, producto_id, datos)
        op.registrar_exito(resultado)
    return _m(ProductoRespuesta, resultado)


@router.post("/productos/{producto_id}/desactivar", response_model=ProductoRespuesta)
def desactivar_producto(
    producto_id: uuid.UUID, datos: VersionEsperada, contexto: Ctx, headers: Headers
) -> ProductoRespuesta:
    with _nueva_operacion(
        contexto, headers, "DESACTIVAR_PRODUCTO", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(ProductoRespuesta, op.resultado_repetido)
        resultado = service.cambiar_activo_producto(contexto, op, producto_id, datos, activar=False)
        op.registrar_exito(resultado)
    return _m(ProductoRespuesta, resultado)


@router.post("/productos/{producto_id}/activar", response_model=ProductoRespuesta)
def activar_producto(
    producto_id: uuid.UUID, datos: VersionEsperada, contexto: Ctx, headers: Headers
) -> ProductoRespuesta:
    with _nueva_operacion(
        contexto, headers, "ACTIVAR_PRODUCTO", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(ProductoRespuesta, op.resultado_repetido)
        resultado = service.cambiar_activo_producto(contexto, op, producto_id, datos, activar=True)
        op.registrar_exito(resultado)
    return _m(ProductoRespuesta, resultado)


@router.get("/productos/{producto_id}/codigos", response_model=CodigosLista)
def listar_codigos(
    producto_id: uuid.UUID, contexto: Ctx, activo: bool | None = None
) -> CodigosLista:
    items = service.listar_codigos(contexto.sesion, producto_id, activo)
    return CodigosLista(items=[_m(CodigoRespuesta, i) for i in items])


@router.post(
    "/productos/{producto_id}/codigos",
    response_model=CodigoRespuesta,
    status_code=status.HTTP_201_CREATED,
)
def asociar_codigo(
    producto_id: uuid.UUID, datos: CodigoAlta, contexto: Ctx, headers: Headers
) -> CodigoRespuesta:
    contenido = {"producto_id": str(producto_id), **datos.model_dump(mode="json")}
    with _nueva_operacion(contexto, headers, "ASOCIAR_CODIGO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(CodigoRespuesta, op.resultado_repetido)
        resultado = service.asociar_codigo(contexto, op, producto_id, datos)
        op.registrar_exito(resultado)
    return _m(CodigoRespuesta, resultado)


@router.post("/productos/{producto_id}/codigos/generar", response_model=CodigoRespuesta)
def generar_codigo(
    producto_id: uuid.UUID, datos: VersionEsperada, contexto: Ctx, headers: Headers
) -> CodigoRespuesta:
    contenido = {"producto_id": str(producto_id), **datos.model_dump(mode="json")}
    with _nueva_operacion(contexto, headers, "GENERAR_CODIGO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(CodigoRespuesta, op.resultado_repetido)
        resultado = service.generar_codigo_interno(contexto, op, producto_id, datos)
        op.registrar_exito(resultado)
    return _m(CodigoRespuesta, resultado)


@router.get("/codigos/buscar", response_model=BusquedaCodigoRespuesta)
def buscar_codigo(
    contexto: Ctx, codigo: Annotated[str, Query(min_length=1, max_length=128)]
) -> BusquedaCodigoRespuesta:
    resultado = service.buscar_por_codigo(contexto.sesion, codigo)
    return BusquedaCodigoRespuesta(
        producto=_m(ProductoRespuesta, resultado["producto"]),
        codigo=_m(CodigoRespuesta, resultado["codigo"]),
    )


@router.post("/codigos/{codigo_id}/desactivar", response_model=CodigoRespuesta)
def desactivar_codigo(
    codigo_id: uuid.UUID, datos: VersionEsperada, contexto: Ctx, headers: Headers
) -> CodigoRespuesta:
    contenido = {"codigo_id": str(codigo_id), **datos.model_dump(mode="json")}
    with _nueva_operacion(contexto, headers, "DESACTIVAR_CODIGO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(CodigoRespuesta, op.resultado_repetido)
        resultado = service.desactivar_codigo(contexto, op, codigo_id, datos)
        op.registrar_exito(resultado)
    return _m(CodigoRespuesta, resultado)


@router.get(
    "/configuracion",
    response_model=ConfiguracionRespuesta,
    summary="Configuración del negocio",
)
def configuracion(contexto: Ctx) -> ConfiguracionRespuesta:
    return ConfiguracionRespuesta.model_validate(service.obtener_configuracion(contexto.sesion))


@router.patch(
    "/configuracion",
    response_model=ConfiguracionRespuesta,
    summary="Editar configuración",
)
def editar_configuracion(
    datos: ConfiguracionPatch, contexto: Ctx, headers: Headers
) -> ConfiguracionRespuesta:
    with _nueva_operacion(
        contexto, headers, "EDITAR_CONFIGURACION", datos.model_dump(mode="json")
    ) as op:
        if op.resultado_repetido is not None:
            return _m(ConfiguracionRespuesta, op.resultado_repetido)
        resultado = service.editar_configuracion(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(ConfiguracionRespuesta, resultado)
