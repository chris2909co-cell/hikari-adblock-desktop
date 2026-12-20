package com.codegeasse1.hikariadblock.desktop.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Exact Hikari AdBlock palette
val DarkBackground = Color(0xFF0D1117)
val DarkSurface = Color(0xFF161B22)
val DarkSurfaceVariant = Color(0xFF21262D)
val DarkCardBorder = Color(0xFF2A313C)

val NeonGreen = Color(0xFF4ADE80)
val NeonGreenDim = Color(0xFF22C55E)

val DangerRed = Color(0xFFFF6B6B)
val DangerRedDim = Color(0xFFDA3633)

val AccentBlue = Color(0xFF58A6FF)
val AccentBlueDim = Color(0xFF388BFD)

val AccentPurple = Color(0xFFA855F7)
val AccentPurpleDim = Color(0xFF7C3AED)

val AccentOrange = Color(0xFFF97316)
val AccentOrangeDim = Color(0xFFEA580C)

val AccentPink = Color(0xFFEC4899)
val AccentPinkDim = Color(0xFFDB2777)

val AccentTeal = Color(0xFF14B8A6)
val AccentTealDim = Color(0xFF0D9488)

val AccentGrey = Color(0xFFBDBDBD)
val AccentGreyDim = Color(0xFF9E9E9E)

val TextPrimary = Color(0xFFF0F6FC)
val TextSecondary = Color(0xFF8B949E)
val TextTertiary = Color(0xFF6E7681)

val LightBackground = Color(0xFFF6F8FA)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEFF2F5)
val LightCardBorder = Color(0xFFD0D7DE)

val LightTextPrimary = Color(0xFF1F2328)
val LightTextSecondary = Color(0xFF656D76)

val WhitelistAmber = Color(0xFFFFC107)
val SecurityOrange = Color(0xFFFF9800)
val UpstreamDnsPurple = Color(0xFFA855F7)

data class AccentPreset(
    val key: String,
    val label: String,
    val primary: Color,
    val dimmed: Color
)

val AccentPresets = listOf(
    AccentPreset("green", "Neon Green", NeonGreen, NeonGreenDim),
    AccentPreset("blue", "Blue", AccentBlue, AccentBlueDim),
    AccentPreset("purple", "Purple", AccentPurple, AccentPurpleDim),
    AccentPreset("teal", "Teal", AccentTeal, AccentTealDim),
    AccentPreset("orange", "Orange", AccentOrange, AccentOrangeDim),
    AccentPreset("pink", "Pink", AccentPink, AccentPinkDim),
    AccentPreset("grey", "Mono", AccentGrey, AccentGreyDim)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun HikariDesktopTheme(
    themeMode: String = "dark",
    accentColor: String = "green",
    content: @Composable () -> Unit
) {
    val darkTheme = themeMode != "light"
    val preset = AccentPresets.find { it.key == accentColor } ?: AccentPresets.first()

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = preset.primary,
            onPrimary = Color.Black,
            primaryContainer = preset.dimmed.copy(alpha = 0.22f),
            onPrimaryContainer = preset.primary,
            secondary = AccentBlue,
            onSecondary = Color.Black,
            secondaryContainer = AccentBlueDim.copy(alpha = 0.22f),
            onSecondaryContainer = AccentBlue,
            tertiary = DangerRed,
            background = DarkBackground,
            onBackground = TextPrimary,
            surface = DarkSurface,
            onSurface = TextPrimary,
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = TextSecondary,
            outline = DarkCardBorder,
            error = DangerRed,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = preset.dimmed,
            onPrimary = Color.White,
            primaryContainer = preset.primary.copy(alpha = 0.22f),
            onPrimaryContainer = preset.dimmed,
            secondary = AccentBlueDim,
            onSecondary = Color.White,
            secondaryContainer = AccentBlue.copy(alpha = 0.18f),
            onSecondaryContainer = AccentBlueDim,
            tertiary = DangerRedDim,
            background = LightBackground,
            onBackground = LightTextPrimary,
            surface = LightSurface,
            onSurface = LightTextPrimary,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightTextSecondary,
            outline = LightCardBorder,
            error = DangerRedDim,
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = AppShapes,
        content = content
    )
}
