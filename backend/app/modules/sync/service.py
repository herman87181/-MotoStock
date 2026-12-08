"""Push, pull, bootstrap y conflictos del protocolo offline."""

from __future__ import annotations

import json
import uuid
from datetime import UTC, datetime, timedelta
from typing import Any

from pydantic import ValidationError
from sqlalchemy import String, cast, func, select, text
from sqlalchemy.orm import Session

from app.core.db import get_session_factory
from app.core.errors import ErrorMotoStock
from app.core.operaciones import (
    Contexto,
    ErrorAutoridad,
    OperacionComercial,
    bloquear_control,
    hash_operacion,
    registrar_auditoria,
)
from app.models.audit import ConfiguracionNegocio
from app.models.auth import Dispositivo
from app.models.catalog import Categoria, Producto
from app.models.control import ControlOperativo
from app.models.sync import CambioSincronizacion, OperacionSincronizacion
from app.modules.inventory import service as inventory_service
from app.modules.inventory.schemas import (
    ConteoAlta,
    ConteoCancelar,
    ConteoConfirmar,
    ConteoDetallePatch,
    EntradaAlta,
)
from app.modules.products import service as products_service
from app.modules.products.schemas import (
    CategoriaAlta,
    CategoriaPatch,
    CodigoAlta,
    ProductoAlta,
    ProductoPatch,
    VersionEsperada,
)
from app.modules.sales import service as sales_service
from app.modules.sales.schemas import VentaAlta
from app.modules.sync.schemas import (
    BootstrapRespuesta,
    ConflictoItem,
    ConflictosLista,
    ErrorOperacion,
    EstadoSyncRespuesta,
    GrupoCambios,
    OperacionPush,
    PullRespuesta,
    ReciboRespuesta,
    ResultadoOperacion,
)

TIPOS_PERMITIDOS = {
    "CREAR_CATEGORIA",
    "EDITAR_CATEGORIA",
    "DESACTIVAR_CATEGORIA",
    "CREAR_PRODUCTO",
    "EDITAR_PRODUCTO",
    "DESACTIVAR_PRODUCTO",
    "ACTIVAR_PRODUCTO",
    "ASOCIAR_CODIGO",
    "GENERAR_CODIGO",
    "DESACTIVAR_CODIGO",
    "ENTRADA",
    "INICIAR_CONTEO",
    "EDITAR_CONTEO",
    "CONFIRMAR_CONTEO",
    "CANCELAR_CONTEO",
    "REGISTRAR_VENTA",
}


def _ahora() -> datetime:
    return datetime.now(UTC)


def _json_plano(valor: Any) -> Any:
    """Normaliza la respuesta comercial a primitivas JSON estables."""
    return json.loads(json.dumps(valor, default=str, ensure_ascii=False))


def _sin_claves(contenido: dict[str, Any], *claves: str) -> dict[str, Any]:
    return {k: v for k, v in contenido.items() if k not in claves}


def _recurso(contenido: dict[str, Any], clave: str = "id") -> uuid.UUID:
    valor = contenido.get(clave)
    if valor is None:
        raise ErrorMotoStock(
            "CONTENIDO_INVALIDO",
            f"Falta {clave} en el contenido de la operación.",
            status_code=422,
        )
    try:
        return uuid.UUID(str(valor))
    except ValueError as exc:
        raise ErrorMotoStock(
            "CONTENIDO_INVALIDO", f"{clave} debe ser UUID.", status_code=422
        ) from exc


