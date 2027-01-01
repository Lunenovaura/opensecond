package app.opensecond

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** Langue des dates et des nombres : celle de l'appli. */
val FR: Locale get() = I18n.locale

@Composable
fun LogoTile(size: Int = 30, onColor: Boolean = false) {
    // sur la barre de couleur : tuile blanche, marque de la couleur du projet
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.23f).dp)).background(if (onColor) Color.White else Orange), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_mark), null, tint = if (onColor) MaterialTheme.colorScheme.primary else Color.White, modifier = Modifier.size((size * 0.76f).dp))
    }
}

/** Couleur des icônes de la barre d'état (heure, batterie) : claires sur le bandeau de couleur, sinon selon le thème. */
@Composable
fun StatusBarIcons(light: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val darkTheme = MaterialTheme.colorScheme.background.red < 0.5f
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !light && !darkTheme
    }
}

/** Barre du haut de la couleur du projet choisi : elle change quand on passe d'un projet à l'autre. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun brandBarColors() = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.primary, titleContentColor = Color.White,
    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
)

/**
 * La flamme de la série, dessinée (volumes, reflets, cœur jaune) : elle ne dépend pas
 * des émojis du téléphone, donc elle est la même partout. Elle respire, se balance et vacille.
 */
@Composable
fun Flame(alive: Boolean, size: Int = 44) {
    val t = rememberInfiniteTransition(label = "flamme")
    val k by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "k")
    val f by t.animateFloat(0f, 1f, infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "f")
    val a = if (alive) k else 0.5f
    val fl = if (alive) f else 0.5f
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size((size * 1.5f).dp)) {
        if (alive) Box(
            Modifier.size((size * 1.4f).dp).graphicsLayer { scaleX = 0.9f + 0.15f * a; scaleY = scaleX; alpha = 0.5f + 0.3f * a }
                .background(Brush.radialGradient(listOf(Color(0xB3FF7828), Color(0x00FF7828))), CircleShape)
        )
        Canvas(Modifier.size(size.dp).graphicsLayer {
            scaleY = 1f + 0.05f * a + 0.02f * fl; scaleX = 1f - 0.02f * a
            rotationZ = -3f + 6f * a
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.95f)
        }) {
            val u = this.size.width / 100f
            val sway = (a - 0.5f) * 8f + (fl - 0.5f) * 2f
            fun P(block: Path.() -> Unit) = Path().apply(block)
            val outer = P {
                moveTo((50 + sway) * u, 3 * u)
                cubicTo((60 + sway * 0.6f) * u, 22 * u, 84 * u, 34 * u, 84 * u, 62 * u)
                cubicTo(84 * u, 83 * u, 69 * u, 97 * u, 50 * u, 97 * u)
                cubicTo(31 * u, 97 * u, 16 * u, 83 * u, 16 * u, 62 * u)
                cubicTo(16 * u, 48 * u, 24 * u, 39 * u, (31 + sway * 0.4f) * u, 28 * u)
                cubicTo(33 * u, 41 * u, 39 * u, 46 * u, 44 * u, 46 * u)
                cubicTo(39 * u, 30 * u, (44 + sway * 0.5f) * u, 15 * u, (50 + sway) * u, 3 * u)
                close()
            }
            val middle = P {
                moveTo((52 + sway * 0.7f) * u, 32 * u)
                cubicTo(61 * u, 45 * u, 71 * u, 54 * u, 71 * u, 70 * u)
                cubicTo(71 * u, 84 * u, 62 * u, 93 * u, 50 * u, 93 * u)
                cubicTo(38 * u, 93 * u, 29 * u, 84 * u, 29 * u, 71 * u)
                cubicTo(29 * u, 60 * u, 37 * u, 53 * u, 41 * u, 45 * u)
                cubicTo(43 * u, 54 * u, 47 * u, 57 * u, 50 * u, 57 * u)
                cubicTo(48 * u, 49 * u, 49 * u, 41 * u, (52 + sway * 0.7f) * u, 32 * u)
                close()
            }
            val core = P {
                moveTo((50 + sway * 0.4f) * u, (57 - fl * 3) * u)
                cubicTo(57 * u, 66 * u, 62 * u, 71 * u, 62 * u, 79 * u)
                cubicTo(62 * u, 87 * u, 56 * u, 92 * u, 50 * u, 92 * u)
                cubicTo(44 * u, 92 * u, 38 * u, 87 * u, 38 * u, 79 * u)
                cubicTo(38 * u, 72 * u, 44 * u, 66 * u, (50 + sway * 0.4f) * u, (57 - fl * 3) * u)
                close()
            }
            val c = if (alive) listOf(Color(0xFFFF9A3C), Color(0xFFF2542D), Color(0xFFC7321C)) else listOf(Color(0xFFBDBDBD), Color(0xFF9A9A9A), Color(0xFF7A7A7A))
            val m = if (alive) listOf(Color(0xFFFFD04D), Color(0xFFFF8A26)) else listOf(Color(0xFFDADADA), Color(0xFFB0B0B0))
            val y = if (alive) listOf(Color(0xFFFFFBE6), Color(0xFFFFE27A)) else listOf(Color(0xFFF2F2F2), Color(0xFFD0D0D0))
            // corps : lumière en haut à gauche, ombre en bas à droite, pour le volume
            drawPath(outer, Brush.radialGradient(c, center = Offset(38 * u, 45 * u), radius = 70 * u))
            drawPath(outer, Brush.linearGradient(listOf(Color(0x00000000), Color(0x40000000)), start = Offset(40 * u, 40 * u), end = Offset(90 * u, 100 * u)))
            drawPath(middle, Brush.radialGradient(m, center = Offset(46 * u, 74 * u), radius = 38 * u))
            drawPath(core, Brush.radialGradient(y, center = Offset(48 * u, 82 * u), radius = 18 * u))
            // reflet brillant sur le flanc gauche
            drawOval(Brush.linearGradient(listOf(Color(0x80FFFFFF), Color(0x00FFFFFF)), start = Offset(26 * u, 50 * u), end = Offset(34 * u, 80 * u)),
                topLeft = Offset(23 * u, 50 * u), size = Size(9 * u, 26 * u))
        }
    }
}

/** Interrupteur bien visible, avec son texte à gauche et un vrai espace entre les deux. */
@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = Color(0xFF6B6D75),
                uncheckedTrackColor = Color(0xFFE2E1DD),
                uncheckedBorderColor = Color(0xFF9B9DA6),
            ),
        )
    }
}
