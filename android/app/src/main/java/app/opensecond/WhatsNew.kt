package app.opensecond

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Fenêtre « Nouveautés » après une mise à jour. Les textes viennent des notes de version
 * (fastlane/metadata/android/<langue>/changelogs/<versionCode>.txt), copiées dans l'appli à la construction.
 */
object WhatsNew {
    private const val KEY = "nouveautes_vues"

    /** Les notes à montrer (plus récentes d'abord), ou une liste vide. */
    fun pending(c: Context, onboarded: Boolean): List<String> {
        val p = c.getSharedPreferences("reglages", Context.MODE_PRIVATE)
        val cur = BuildConfig.VERSION_CODE
        val seen = p.getInt(KEY, -1)
        if (!onboarded) { markSeen(c); return emptyList() }        // première installation : rien à annoncer
        if (seen >= cur) return emptyList()
        val from = if (seen < 0) cur else seen + 1                  // ancienne version sans ce réglage : juste la dernière
        val lang = if (FR.language == "fr") "fr-FR" else "en-US"
        return (cur downTo from).mapNotNull { v ->
            runCatching { c.assets.open("nouveautes/$lang/changelogs/$v.txt").bufferedReader().use { it.readText().trim() } }
                .getOrNull()?.takeIf { it.isNotEmpty() }
        }.take(3)
    }

    fun markSeen(c: Context) = c.getSharedPreferences("reglages", Context.MODE_PRIVATE)
        .edit().putInt(KEY, BuildConfig.VERSION_CODE).apply()
}

@Composable
fun WhatsNewDialog(onboarded: Boolean) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(WhatsNew.pending(context, onboarded)) }
    if (notes.isEmpty()) return
    AlertDialog(
        onDismissRequest = { WhatsNew.markSeen(context); notes = emptyList() },
        title = { Text(tr("🎉 Nouveautés de la version {1}", BuildConfig.VERSION_NAME)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                notes.forEachIndexed { i, n ->
                    if (i > 0) { Spacer(Modifier.height(12.dp)); Text(tr("Avant"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge); Spacer(Modifier.height(4.dp)) }
                    Text(n.lines().joinToString("\n") { it.replaceFirst(Regex("^- "), "• ") }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { WhatsNew.markSeen(context); notes = emptyList() }) { Text(tr("Super !")) } },
    )
}