def _ejecutar(
    contexto: Contexto,
    op: OperacionComercial,
    tipo: str,
    contenido: dict[str, Any],
) -> dict[str, Any]:
    if tipo == "CREAR_CATEGORIA":
        return products_service.crear_categoria(
            contexto, op, CategoriaAlta.model_validate(contenido)
        )
    if tipo == "EDITAR_CATEGORIA":
        return products_service.editar_categoria(
            contexto,
            op,
            _recurso(contenido),
            CategoriaPatch.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "DESACTIVAR_CATEGORIA":
        return products_service.desactivar_categoria(
            contexto,
            op,
            _recurso(contenido),
            VersionEsperada.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "CREAR_PRODUCTO":
        return products_service.crear_producto(contexto, op, ProductoAlta.model_validate(contenido))
    if tipo == "EDITAR_PRODUCTO":
        return products_service.editar_producto(
            contexto,
            op,
            _recurso(contenido),
            ProductoPatch.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo in {"DESACTIVAR_PRODUCTO", "ACTIVAR_PRODUCTO"}:
        return products_service.cambiar_activo_producto(
            contexto,
            op,
            _recurso(contenido),
            VersionEsperada.model_validate(_sin_claves(contenido, "id")),
            activar=tipo == "ACTIVAR_PRODUCTO",
        )
    if tipo == "ASOCIAR_CODIGO":
        return products_service.asociar_codigo(
            contexto,
            op,
            _recurso(contenido, "producto_id"),
            CodigoAlta.model_validate(_sin_claves(contenido, "producto_id")),
        )
    if tipo == "GENERAR_CODIGO":
        return products_service.generar_codigo_interno(
            contexto,
            op,
            _recurso(contenido, "producto_id"),
            VersionEsperada.model_validate(_sin_claves(contenido, "producto_id")),
        )
    if tipo == "DESACTIVAR_CODIGO":
        return products_service.desactivar_codigo(
            contexto,
            op,
            _recurso(contenido),
            VersionEsperada.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "ENTRADA":
        return inventory_service.registrar_entrada(
            contexto, op, EntradaAlta.model_validate(contenido)
        )
    if tipo == "INICIAR_CONTEO":
        return inventory_service.crear_conteo(contexto, op, ConteoAlta.model_validate(contenido))
    if tipo == "EDITAR_CONTEO":
        return inventory_service.editar_detalles(
            contexto,
            op,
            _recurso(contenido),
            ConteoDetallePatch.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "CONFIRMAR_CONTEO":
        return inventory_service.confirmar_conteo(
            contexto,
            op,
            _recurso(contenido),
            ConteoConfirmar.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "CANCELAR_CONTEO":
        return inventory_service.cancelar_conteo(
            contexto,
            op,
            _recurso(contenido),
            ConteoCancelar.model_validate(_sin_claves(contenido, "id")),
        )
    if tipo == "REGISTRAR_VENTA":
        return sales_service.registrar_venta(
            contexto,
            op,
            VentaAlta.model_validate(contenido),
            validar_precio=False,
        )
    raise ErrorMotoStock(
        "TIPO_NO_PERMITIDO", "Tipo de operación no permitido offline.", status_code=422
    )


def _max_secuencia(sesion: Session, dispositivo_id: uuid.UUID, version: int) -> int:
    maximo = sesion.scalar(
        select(func.max(OperacionSincronizacion.secuencia_local)).where(
            OperacionSincronizacion.dispositivo_id == dispositivo_id,
            OperacionSincronizacion.version_control == version,
        )
    )
    return int(maximo or 0)


def _cursor(sesion: Session) -> int:
    return int(sesion.scalar(select(ControlOperativo.ultimo_cursor)) or 0)


def _error_dict(exc: ErrorMotoStock) -> dict[str, Any]:
    return {
        "codigo": exc.codigo,
        "mensaje": exc.mensaje,
        "detalles": exc.detalles,
    }


def _guardar_conflicto(
    sesion: Session,
    contexto: Contexto,
    datos: OperacionPush,
    error: ErrorOperacion,
) -> None:
    """Conserva la operación original con su causa; bloquea la cola hasta resolverla."""
    sesion.add(
        OperacionSincronizacion(
            id=datos.id,
            dispositivo_id=contexto.dispositivo.id,
            tipo_operacion=datos.tipo,
            secuencia_local=datos.secuencia_local,
            version_control=datos.version_control,
            contenido=datos.contenido,
            hash_contenido=hash_operacion(datos.tipo, datos.contenido, datos.version_control),
            estado="CONFLICTO",
            error_codigo=error.codigo,
            error_detalle=_json_plano(error.detalles),
            creado_en_dispositivo=datos.fecha_dispositivo,
            procesado_en=_ahora(),
        )
    )
    sesion.commit()


def _error_payload(exc: ValidationError) -> ErrorOperacion:
    errores = exc.errors(include_url=False, include_input=False, include_context=False)
    return ErrorOperacion(
        codigo="PAYLOAD_INVALIDO",
        mensaje="El contenido no cumple el esquema del tipo de operación.",
        detalles={"errores": _json_plano(errores)},
    )


def _hay_conflicto_abierto(sesion: Session, dispositivo_id: uuid.UUID) -> bool:
    return (
        sesion.scalar(
            select(OperacionSincronizacion.id)
            .where(
                OperacionSincronizacion.dispositivo_id == dispositivo_id,
                OperacionSincronizacion.estado == "CONFLICTO",
            )
            .limit(1)
        )
        is not None
    )


def _guardar_rechazo(
    sesion: Session,
    contexto: Contexto,
    datos: OperacionPush,
    codigo: str,
    mensaje: str,
) -> None:
    sesion.add(
        OperacionSincronizacion(
            id=datos.id,
            dispositivo_id=contexto.dispositivo.id,
            tipo_operacion=datos.tipo,
            secuencia_local=datos.secuencia_local,
            version_control=datos.version_control,
            contenido=datos.contenido,
            hash_contenido=hash_operacion(datos.tipo, datos.contenido, datos.version_control),
            estado="RECHAZADA",
            error_codigo=codigo,
            error_detalle={"mensaje": mensaje},
            creado_en_dispositivo=datos.fecha_dispositivo,
            procesado_en=_ahora(),
        )
    )
    sesion.commit()


def push(contexto: Contexto, operaciones: list[OperacionPush]) -> dict[str, Any]:
    sesion = contexto.sesion
    if contexto.dispositivo.tipo != "MOBILE":
        raise ErrorMotoStock("SOLO_MOVIL", "Solo el móvil usa el outbox offline.", status_code=403)
    resultados: list[dict[str, Any]] = []
    detener = False
    for datos in operaciones:
        if detener:
            break
        control = bloquear_control(sesion)
        recibo = sesion.get(OperacionSincronizacion, datos.id)
        if recibo is not None:
            if (
                recibo.dispositivo_id != contexto.dispositivo.id
                or recibo.tipo_operacion != datos.tipo
                or recibo.hash_contenido
                != hash_operacion(datos.tipo, datos.contenido, datos.version_control)
            ):
                raise ErrorMotoStock(
                    "IDEMPOTENCIA_CONFLICTO",
                    "La operación ya existe con otro contenido.",
                    status_code=409,
                )
            estado = recibo.estado
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado=estado,  # type: ignore[arg-type]
                    resultado=recibo.resultado,
                    error=(
                        ErrorOperacion.model_validate(
                            {
                                "codigo": recibo.error_codigo or "CONFLICTO",
                                "mensaje": "Operación en conflicto.",
                                "detalles": recibo.error_detalle or {},
                            }
                        )
                        if estado == "CONFLICTO"
                        else None
                    ),
                    cursor_final=control.ultimo_cursor,
                ).model_dump()
            )
            if estado != "PROCESADA":
                detener = True
            continue
        if _hay_conflicto_abierto(sesion, contexto.dispositivo.id):
            # docs/07 paso 2: una operación en conflicto bloquea el avance de la cola.
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="NO_PROCESADA",
                    error=ErrorOperacion(
                        codigo="CONFLICTO_PENDIENTE",
                        mensaje="Resuelve el conflicto pendiente antes de continuar.",
                        detalles={},
                    ),
                    cursor_final=control.ultimo_cursor,
                ).model_dump()
            )
            detener = True
            continue
        if datos.tipo not in TIPOS_PERMITIDOS:
            _guardar_rechazo(
                sesion,
                contexto,
                datos,
                "TIPO_NO_PERMITIDO",
                "Tipo de operación no permitido offline.",
            )
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="RECHAZADA",
                    error=ErrorOperacion(
                        codigo="TIPO_NO_PERMITIDO",
                        mensaje="Tipo no permitido.",
                        detalles={},
                    ),
                    cursor_final=_cursor(sesion),
                ).model_dump()
            )
            detener = True
            continue
        esperada = _max_secuencia(sesion, contexto.dispositivo.id, datos.version_control) + 1
        if datos.secuencia_local != esperada:
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="NO_PROCESADA",
                    error=ErrorOperacion(
                        codigo="SECUENCIA_NO_ESPERADA",
                        mensaje="La secuencia local no es la siguiente esperada.",
                        detalles={"esperada": esperada},
                    ),
                    cursor_final=control.ultimo_cursor,
                ).model_dump()
            )
            detener = True
            continue
        try:
            with OperacionComercial(
                contexto,
                datos.id,
                datos.version_control,
                datos.tipo,
                datos.contenido,
                generacion=datos.generacion_servidor,
                secuencia_local=datos.secuencia_local,
            ) as op:
                if op.resultado_repetido is not None:
                    resultado = op.resultado_repetido
                else:
                    resultado = _json_plano(_ejecutar(contexto, op, datos.tipo, datos.contenido))
                    op.registrar_exito(resultado)
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="PROCESADA",
                    resultado=resultado,
                    cursor_final=_cursor(sesion),
                ).model_dump()
            )
        except ErrorAutoridad as exc:
            # Fencing: sin recibo y sin consumir secuencia; la operación sigue en la
            # cola del cliente para conciliación (ADR-0003).
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="NO_PROCESADA",
                    error=ErrorOperacion.model_validate(_error_dict(exc)),
                    cursor_final=_cursor(sesion),
                ).model_dump()
            )
            detener = True
        except (ErrorMotoStock, ValidationError) as exc:
            error = (
                _error_payload(exc)
                if isinstance(exc, ValidationError)
                else ErrorOperacion.model_validate(_error_dict(exc))
            )
            _guardar_conflicto(sesion, contexto, datos, error)
            resultados.append(
                ResultadoOperacion(
                    id=datos.id,
                    estado="CONFLICTO",
                    error=error,
                    cursor_final=_cursor(sesion),
                ).model_dump()
            )
            detener = True
        except Exception:
            sesion.rollback()
            raise
    return {
        "resultados": resultados,
        "cursor_actual": _cursor(sesion),
    }


