package com.motostock.mobile.dominio

/** Nivel de stock de un producto activo (AC-09). Solo empeorar genera aviso. */
enum class NivelStock { NORMAL, BAJO_MINIMO, AGOTADO }

data class StockObservado(val id: String, val nombre: String, val stock: Long, val minimo: Long?, val activo: Boolean)

data class CruceStock(val id: String, val nombre: String, val stock: Long, val minimo: Long?, val nivel: NivelStock)

/**
 * Detecta cuándo un producto CRUZA a agotado o a bajo mínimo. Compara el nivel anterior
 * conocido con el actual: un producto que ya estaba bajo no vuelve a avisar, y subir de
 * nivel (reponer) no avisa. Sin nivel previo (primera lectura) no se avisa: solo se fija la línea base.
 */
object AlertasStock {
    fun nivel(stock: Long, minimo: Long?): NivelStock = when {
        stock <= 0 -> NivelStock.AGOTADO
        minimo != null && stock <= minimo -> NivelStock.BAJO_MINIMO
        else -> NivelStock.NORMAL
    }

    data class Resultado(val cruces: List<CruceStock>, val niveles: Map<String, NivelStock>)

    fun detectar(previos: Map<String, NivelStock>?, actuales: List<StockObservado>): Resultado {
        val niveles = actuales.filter { it.activo }.associate { it.id to nivel(it.stock, it.minimo) }
        if (previos == null || previos.isEmpty()) return Resultado(emptyList(), niveles)
        val cruces = actuales.filter { it.activo }.mapNotNull { p ->
            val antes = previos[p.id] ?: return@mapNotNull null // producto nuevo: línea base
            val ahora = niveles.getValue(p.id)
            if (ahora.ordinal > antes.ordinal) CruceStock(p.id, p.nombre, p.stock, p.minimo, ahora) else null
        }
        return Resultado(cruces, niveles)
    }
}
