package com.motostock.mobile.red

/**
 * Mensajes en español para los errores de la vinculación PC ↔ móvil (AC-26).
 * El backend responde con el sobre uniforme; aquí se traducen los códigos que el
 * usuario puede corregir sin soporte (código vencido, vínculo ya existente, PC caída).
 */
fun mensajeVinculacion(error: ApiError): String = when (error.codigo) {
    "TOKEN_VINCULACION_INVALIDO" ->
        "El código no es válido o ya venció. Genera uno nuevo en la PC e inténtalo otra vez."
    "VINCULACION_EXISTENTE" ->
        "Ya hay un móvil vinculado con esa PC. Revoca el vínculo actual en la PC antes de vincular otro."
    "DESKTOP_INVALIDO" ->
        "La PC que generó el código ya no está disponible. Genera un código nuevo."
    "SOLO_MOVIL" ->
        "Solo el móvil puede confirmar la vinculación. Usa la app del teléfono."
    "SIN_CONEXION" ->
        "Sin conexión con el servidor. La vinculación necesita internet; inténtalo de nuevo."
    "DEMASIADOS_INTENTOS" ->
        "Demasiados intentos. Espera ${error.reintentarEnSegundos ?: 60} segundos."
    else -> error.message ?: "No se pudo completar la vinculación."
}