def pull(sesion: Session, *, cursor: int, limite_grupos: int) -> dict[str, Any]:
    if limite_grupos < 1 or limite_grupos > 100:
        raise ErrorMotoStock(
            "LIMITE_INVALIDO", "limite_grupos debe estar entre 1 y 100.", status_code=422
        )
    ultimo_cursor = _cursor(sesion)
    grupo_ids = list(
        sesion.scalars(
            select(CambioSincronizacion.grupo_id)
            .where(CambioSincronizacion.id > cursor)
            .group_by(CambioSincronizacion.grupo_id)
            .order_by(func.min(CambioSincronizacion.id))
            .limit(limite_grupos)
        ).all()
    )
    grupos: list[dict[str, Any]] = []
    maximo = cursor
    if grupo_ids:
        filas = list(
            sesion.scalars(
                select(CambioSincronizacion)
                .where(
                    CambioSincronizacion.id > cursor,
                    CambioSincronizacion.grupo_id.in_(grupo_ids),
                )
                .order_by(CambioSincronizacion.id)
            ).all()
        )
        por_grupo: dict[uuid.UUID, list[CambioSincronizacion]] = {}
        for cambio in filas:
            por_grupo.setdefault(cambio.grupo_id, []).append(cambio)
            maximo = max(maximo, cambio.id)
        for grupo_id in grupo_ids:
            cambios = por_grupo.get(grupo_id, [])
            if not cambios:
                continue
            grupos.append(
                {
                    "grupo_id": grupo_id,
                    "cursor_final": max(c.id for c in cambios),
                    "cambios": [
                        {
                            "cursor": c.id,
                            "entidad": c.entidad,
                            "entidad_id": c.entidad_id,
                            "tipo_cambio": c.tipo_cambio,
                            "version": c.version,
                            "contenido": c.contenido,
                        }
                        for c in cambios
                    ],
                }
            )
    hay_mas = (
        sesion.scalar(
            select(CambioSincronizacion.id).where(CambioSincronizacion.id > maximo).limit(1)
        )
        is not None
    )
    return PullRespuesta(
        grupos=[GrupoCambios.model_validate(g) for g in grupos],
        siguiente_cursor=maximo,
        hay_mas=hay_mas,
        ultimo_cursor=ultimo_cursor,
    ).model_dump()


