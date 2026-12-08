"""Rutas de inventario, kardex y conteos."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query, status
from pydantic import BaseModel

from app.core.operaciones import (
    CabecerasComerciales,
    Contexto,
    OperacionComercial,
    exigir_headers_comerciales,
    obtener_contexto,
)
from app.modules.inventory import service
from app.modules.inventory.schemas import (
    AjusteAlta,
    ConteoAlta,
    ConteoCancelar,
    ConteoConfirmar,
    ConteoDetallePatch,
    ConteoRespuesta,
    ConteosLista,
    EntradaAlta,
    InventarioLista,
    KardexLista,
    OperacionesLista,
    OperacionRespuesta,
    RevertirAlta,
    SalidaAlta,
)

router = APIRouter(tags=["inventario"])
Headers = Annotated[CabecerasComerciales, Depends(exigir_headers_comerciales)]
Ctx = Annotated[Contexto, Depends(obtener_contexto)]


def _m[Modelo: BaseModel](clase: type[Modelo], datos: dict[str, Any]) -> Modelo:
    return clase.model_validate(datos)


def _op(
    contexto: Contexto, headers: CabecerasComerciales, tipo: str, contenido: dict[str, Any]
) -> OperacionComercial:
    return OperacionComercial(
        contexto,
        headers.clave,
        headers.version,
        tipo,
        contenido,
        generacion=headers.generacion,
        validar_fecha=True,
    )


@router.get("/inventario", response_model=InventarioLista, summary="Listar stock")
def listar_inventario(
    contexto: Ctx,
    buscar: str | None = None,
    categoria_id: uuid.UUID | None = None,
    stock_bajo: bool | None = None,
    agotado: bool | None = None,
    activo: bool | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> InventarioLista:
    items, siguiente = service.listar_inventario(
        contexto.sesion,
        buscar=buscar,
        categoria_id=categoria_id,
        stock_bajo=stock_bajo,
        agotado=agotado,
        activo=activo,
        limite=limite,
        cursor=cursor,
    )
    return InventarioLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.get("/inventario/alertas", response_model=InventarioLista, summary="Stock bajo o agotado")
def listar_alertas(
    contexto: Ctx,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> InventarioLista:
    items, siguiente = service.listar_alertas(contexto.sesion, limite=limite, cursor=cursor)
    return InventarioLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.post(
    "/inventario/entradas",
    response_model=OperacionRespuesta,
    status_code=status.HTTP_201_CREATED,
    summary="Registrar entrada de stock",
)
def registrar_entrada(datos: EntradaAlta, contexto: Ctx, headers: Headers) -> OperacionRespuesta:
    with _op(contexto, headers, "ENTRADA", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(OperacionRespuesta, op.resultado_repetido)
        resultado = service.registrar_entrada(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(OperacionRespuesta, resultado)


@router.post(
    "/inventario/salidas",
    response_model=OperacionRespuesta,
    status_code=status.HTTP_201_CREATED,
    summary="Registrar salida no comercial",
)
def registrar_salida(datos: SalidaAlta, contexto: Ctx, headers: Headers) -> OperacionRespuesta:
    with _op(contexto, headers, "SALIDA", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(OperacionRespuesta, op.resultado_repetido)
        resultado = service.registrar_salida(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(OperacionRespuesta, resultado)


@router.post(
    "/inventario/ajustes",
    response_model=OperacionRespuesta,
    status_code=status.HTTP_201_CREATED,
    summary="Registrar ajuste justificado",
)
def registrar_ajuste(datos: AjusteAlta, contexto: Ctx, headers: Headers) -> OperacionRespuesta:
    with _op(contexto, headers, "AJUSTE", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(OperacionRespuesta, op.resultado_repetido)
        resultado = service.registrar_ajuste(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(OperacionRespuesta, resultado)


@router.get("/inventario/operaciones", response_model=OperacionesLista)
def listar_operaciones(
    contexto: Ctx,
    tipo: str | None = None,
    desde: datetime | None = None,
    hasta: datetime | None = None,
    producto_id: uuid.UUID | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> OperacionesLista:
    items, siguiente = service.listar_operaciones(
        contexto.sesion,
        tipo=tipo,
        desde=desde,
        hasta=hasta,
        producto_id=producto_id,
        limite=limite,
        cursor=cursor,
    )
    return OperacionesLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.get("/inventario/operaciones/{operacion_id}", response_model=OperacionRespuesta)
def obtener_operacion(operacion_id: uuid.UUID, contexto: Ctx) -> OperacionRespuesta:
    return _m(OperacionRespuesta, service.obtener_operacion(contexto.sesion, operacion_id))


@router.post("/inventario/operaciones/{operacion_id}/revertir", response_model=OperacionRespuesta)
def revertir_operacion(
    operacion_id: uuid.UUID, datos: RevertirAlta, contexto: Ctx, headers: Headers
) -> OperacionRespuesta:
    contenido = {"operacion_id": str(operacion_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "REVERTIR_OPERACION", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(OperacionRespuesta, op.resultado_repetido)
        resultado = service.revertir_operacion(contexto, op, operacion_id, datos)
        op.registrar_exito(resultado)
    return _m(OperacionRespuesta, resultado)


@router.get("/productos/{producto_id}/kardex", response_model=KardexLista)
def kardex(
    producto_id: uuid.UUID,
    contexto: Ctx,
    desde: datetime | None = None,
    hasta: datetime | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> KardexLista:
    items, siguiente = service.kardex(
        contexto.sesion,
        producto_id,
        desde=desde,
        hasta=hasta,
        limite=limite,
        cursor=cursor,
    )
    return KardexLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.post(
    "/inventario/conteos",
    response_model=ConteoRespuesta,
    status_code=status.HTTP_201_CREATED,
)
def crear_conteo(datos: ConteoAlta, contexto: Ctx, headers: Headers) -> ConteoRespuesta:
    with _op(contexto, headers, "INICIAR_CONTEO", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(ConteoRespuesta, op.resultado_repetido)
        resultado = service.crear_conteo(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(ConteoRespuesta, resultado)


@router.get("/inventario/conteos", response_model=ConteosLista)
def listar_conteos(
    contexto: Ctx,
    estado: str | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> ConteosLista:
    items, siguiente = service.listar_conteos(
        contexto.sesion, estado=estado, limite=limite, cursor=cursor
    )
    return ConteosLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.get("/inventario/conteos/{conteo_id}", response_model=ConteoRespuesta)
def obtener_conteo(conteo_id: uuid.UUID, contexto: Ctx) -> ConteoRespuesta:
    return _m(ConteoRespuesta, service.obtener_conteo(contexto.sesion, conteo_id))


@router.patch("/inventario/conteos/{conteo_id}/detalles", response_model=ConteoRespuesta)
def editar_detalles(
    conteo_id: uuid.UUID,
    datos: ConteoDetallePatch,
    contexto: Ctx,
    headers: Headers,
) -> ConteoRespuesta:
    contenido = {"conteo_id": str(conteo_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "EDITAR_CONTEO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(ConteoRespuesta, op.resultado_repetido)
        resultado = service.editar_detalles(contexto, op, conteo_id, datos)
        op.registrar_exito(resultado)
    return _m(ConteoRespuesta, resultado)


@router.post("/inventario/conteos/{conteo_id}/confirmar", response_model=ConteoRespuesta)
def confirmar_conteo(
    conteo_id: uuid.UUID,
    datos: ConteoConfirmar,
    contexto: Ctx,
    headers: Headers,
) -> ConteoRespuesta:
    contenido = {"conteo_id": str(conteo_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "CONFIRMAR_CONTEO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(ConteoRespuesta, op.resultado_repetido)
        resultado = service.confirmar_conteo(contexto, op, conteo_id, datos)
        op.registrar_exito(resultado)
    return _m(ConteoRespuesta, resultado)


@router.post("/inventario/conteos/{conteo_id}/cancelar", response_model=ConteoRespuesta)
def cancelar_conteo(
    conteo_id: uuid.UUID,
    datos: ConteoCancelar,
    contexto: Ctx,
    headers: Headers,
) -> ConteoRespuesta:
    contenido = {"conteo_id": str(conteo_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "CANCELAR_CONTEO", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(ConteoRespuesta, op.resultado_repetido)
        resultado = service.cancelar_conteo(contexto, op, conteo_id, datos)
        op.registrar_exito(resultado)
    return _m(ConteoRespuesta, resultado)
