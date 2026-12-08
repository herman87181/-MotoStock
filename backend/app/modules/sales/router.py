"""Rutas de ventas, anulaciones y devoluciones."""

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
from app.modules.sales import service
from app.modules.sales.schemas import (
    AnulacionAlta,
    DevolucionAlta,
    DevolucionesLista,
    DevolucionRespuesta,
    VentaAlta,
    VentaRespuesta,
    VentasLista,
)

router = APIRouter(tags=["ventas"])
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


@router.post(
    "/ventas",
    response_model=VentaRespuesta,
    status_code=status.HTTP_201_CREATED,
    summary="Registrar venta confirmada",
)
def registrar_venta(datos: VentaAlta, contexto: Ctx, headers: Headers) -> VentaRespuesta:
    with _op(contexto, headers, "REGISTRAR_VENTA", datos.model_dump(mode="json")) as op:
        if op.resultado_repetido is not None:
            return _m(VentaRespuesta, op.resultado_repetido)
        resultado = service.registrar_venta(contexto, op, datos)
        op.registrar_exito(resultado)
    return _m(VentaRespuesta, resultado)


@router.get("/ventas", response_model=VentasLista, summary="Listar ventas")
def listar_ventas(
    contexto: Ctx,
    desde: datetime | None = None,
    hasta: datetime | None = None,
    producto_id: uuid.UUID | None = None,
    metodo: str | None = None,
    estado: str | None = None,
    limite: Annotated[int, Query(ge=1, le=200)] = 50,
    cursor: str | None = None,
) -> VentasLista:
    items, siguiente = service.listar_ventas(
        contexto.sesion,
        desde=desde,
        hasta=hasta,
        producto_id=producto_id,
        metodo=metodo,
        estado=estado,
        limite=limite,
        cursor=cursor,
    )
    return VentasLista.model_validate({"items": items, "siguiente_cursor": siguiente})


@router.get("/ventas/{venta_id}", response_model=VentaRespuesta)
def obtener_venta(venta_id: uuid.UUID, contexto: Ctx) -> VentaRespuesta:
    return _m(VentaRespuesta, service.obtener_venta(contexto.sesion, venta_id))


@router.post("/ventas/{venta_id}/anular", response_model=DevolucionRespuesta)
def anular_venta(
    venta_id: uuid.UUID, datos: AnulacionAlta, contexto: Ctx, headers: Headers
) -> DevolucionRespuesta:
    contenido = {"venta_id": str(venta_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "ANULAR_VENTA", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(DevolucionRespuesta, op.resultado_repetido)
        resultado = service.anular_venta(contexto, op, venta_id, datos)
        op.registrar_exito(resultado)
    return _m(DevolucionRespuesta, resultado)


@router.post(
    "/ventas/{venta_id}/devoluciones",
    response_model=DevolucionRespuesta,
    status_code=status.HTTP_201_CREATED,
)
def registrar_devolucion(
    venta_id: uuid.UUID,
    datos: DevolucionAlta,
    contexto: Ctx,
    headers: Headers,
) -> DevolucionRespuesta:
    contenido = {"venta_id": str(venta_id), **datos.model_dump(mode="json")}
    with _op(contexto, headers, "REGISTRAR_DEVOLUCION", contenido) as op:
        if op.resultado_repetido is not None:
            return _m(DevolucionRespuesta, op.resultado_repetido)
        resultado = service.registrar_devolucion(contexto, op, venta_id, datos)
        op.registrar_exito(resultado)
    return _m(DevolucionRespuesta, resultado)


@router.get("/ventas/{venta_id}/devoluciones", response_model=DevolucionesLista)
def listar_devoluciones(venta_id: uuid.UUID, contexto: Ctx) -> DevolucionesLista:
    items = service.listar_devoluciones_venta(contexto.sesion, venta_id)
    return DevolucionesLista.model_validate({"items": items})


@router.get("/devoluciones/{devolucion_id}", response_model=DevolucionRespuesta)
def obtener_devolucion(devolucion_id: uuid.UUID, contexto: Ctx) -> DevolucionRespuesta:
    return _m(
        DevolucionRespuesta,
        service.obtener_devolucion(contexto.sesion, devolucion_id),
    )