def bootstrap(contexto: Contexto) -> dict[str, Any]:
    fabrica = get_session_factory()
    sesion = fabrica()
    try:
        sesion.execute(text("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ"))
        control = sesion.get(ControlOperativo, 1)
        configuracion = sesion.get(ConfiguracionNegocio, 1)
        if control is None or configuracion is None:
            raise ErrorMotoStock(
                "SINCRONIZACION_NO_DISPONIBLE",
                "Falta estado inicial del servidor.",
                status_code=503,
            )
        categorias = [
            {
                "id": categoria.id,
                "nombre": categoria.nombre,
                "descripcion": categoria.descripcion,
                "activo": categoria.activo,
                "version": categoria.version,
                "creado_en": categoria.creado_en,
                "actualizado_en": categoria.actualizado_en,
            }
            for categoria in sesion.scalars(
                select(Categoria).order_by(Categoria.nombre, Categoria.id)
            ).all()
        ]
        productos = [
            products_service.serializar_producto(sesion, producto)
            for producto in sesion.scalars(
                select(Producto).order_by(Producto.nombre, Producto.id)
            ).all()
        ]
        # RN-62: los últimos 30 días completos (con detalles y pagos), sin truncar.
        ventas = sales_service.ventas_desde(sesion, _ahora() - timedelta(days=30))
        conteos: list[dict[str, Any]] = []
        cursor_conteos: str | None = None
        while True:
            pagina, cursor_conteos = inventory_service.listar_conteos(
                sesion, estado="EN_CURSO", limite=200, cursor=cursor_conteos
            )
            conteos.extend(pagina)
            if cursor_conteos is None:
                break
        return BootstrapRespuesta(
            cursor=control.ultimo_cursor,
            control={
                "estado": control.estado,
                "dispositivo_autorizado_id": control.dispositivo_autorizado_id,
                "version_control": control.version_control,
                "generacion_servidor": control.generacion_servidor,
                "ultimo_cursor": control.ultimo_cursor,
            },
            configuracion={
                "nombre_negocio": configuracion.nombre_negocio,
                "moneda": configuracion.moneda,
                "zona_horaria": configuracion.zona_horaria,
                "version": configuracion.version,
            },
            categorias=categorias,
            productos=productos,
            ventas_ultimos_30_dias=ventas,
            conteos_abiertos=conteos,
        ).model_dump()
    finally:
        sesion.rollback()
        sesion.close()


