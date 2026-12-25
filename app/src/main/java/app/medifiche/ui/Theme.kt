package app.medifiche.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

@Immutable
data class MvColors(
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val card: Color,
    val field: Color,
    val separator: Color,
    val text: Color,
    val textSecondary: Color,
    val good: Color,
    val bad: Color,
    val isDark: Boolean,
    val warn: Color = Color(0xFFE0A030),
)

private val Dark = MvColors(
    accent = Color(0xFF45C4B5),
    onAccent = Color(0xFF04201C),
    background = Color(0xFF000000),
    card = Color(0xFF1C1C1E),
    field = Color(0xFF2C2C2E),
    separator = Color(0x5C787880),
    text = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFAEAEB6),
    good = Color(0xFF4CD083),
    bad = Color(0xFFFF7A6B),
    isDark = true,
)

private val Light = MvColors(
    accent = Color(0xFF0B6C61),
    onAccent = Color(0xFFFFFFFF),
    background = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    field = Color(0xFFEAEAEF),
    separator = Color(0x2B3C3C43),
    text = Color(0xFF000000),
    textSecondary = Color(0xFF5E5E65),
    good = Color(0xFF17743F),
    bad = Color(0xFFC6001A),
    isDark = false,
    // L'orange clair du thème sombre serait illisible sur blanc
    warn = Color(0xFF8F5300),
)

val LocalMv = staticCompositionLocalOf { Dark }

private fun MvColors.toMaterial(): ColorScheme =
    if (isDark) darkColorScheme(
        primary = accent, onPrimary = onAccent, primaryContainer = Color(0xFF0F3A35), onPrimaryContainer = Color(0xFFB5F0E8),
        background = background, onBackground = text, surface = background, onSurface = text, surfaceVariant = Color(0xFF3A3A3C), onSurfaceVariant = textSecondary,
        surfaceContainerLowest = card, surfaceContainerLow = Color(0xFF232326), surfaceContainer = Color(0xFF2A2A2D), surfaceContainerHigh = field, surfaceContainerHighest = Color(0xFF3F3F43),
        surfaceTint = Color.Transparent, outline = Color(0xFF7C7C82), outlineVariant = separator, error = bad, onError = Color(0xFF3A0604),
        secondaryContainer = field, onSecondaryContainer = text, inverseSurface = Color(0xFF3A3A3C), inverseOnSurface = Color.White,
    ) else lightColorScheme(
        primary = accent, onPrimary = onAccent, primaryContainer = Color(0xFFD5ECE8), onPrimaryContainer = Color(0xFF07453E),
        background = background, onBackground = text, surface = background, onSurface = text, surfaceVariant = Color(0xFFE5E5EA), onSurfaceVariant = textSecondary,
        surfaceContainerLowest = card, surfaceContainerLow = Color(0xFFF7F7FA), surfaceContainer = Color(0xFFECECF1), surfaceContainerHigh = field, surfaceContainerHighest = Color(0xFFDDDDE3),
        surfaceTint = Color.Transparent, outline = Color(0xFF8A8A90), outlineVariant = separator, error = bad, onError = Color.White,
        secondaryContainer = field, onSecondaryContainer = text, inverseSurface = Color(0xFF2C2C2E), inverseOnSurface = Color.White,
    )

/** Textes un peu plus grands et plus serrés que ceux de Material. */
private val MvType = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.025).em),
    headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.012).em),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, letterSpacing = (-0.012).em),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = (-0.01).em),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

/** Couleur d'un point ou d'une pastille : l'orange y est plus vif que dans un texte, pour se voir d'un coup d'œil. */
@Composable
fun mark(color: Color): Color = if (!Palette.colors.isDark && color == Palette.colors.warn) Color(0xFFD97A00) else color

/** Couleurs des pastilles d'icône. Le rouge et l'orange restent réservés à ce qui demande de l'attention. */
object Tints {
    val blue = Color(0xFF0A6CE0); val violet = Color(0xFF6B4FD8); val pink = Color(0xFFC2307A); val teal = Color(0xFF0E7F8A); val green = Color(0xFF248A3D); val gray = Color(0xFF6B6B73)
}

/** [mode] : 0 = système, 1 = clair, 2 = sombre. */
@Composable
fun MedificheTheme(mode: Int = 0, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val colors = if (dark) Dark else Light
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalMv provides colors, LocalContentColor provides colors.text) {
        MaterialTheme(colorScheme = colors.toMaterial(), typography = MvType, content = content)
    }
}

object Palette {
    val colors: MvColors @Composable get() = LocalMv.current
}
