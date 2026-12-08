package sk.altea.launcher.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

data class Accent(val name: String, val color: Color)

val Accents = listOf(
    Accent("Medená", Color(0xFFE0703A)),
    Accent("Racing modrá", Color(0xFF3D8BFF)),
    Accent("Červená", Color(0xFFE5383B)),
    Accent("Petrolejová", Color(0xFF1EC8B0)),
    Accent("Fialová", Color(0xFF9B6BFF)),
    Accent("Limetková", Color(0xFFA7D930)),
)

object Palette {
    val Bg0 = Color(0xFF07090D)
    val Bg1 = Color(0xFF111620)
    val Card = Color.White.copy(alpha = 0.045f)
    val CardBorder = Color.White.copy(alpha = 0.08f)
    val Dialog = Color(0xFF141922)
    val TextSecondary = Color(0xFF9AA3B2)
    val TextMuted = Color(0xFF5E6776)
}

@Composable
fun AlteaTheme(accent: Color, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        secondary = accent,
        background = Palette.Bg0,
        onBackground = Color.White,
        surface = Palette.Dialog,
        onSurface = Color.White,
        surfaceVariant = Color(0xFF1C2230),
        onSurfaceVariant = Palette.TextSecondary,
        outline = Color(0xFF2C3444),
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}