def estado(contexto: Contexto) -> dict[str, Any]:
    sesion = contexto.sesion
    control = sesion.get(ControlOperativo, 1)
    if control is None:
        raise ErrorMotoStock("CONTROL_NO_INICIALIZADO", "Falta control operativo.", status_code=503)
    dispositivos = list(
        sesion.scalars(
            select(Dispositivo.id).where(Dispositivo.usuario_id == contexto.usuario.id)
        ).all()
    )
    conflictos = int(
        sesion.scalar(
            select(func.count())
            .select_from(OperacionSincronizacion)
            .where(
                OperacionSincronizacion.dispositivo_id.in_(dispositivos),
                OperacionSincronizacion.estado == "CONFLICTO",
            )
        )
        or 0
    )
    ultima = sesion.scalar(
        select(func.max(OperacionSincronizacion.recibido_en)).where(
            OperacionSincronizacion.dispositivo_id.in_(dispositivos)
        )
    )
    return EstadoSyncRespuesta(
        control={
            "estado": control.estado,
            "dispositivo_autorizado_id": control.dispositivo_autorizado_id,
            "version_control": control.version_control,
            "generacion_servidor": control.generacion_servidor,
            "ultimo_cursor": control.ultimo_cursor,
        },
        cursor_central=control.ultimo_cursor,
        conflictos_conocidos=conflictos,
        ultima_actividad=ultima,
    ).model_dump()


