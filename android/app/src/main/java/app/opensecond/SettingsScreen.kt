package app.opensecond

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val KOFI = "https://ko-fi.com/opensecond"
const val GITHUB = "https://github.com/Lunenovaura/opensecond"

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(journal: Journal, prefs: Prefs, update: (Prefs) -> Unit, onReplayGuide: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        update(prefs.copy(reminderOn = ok))
    }
    val size by produceState(0L) { value = journal.sizeBytes() }

    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Réglages", fontWeight = FontWeight.Bold) }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {

            Section("🎬 Mon film") {
                Label("Durée de chaque seconde")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DURATIONS.forEach { d -> FilterChip(selected = prefs.durationS == d, onClick = { update(prefs.copy(durationS = d)) }, label = { Text(fmtSeconds(d)) }) }
                }
                Note("S'applique aux secondes que tu ajoutes à partir de maintenant.")
                Label("Format du film")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ASPECTS.forEach { (id, name, _) -> FilterChip(selected = prefs.aspect == id, onClick = { update(prefs.copy(aspect = id)) }, label = { Text("$name $id") }) }
                }
                Label("Si une vidéo n'a pas ce format")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = prefs.fit == "recadrer", onClick = { update(prefs.copy(fit = "recadrer")) }, label = { Text("Recadrer (zoom)") })
                    FilterChip(selected = prefs.fit == "bandes", onClick = { update(prefs.copy(fit = "bandes")) }, label = { Text("Bandes noires") })
                }
                Note("Tes vidéos ne sont jamais modifiées : le format ne sert qu'au montage.")
                TextButton(onClick = onReplayGuide) { Text("Revoir le guide de démarrage") }
            }

            Section("🔔 Rappel") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Rappel quotidien", fontWeight = FontWeight.SemiBold)
                        Note("Seulement si la seconde du jour manque.")
                    }
                    Switch(checked = prefs.reminderOn, onCheckedChange = { on ->
                        if (on && Build.VERSION.SDK_INT >= 33) askNotif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else update(prefs.copy(reminderOn = on))
                    })
                }
                if (prefs.reminderOn) {
                    TextButton(onClick = {
                        TimePickerDialog(context, { _, h, m -> update(prefs.copy(reminderHour = h, reminderMinute = m)) },
                            prefs.reminderHour, prefs.reminderMinute, true).show()
                    }) { Text("Heure : %02d:%02d".format(prefs.reminderHour, prefs.reminderMinute)) }
                }
            }

            Section("💾 Sauvegarde") {
                Choice(prefs.backup == "telephone", Modifier.fillMaxWidth(), onClick = { update(prefs.copy(backup = "telephone")) }) {
                    Text("📱 Sur ce téléphone", fontWeight = FontWeight.Bold)
                    Text("Si le téléphone est perdu ou cassé, les secondes disparaissent avec lui.", style = MaterialTheme.typography.bodySmall)
                }
                Choice(false, Modifier.fillMaxWidth(), enabled = false, onClick = {}) {
                    Text("☁️ Google Drive · bientôt", fontWeight = FontWeight.Bold)
                    Text("Tu pourras choisir « seulement mes secondes » (très léger) ou « les vidéos entières ».", style = MaterialTheme.typography.bodySmall)
                }
                Choice(false, Modifier.fillMaxWidth(), enabled = false, onClick = {}) {
                    Text("🖥️ Mon serveur ou mon NAS · bientôt", fontWeight = FontWeight.Bold)
                    Text("Le serveur OpenSecond (Docker) ou un NAS en WebDAV, en Wi-Fi à la maison.", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { open("$GITHUB/tree/main/server") }) { Text("Installer le serveur OpenSecond") }
            }

            Section("🎨 Apparence") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "Automatique", "clair" to "☀️ Clair", "sombre" to "🌙 Sombre").forEach { (id, l) ->
                        FilterChip(selected = prefs.theme == id, onClick = { update(prefs.copy(theme = id)) }, label = { Text(l) })
                    }
                }
                Note("« Automatique » suit le réglage du téléphone.")
            }

            Section("📂 Stockage") {
                Text("Espace utilisé : ${"%.1f".format(size / 1_000_000.0)} Mo")
                Note("Dossier : Android/data/${context.packageName}/files/Une seconde — un dossier par année, un fichier par jour, lisible sans l'appli.")
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                border = BorderStroke(1.dp, Sky.copy(alpha = 0.6f)),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("💛 Soutenir le projet", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("OpenSecond est gratuite, sans publicité et sans collecte de données. Elle est développée sur du temps libre. Si elle te plaît, un petit don aide à la faire vivre.",
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { open(KOFI) }, Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Sky, contentColor = Color(0xFF0D3550))) { Text("☕ Faire un don sur Ko-fi", fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(6.dp))
                    Text("Merci ! Même sans don, parler de l'appli autour de toi, ça aide beaucoup.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Section("ℹ️ À propos") {
                Text("OpenSecond ${appVersion(context)} — libre (AGPL-3.0)")
                TextButton(onClick = { open(GITHUB) }) { Text("Le projet sur GitHub") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun appVersion(c: android.content.Context): String =
    runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "" }.getOrDefault("")

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable private fun Note(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
