package app.opensecond

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

val FR: Locale = Locale.FRENCH

@Composable
fun LogoTile(size: Int = 30) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.23f).dp)).background(Orange), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_mark), null, tint = Color.White, modifier = Modifier.size((size * 0.76f).dp))
    }
}

/** La flamme de la série, qui respire et se balance doucement, avec sa lueur (comme sur la web app). */
@Composable
fun Flame(alive: Boolean, size: Int = 44) {
    val t = rememberInfiniteTransition(label = "flamme")
    val k by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "k")
    val a = if (alive) k else 0f
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size((size * 1.5f).dp)) {
        if (alive) Box(
            Modifier.size((size * 1.35f).dp).graphicsLayer { scaleX = 0.9f + 0.15f * a; scaleY = scaleX; alpha = 0.55f + 0.25f * a }
                .background(Brush.radialGradient(listOf(Color(0xCCFF7828), Color(0x00FF7828))), CircleShape)
        )
        Text("🔥", fontSize = size.sp, modifier = Modifier
            .alpha(if (alive) 1f else 0.4f)
            .graphicsLayer { scaleX = 1f + 0.08f * a; scaleY = scaleX; rotationZ = -2f + 4f * a })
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
