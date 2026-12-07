package com.motostock.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val VerdeOscuro = Color(0xFF14532D)
private val VerdeClaro = Color(0xFF4ADE80)
private val NeutroClaro = Color(0xFFF8FAFC)
private val NeutroOscuro = Color(0xFF0F172A)

private val EsquemaClaro = lightColorScheme(
    primary = VerdeOscuro,
    secondary = VerdeClaro,
    background = NeutroClaro,
    surface = NeutroClaro,
)

private val EsquemaOscuro = darkColorScheme(
    primary = VerdeClaro,
    secondary = VerdeOscuro,
    background = NeutroOscuro,
    surface = NeutroOscuro,
)

@Composable
fun MotoStockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) EsquemaOscuro else EsquemaClaro,
        content = content,
    )
}
