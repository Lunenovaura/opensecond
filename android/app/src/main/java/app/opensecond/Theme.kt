package app.opensecond

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Palette d'automne (docs/identite)
val Orange = Color(0xFFFF5A36)
val Sky = Color(0xFF8FCBEB)
val DeepBlue = Color(0xFF1F6FA8)
val Sun = Color(0xFFFFC94A)
val Ink = Color(0xFF1D1E22)

private val Light = lightColorScheme(
    primary = Color(0xFFF04E22), onPrimary = Color.White,
    secondary = DeepBlue, onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF5FB), onSecondaryContainer = Color(0xFF0D3550),
    tertiary = Sun, onTertiary = Ink,
    background = Color.White, onBackground = Ink,
    surface = Color.White, onSurface = Ink,
    surfaceVariant = Color(0xFFF3F2EF), onSurfaceVariant = Color(0xFF5F6068),
    outline = Color(0xFFE2E1DD),
)

private val Dark = darkColorScheme(
    primary = Orange, onPrimary = Color.White,
    secondary = Sky, onSecondary = Color(0xFF0D3550),
    secondaryContainer = Color(0xFF1E3342), onSecondaryContainer = Sky,
    tertiary = Sun, onTertiary = Ink,
    background = Color(0xFF0F1012), onBackground = Color(0xFFF3F3F5),
    surface = Color(0xFF1A1B1F), onSurface = Color(0xFFF3F3F5),
    surfaceVariant = Color(0xFF222328), onSurfaceVariant = Color(0xFF9B9DA6),
    outline = Color(0xFF2C2E34),
)

/** Couleurs proposées pour un projet : elles deviennent la couleur principale de l'appli quand le projet est choisi. */
val PROJECT_COLORS: List<Pair<Long, String>> get() = listOf(
    0xFFFF5A36 to tr("Orange"), 0xFF1F6FA8 to tr("Bleu"), 0xFF4FA3D1 to tr("Ciel"), 0xFFE8A200 to tr("Soleil"),
    0xFF2E9E6A to tr("Vert"), 0xFFE0508C to tr("Rose"), 0xFF7A5AD8 to tr("Violet"), 0xFF5F6068 to tr("Gris"),
)

@Composable
fun OpenSecondTheme(theme: String = "auto", accent: Color? = null, content: @Composable () -> Unit) {
    val dark = when (theme) { "clair" -> false; "sombre" -> true; else -> isSystemInDarkTheme() }
    var scheme = if (dark) Dark else Light
    if (accent != null) {   // toujours la couleur exacte du projet (orange compris)
        val soft = androidx.compose.ui.graphics.lerp(accent, if (dark) Color.Black else Color.White, if (dark) 0.7f else 0.88f)
        scheme = scheme.copy(primary = accent, onPrimary = Color.White, primaryContainer = soft,
            onPrimaryContainer = if (dark) Color.White else Ink, secondaryContainer = soft,
            onSecondaryContainer = if (dark) Color.White else Ink)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
