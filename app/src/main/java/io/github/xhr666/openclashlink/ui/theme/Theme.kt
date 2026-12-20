package io.github.xhr666.openclashlink.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class SignalPalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val cardElevated: Color,
    val hairline: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val accent: Color,
    val accentSoft: Color,
    val healthy: Color,
    val healthySoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val awgTint: Color,
    val hy2Tint: Color,
    val airportTint: Color,
    val cardPadding: Dp,
    val sectionGap: Dp,
    val reduceMotion: Boolean
)

val LocalSignalPalette = staticCompositionLocalOf {
    SignalPalette(
        isDark = true,
        canvas = Color(0xFF0B0F17),
        card = Color(0xFF131A26),
        cardElevated = Color(0xFF1A2333),
        hairline = Color(0xFF243044),
        ink = Color(0xFFEEF3FA),
        inkMuted = Color(0xFF8B9BB2),
        inkFaint = Color(0xFF5A6B82),
        accent = Color(0xFF60A5FA),
        accentSoft = Color(0x2460A5FA),
        healthy = Color(0xFF22C55E),
        healthySoft = Color(0x2222C55E),
        warning = Color(0xFFF59E0B),
        warningSoft = Color(0x22F59E0B),
        danger = Color(0xFFEF4444),
        dangerSoft = Color(0x24EF4444),
        awgTint = Color(0xFF06B6D4),
        hy2Tint = Color(0xFF8B5CF6),
        airportTint = Color(0xFF14B8A6),
        cardPadding = 16.dp,
        sectionGap = 12.dp,
        reduceMotion = false
    )
}

@Composable
fun OpenClashLinkTheme(
    settings: AppearanceSettings,
    content: @Composable () -> Unit
) {
    val dark = when (settings.theme) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    val accentColor = Color(if (dark) settings.accent.darkHex else settings.accent.lightHex)
    val scale = if (settings.largeFont) 1.12f else 1.0f
    val compact = settings.density == UiDensity.COMPACT

    val palette = if (dark) {
        SignalPalette(
            isDark = true,
            canvas = Color(0xFF0B0F17),
            card = Color(0xFF131A26),
            cardElevated = Color(0xFF1B2434),
            hairline = Color(0xFF253247),
            ink = Color(0xFFEEF3FA),
            inkMuted = Color(0xFF8E9FB6),
            inkFaint = Color(0xFF5B6D84),
            accent = accentColor,
            accentSoft = accentColor.copy(alpha = 0.16f),
            healthy = Color(0xFF22C55E),
            healthySoft = Color(0x2222C55E),
            warning = Color(0xFFF59E0B),
            warningSoft = Color(0x22F59E0B),
            danger = Color(0xFFEF4444),
            dangerSoft = Color(0x24EF4444),
            awgTint = Color(0xFF22D3EE),
            hy2Tint = Color(0xFFA78BFA),
            airportTint = Color(0xFF2DD4BF),
            cardPadding = if (compact) 12.dp else 16.dp,
            sectionGap = if (compact) 8.dp else 12.dp,
            reduceMotion = settings.reduceMotion
        )
    } else {
        SignalPalette(
            isDark = false,
            canvas = Color(0xFFF3F6FA),
            card = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFEAF0F7),
            hairline = Color(0xFFD8E2EE),
            ink = Color(0xFF111A27),
            inkMuted = Color(0xFF54657B),
            inkFaint = Color(0xFF8293A7),
            accent = accentColor,
            accentSoft = accentColor.copy(alpha = 0.12f),
            healthy = Color(0xFF15803D),
            healthySoft = Color(0x1815803D),
            warning = Color(0xFFB45309),
            warningSoft = Color(0x18B45309),
            danger = Color(0xFFDC2626),
            dangerSoft = Color(0x18DC2626),
            awgTint = Color(0xFF0891B2),
            hy2Tint = Color(0xFF7C3AED),
            airportTint = Color(0xFF0D9488),
            cardPadding = if (compact) 12.dp else 16.dp,
            sectionGap = if (compact) 8.dp else 12.dp,
            reduceMotion = settings.reduceMotion
        )
    }

    val colorScheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF06101F),
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            secondary = palette.awgTint,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.card,
            onSurface = palette.ink,
            surfaceVariant = palette.cardElevated,
            onSurfaceVariant = palette.inkMuted,
            outline = palette.hairline,
            error = palette.danger,
            errorContainer = palette.dangerSoft,
            onErrorContainer = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            secondary = palette.awgTint,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.card,
            onSurface = palette.ink,
            surfaceVariant = palette.cardElevated,
            onSurfaceVariant = palette.inkMuted,
            outline = palette.hairline,
            error = palette.danger,
            errorContainer = palette.dangerSoft,
            onErrorContainer = palette.danger
        )
    }

    val typo = Typography(
        headlineSmall = TextStyle(
            fontWeight = FontWeight.Bold,
            fontSize = (21 * scale).sp,
            lineHeight = (27 * scale).sp,
            letterSpacing = (-0.2).sp
        ),
        titleLarge = TextStyle(
            fontWeight = FontWeight.SemiBold,
            fontSize = (18 * scale).sp,
            lineHeight = (24 * scale).sp
        ),
        titleMedium = TextStyle(
            fontWeight = FontWeight.SemiBold,
            fontSize = (15 * scale).sp,
            lineHeight = (21 * scale).sp
        ),
        bodyMedium = TextStyle(
            fontWeight = FontWeight.Normal,
            fontSize = (14 * scale).sp,
            lineHeight = (20 * scale).sp
        ),
        bodySmall = TextStyle(
            fontWeight = FontWeight.Normal,
            fontSize = (12 * scale).sp,
            lineHeight = (17 * scale).sp
        ),
        labelMedium = TextStyle(
            fontWeight = FontWeight.Medium,
            fontSize = (12 * scale).sp,
            lineHeight = (16 * scale).sp,
            fontFeatureSettings = "tnum"
        ),
        labelSmall = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = (11 * scale).sp,
            lineHeight = (15 * scale).sp
        )
    )

    CompositionLocalProvider(LocalSignalPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typo,
            content = content
        )
    }
}
