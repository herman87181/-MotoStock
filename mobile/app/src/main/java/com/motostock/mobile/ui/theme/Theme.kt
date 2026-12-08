package com.motostock.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Paleta MotoStock: verde petróleo profundo, ámbar de acento y neutros cálidos.
private val Verde900 = Color(0xFF06382B)
private val Verde700 = Color(0xFF0B6B53)
private val Verde200 = Color(0xFFA9E8D3)
private val Verde100 = Color(0xFFD4F5E8)
private val Ambar700 = Color(0xFF9A5B00)
private val Ambar100 = Color(0xFFFFE8BF)

private val EsquemaClaro = lightColorScheme(
    primary = Verde700,
    onPrimary = Color.White,
    primaryContainer = Verde100,
    onPrimaryContainer = Verde900,
    inversePrimary = Verde200,
    secondary = Ambar700,
    onSecondary = Color.White,
    secondaryContainer = Ambar100,
    onSecondaryContainer = Color(0xFF2E1A00),
    tertiary = Color(0xFF25638A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDE7F7),
    onTertiaryContainer = Color(0xFF001E2E),
    background = Color(0xFFF5F7F3),
    onBackground = Color(0xFF191C18),
    surface = Color(0xFFFBFDF8),
    onSurface = Color(0xFF191C18),
    surfaceVariant = Color(0xFFDDE5DB),
    onSurfaceVariant = Color(0xFF414942),
    surfaceTint = Verde700,
    inverseSurface = Color(0xFF2E312D),
    inverseOnSurface = Color(0xFFEFF1EB),
    surfaceBright = Color(0xFFFBFDF8),
    surfaceDim = Color(0xFFD5D8D2),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF1F4EE),
    surfaceContainer = Color(0xFFEBEEE8),
    surfaceContainerHigh = Color(0xFFE5E8E1),
    surfaceContainerHighest = Color(0xFFDFE3DC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD5),
    onErrorContainer = Color(0xFF410001),
    outline = Color(0xFF71796F),
    outlineVariant = Color(0xFFC1C9BF),
    scrim = Color.Black,
)

private val EsquemaOscuro = darkColorScheme(
    primary = Color(0xFF7AD5B7),
    onPrimary = Color(0xFF003829),
    primaryContainer = Color(0xFF00513D),
    onPrimaryContainer = Verde100,
    inversePrimary = Verde700,
    secondary = Color(0xFFF0BE72),
    onSecondary = Color(0xFF3F2A00),
    secondaryContainer = Color(0xFF5C3D00),
    onSecondaryContainer = Ambar100,
    tertiary = Color(0xFF9BCBE8),
    onTertiary = Color(0xFF00344A),
    tertiaryContainer = Color(0xFF0A4B69),
    onTertiaryContainer = Color(0xFFCDE7F7),
    background = Color(0xFF101411),
    onBackground = Color(0xFFE1E4DD),
    surface = Color(0xFF151A16),
    onSurface = Color(0xFFE1E4DD),
    surfaceVariant = Color(0xFF414942),
    onSurfaceVariant = Color(0xFFC1C9BF),
    surfaceTint = Color(0xFF7AD5B7),
    inverseSurface = Color(0xFFE1E4DD),
    inverseOnSurface = Color(0xFF2E312D),
    surfaceBright = Color(0xFF3B403B),
    surfaceDim = Color(0xFF101411),
    surfaceContainerLowest = Color(0xFF0B0F0C),
    surfaceContainerLow = Color(0xFF191D19),
    surfaceContainer = Color(0xFF1D221E),
    surfaceContainerHigh = Color(0xFF272C28),
    surfaceContainerHighest = Color(0xFF323733),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD5),
    outline = Color(0xFF8B938A),
    outlineVariant = Color(0xFF414942),
    scrim = Color.Black,
)

private val Tipografia = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.6).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
    ),
)

private val Formas = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MotoStockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) EsquemaOscuro else EsquemaClaro,
        typography = Tipografia,
        shapes = Formas,
        content = content,
    )
}