def obtener_recibo(contexto: Contexto, operacion_id: uuid.UUID) -> dict[str, Any]:
    sesion = contexto.sesion
    dispositivos = list(
        sesion.scalars(
            select(Dispositivo.id).where(Dispositivo.usuario_id == contexto.usuario.id)
        ).all()
    )
    recibo = sesion.get(OperacionSincronizacion, operacion_id)
    if recibo is None or recibo.dispositivo_id not in dispositivos:
        raise ErrorMotoStock("RECIBO_NO_EXISTE", "Recibo no encontrado.", status_code=404)
    return ReciboRespuesta(
        id=recibo.id,
        tipo_operacion=recibo.tipo_operacion,
        secuencia_local=recibo.secuencia_local,
        version_control=recibo.version_control,
        hash_contenido=recibo.hash_contenido,
        estado=recibo.estado,
        resultado=recibo.resultado,
        error_codigo=recibo.error_codigo,
        error_detalle=recibo.error_detalle,
        recibido_en=recibo.recibido_en,
        procesado_en=recibo.procesado_en,
        resuelto_en=recibo.resuelto_en,
    ).model_dump()


def _serializar_conflicto(recibo: OperacionSincronizacion) -> dict[str, Any]:
    return ConflictoItem(
        id=recibo.id,
        dispositivo_id=recibo.dispositivo_id,
        tipo_operacion=recibo.tipo_operacion,
        secuencia_local=recibo.secuencia_local,
        version_control=recibo.version_control,
        contenido=recibo.contenido,
        error_codigo=recibo.error_codigo,
        error_detalle=recibo.error_detalle,
        recibido_en=recibo.recibido_en,
        resuelto_en=recibo.resuelto_en,
    ).model_dump()


def listar_conflictos(
    contexto: Contexto, *, estado_filtro: str | None, limite: int, cursor: str | None
) -> dict[str, Any]:
    from app.core.paginacion import codificar_cursor, decodificar_cursor

    sesion = contexto.sesion
    if limite < 1 or limite > 200:
        raise ErrorMotoStock("LIMITE_INVALIDO", "limite debe estar entre 1 y 200.", status_code=422)
    dispositivos = list(
        sesion.scalars(
            select(Dispositivo.id).where(Dispositivo.usuario_id == contexto.usuario.id)
        ).all()
    )
    consulta = select(OperacionSincronizacion).where(
        OperacionSincronizacion.dispositivo_id.in_(dispositivos),
        OperacionSincronizacion.estado == (estado_filtro or "CONFLICTO"),
    )
    datos_cursor = decodificar_cursor(cursor)
    if datos_cursor:
        fecha = datetime.fromisoformat(str(datos_cursor["f"]))
        ident = str(datos_cursor["id"])
        consulta = consulta.where(
            (OperacionSincronizacion.recibido_en > fecha)
            | (
                (OperacionSincronizacion.recibido_en == fecha)
                & (cast(OperacionSincronizacion.id, String) > ident)
            )
        )
    consulta = consulta.order_by(
        OperacionSincronizacion.recibido_en,
        cast(OperacionSincronizacion.id, String),
    ).limit(limite + 1)
    filas = list(sesion.scalars(consulta).all())
    siguiente = None
    if len(filas) > limite:
        filas = filas[:limite]
        ultima = filas[-1]
        siguiente = codificar_cursor({"f": ultima.recibido_en.isoformat(), "id": str(ultima.id)})
    return ConflictosLista(
        items=[ConflictoItem.model_validate(_serializar_conflicto(f)) for f in filas],
        siguiente_cursor=siguiente,
    ).model_dump()


