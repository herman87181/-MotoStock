package com.motostock.mobile.escaner

/**
 * Antirrebote por desaparición y reingreso (no por temporizador): un código se emite
 * cuando entra en el encuadre; mientras siga visible no se repite. Solo vuelve a
 * emitirse después de haber desaparecido durante [cuadrosAusencia] cuadros
 * consecutivos analizados, lo que tolera parpadeos del detector.
 *
 * El evento de escaneo solo identifica el producto: nunca vende ni ajusta stock.
 */
class FiltroEscaneo(private val cuadrosAusencia: Int = 3) {
    private val ausencias = mutableMapOf<String, Int>()

    /** Procesa los códigos detectados en un cuadro y devuelve los que acaban de entrar. */
    fun procesar(detectados: Set<String>): List<String> {
        val nuevos = detectados.filter { it !in ausencias }
        detectados.forEach { ausencias[it] = 0 }
        val iterador = ausencias.entries.iterator()
        while (iterador.hasNext()) {
            val entrada = iterador.next()
            if (entrada.key in detectados) continue
            entrada.setValue(entrada.value + 1)
            if (entrada.value >= cuadrosAusencia) iterador.remove()
        }
        return nuevos
    }

    fun reiniciar() = ausencias.clear()
}
