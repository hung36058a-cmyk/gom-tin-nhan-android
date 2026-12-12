package com.inboxbrain.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Bang mau hien dai, sach se, do tuong phan cao (Cobalt Blue + Slate + Emerald)
object BrandColors {
    val Canvas = Color(0xFFF6F7FB)
    val CardBg = Color(0xFFFFFFFF)
    val Border = Color(0xFFE5E7EB)
    val Primary = Color(0xFF1D4ED8)
    val PrimarySoft = Color(0xFFEFF6FF)
    val Emerald = Color(0xFF047857)
    val EmeraldSoft = Color(0xFFECFDF5)
    val Danger = Color(0xFFDC2626)
    val DangerSoft = Color(0xFFFEF2F2)
    val Amber = Color(0xFFB45309)
    val AmberSoft = Color(0xFFFFFBEB)
    val Ink = Color(0xFF111827)
    val Muted = Color(0xFF6B7280)

    fun appAvatarColor(pkg: String): Color = when {
        pkg.contains("zalo", true) -> Color(0xFF0068FF)
        pkg.contains("orca", true) || pkg.contains("mlite", true) -> Color(0xFF6D28D9)
        pkg.contains("telegram", true) || pkg.contains("gram", true) -> Color(0xFF0284C7)
        pkg.contains("gm", true) || pkg.contains("mail", true) -> Color(0xFFDC2626)
        pkg.contains("whatsapp", true) -> Color(0xFF16A34A)
        pkg.contains("line", true) -> Color(0xFF06C755)
        pkg.contains("messaging", true) || pkg.contains("mms", true) -> Color(0xFF0D9488)
        else -> Color(0xFF475569)
    }
}

private val AppColorScheme = lightColorScheme(
    primary = BrandColors.Primary,
    onPrimary = Color.White,
    primaryContainer = BrandColors.PrimarySoft,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = BrandColors.Emerald,
    onSecondary = Color.White,
    secondaryContainer = BrandColors.EmeraldSoft,
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = BrandColors.Amber,
    onTertiary = Color.White,
    tertiaryContainer = BrandColors.AmberSoft,
    onTertiaryContainer = Color(0xFF78350F),
    background = BrandColors.Canvas,
    onBackground = BrandColors.Ink,
    surface = BrandColors.Canvas,
    onSurface = BrandColors.Ink,
    surfaceVariant = Color(0xFFEEF2F6),
    onSurfaceVariant = BrandColors.Muted,
    outline = BrandColors.Border,
    outlineVariant = BrandColors.Border,
    error = BrandColors.Danger,
    onError = Color.White,
    errorContainer = BrandColors.DangerSoft,
    onErrorContainer = Color(0xFF991B1B),
)

@Composable
fun InboxBrainTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        content = content,
    )
}
