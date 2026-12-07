package com.kkubunge.planlog.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val OceanBlue = Color(0xFF1D6FA5)
val CoralAccent = Color(0xFFE76F51)
val EmeraldMint = Color(0xFF2A9D8F)
val CreamBg = Color(0xFFF7F8FA)
val CardWhite = Color(0xFFFFFFFF)

val TripCoverColors = listOf(
    Color(0xFF1D6FA5), // 오션 블루
    Color(0xFFE76F51), // 선셋 코랄
    Color(0xFF2A9D8F), // 에메랄드 민트
    Color(0xFF5E60CE), // 인디고
    Color(0xFFD97706), // 앰버 골드
)

private val LightColors = lightColorScheme(
    primary = OceanBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8EEFC),
    onPrimaryContainer = Color(0xFF0A2E46),
    secondary = CoralAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE4DC),
    onSecondaryContainer = Color(0xFF5D1D0D),
    tertiary = EmeraldMint,
    background = CreamBg,
    onBackground = Color(0xFF17202A),
    surface = CardWhite,
    onSurface = Color(0xFF17202A),
    surfaceVariant = Color(0xFFECEFF4),
    onSurfaceVariant = Color(0xFF566370),
    outlineVariant = Color(0xFFDCE1E8),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6AB8EC),
    onPrimary = Color(0xFF052E47),
    primaryContainer = Color(0xFF13486B),
    onPrimaryContainer = Color(0xFFD0EAFA),
    secondary = Color(0xFFFF8F75),
    onSecondary = Color(0xFF4E1608),
    secondaryContainer = Color(0xFF6E2918),
    onSecondaryContainer = Color(0xFFFFDAD1),
    tertiary = Color(0xFF5ED4C5),
    background = Color(0xFF0F1720),
    onBackground = Color(0xFFE8EEF5),
    surface = Color(0xFF16212E),
    onSurface = Color(0xFFE8EEF5),
    surfaceVariant = Color(0xFF223040),
    onSurfaceVariant = Color(0xFFA7B5C4),
    outlineVariant = Color(0xFF2F4052),
)

@Composable
fun PlanLogTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