def _contenido_canonico(contenido: dict[str, Any]) -> str:
    return json.dumps(contenido, sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def _misma_operacion(original: OperacionSincronizacion, recibo: OperacionSincronizacion) -> bool:
    """Mismo tipo y mismo contenido comercial (la época puede diferir)."""
    return original.tipo_operacion == recibo.tipo_operacion and _contenido_canonico(
        original.contenido
    ) == _contenido_canonico(recibo.contenido)


TIPOS_REEJECUCION = {"REGISTRAR_VENTA", "ENTRADA"}


def _respuesta_resolucion(original: OperacionSincronizacion, accion: str) -> dict[str, Any]:
    assert original.resolucion_id is not None and original.resuelto_en is not None
    return {
        "id": original.id,
        "estado": original.estado,
        "accion": accion,
        "resolucion_id": original.resolucion_id,
        "resuelto_en": original.resuelto_en,
        "resultado": original.resultado,
    }


def _recibo_a_vincular(
    sesion: Session,
    contexto: Contexto,
    original: OperacionSincronizacion,
    datos: dict[str, Any],
) -> OperacionSincronizacion:
    recibo_id = datos.get("recibo_id")
    if recibo_id is None:
        raise ErrorMotoStock("DATOS_INVALIDOS", "Falta recibo_id.", status_code=422)
    try:
        recibo = sesion.get(OperacionSincronizacion, uuid.UUID(str(recibo_id)))
    except ValueError as exc:
        raise ErrorMotoStock(
            "DATOS_INVALIDOS", "recibo_id debe ser UUID.", status_code=422
        ) from exc
    if (
        recibo is None
        or recibo.id == original.id
        or recibo.dispositivo_id != contexto.dispositivo.id
        or recibo.estado != "PROCESADA"
    ):
        raise ErrorMotoStock(
            "RECIBO_INVALIDO", "El recibo a vincular no es válido.", status_code=409
        )
    if not _misma_operacion(original, recibo):
        # Vincular solo materializa una operación que ya existe; nunca sustituye una
        # venta física por otra operación (docs/07 § Resolución manual, ADR-0002).
        raise ErrorMotoStock(
            "RECIBO_NO_EQUIVALENTE",
            "El recibo no corresponde a la misma operación del conflicto.",
            status_code=409,
            detalles={
                "tipo_conflicto": original.tipo_operacion,
                "tipo_recibo": recibo.tipo_operacion,
            },
        )
    return recibo


def _contenido_reconciliado(
    original: OperacionSincronizacion, datos: dict[str, Any]
) -> dict[str, Any]:
    if original.tipo_operacion in TIPOS_REEJECUCION:
        # Una venta o entrada física no cambia de contenido: se registra tal como
        # ocurrió, tras corregir el stock con un conteo o ajuste justificado.
        if datos:
            raise ErrorMotoStock(
                "DATOS_INVALIDOS",
                "Una venta o entrada se reconcilia con su contenido original, sin cambios.",
                status_code=422,
            )
        return original.contenido
    contenido = datos.get("contenido")
    if not isinstance(contenido, dict):
        raise ErrorMotoStock("DATOS_INVALIDOS", "Falta el contenido corregido.", status_code=422)
    return contenido


def resolver_conflicto(
    contexto: Contexto,
    conflicto_id: uuid.UUID,
    id_resolucion: uuid.UUID,
    motivo: str,
    accion: str,
    datos: dict[str, Any],
) -> dict[str, Any]:
    """ADR-0002: vincular, registrar reconciliada o declarar no ocurrida.

    Solo resuelve la autoridad vigente y en el mismo dispositivo que generó el
    conflicto. El original nunca se sobrescribe: pasa a PROCESADA con referencia a la
    resolución. Reenviar la misma resolución devuelve el mismo resultado.
    """
    sesion = contexto.sesion
    control = bloquear_control(sesion)
    original = sesion.get(OperacionSincronizacion, conflicto_id)
    if original is None or original.dispositivo_id != contexto.dispositivo.id:
        raise ErrorMotoStock("CONFLICTO_NO_EXISTE", "Conflicto no encontrado.", status_code=404)
    if original.resolucion_id == id_resolucion:
        return _respuesta_resolucion(original, accion)
    if original.estado != "CONFLICTO" or original.resuelto_en is not None:
        raise ErrorMotoStock(
            "CONFLICTO_YA_RESUELTO", "El conflicto ya fue resuelto.", status_code=409
        )
    if control.dispositivo_autorizado_id != contexto.dispositivo.id or control.estado not in {
        "MOBILE_ACTIVE",
        "DESKTOP_ACTIVE",
    }:
        raise ErrorMotoStock(
            "SIN_AUTORIDAD",
            "Solo la autoridad vigente resuelve conflictos.",
            status_code=409,
        )
    anterior = {
        "estado": "CONFLICTO",
        "error_codigo": original.error_codigo,
        "error_detalle": original.error_detalle,
        "contenido": original.contenido,
    }
    nuevo: dict[str, Any] = {"accion": accion, "resolucion_id": str(id_resolucion)}

    if accion == "VINCULAR_RECIBO":
        recibo = _recibo_a_vincular(sesion, contexto, original, datos)
        original.resultado = recibo.resultado
        nuevo["recibo_id"] = str(recibo.id)
    elif accion == "DECLARAR_NO_OCURRIDA":
        if (
            original.tipo_operacion in TIPOS_REEJECUCION
            and datos.get("confirmar_sin_efecto_fisico") is not True
        ):
            raise ErrorMotoStock(
                "CONFIRMACION_REQUERIDA",
                "Confirma que la operación no ocurrió físicamente.",
                status_code=422,
            )
        original.resultado = {"resolucion": "NO_OCURRIDA"}
    elif accion == "REGISTRAR_RECONCILIADA":
        contenido = _contenido_reconciliado(original, datos)
        if original.tipo_operacion not in TIPOS_PERMITIDOS:
            raise ErrorMotoStock(
                "TIPO_NO_PERMITIDO", "Tipo de operación no reconciliable.", status_code=422
            )
        # La operación reconciliada tiene su propio recibo (id_resolucion), bajo la
        # autoridad y época vigentes; si el stock sigue sin alcanzar, 409 sin efecto.
        try:
            with OperacionComercial(
                contexto,
                id_resolucion,
                control.version_control,
                original.tipo_operacion,
                contenido,
                generacion=control.generacion_servidor,
            ) as op:
                if op.resultado_repetido is not None:
                    resultado = op.resultado_repetido
                else:
                    resultado = _json_plano(
                        _ejecutar(contexto, op, original.tipo_operacion, contenido)
                    )
                    op.registrar_exito(resultado)
                    _marcar_resuelto(
                        sesion,
                        contexto,
                        original,
                        id_resolucion,
                        resultado,
                        motivo,
                        anterior,
                        {**nuevo, "resultado": resultado},
                    )
        except ValidationError as exc:
            error = _error_payload(exc)
            raise ErrorMotoStock(
                error.codigo, error.mensaje, status_code=422, detalles=error.detalles
            ) from exc
        sesion.refresh(original)
        return _respuesta_resolucion(original, accion)
    else:
        raise ErrorMotoStock("ACCION_NO_SOPORTADA", "Acción no soportada.", status_code=422)

    _marcar_resuelto(
        sesion, contexto, original, id_resolucion, original.resultado, motivo, anterior, nuevo
    )
    sesion.commit()
    return _respuesta_resolucion(original, accion)


def _marcar_resuelto(
    sesion: Session,
    contexto: Contexto,
    original: OperacionSincronizacion,
    id_resolucion: uuid.UUID,
    resultado: dict[str, Any] | None,
    motivo: str,
    anterior: dict[str, Any],
    nuevo: dict[str, Any],
) -> None:
    original.estado = "PROCESADA"
    original.resultado = resultado
    original.resolucion_id = id_resolucion
    original.resuelto_en = _ahora()
    registrar_auditoria(
        sesion,
        contexto,
        accion="RESOLVER_CONFLICTO",
        entidad="operacion_sincronizacion",
        entidad_id=str(original.id),
        valor_anterior=_json_plano(anterior),
        valor_nuevo=_json_plano(nuevo),
        motivo=motivo,
    )
