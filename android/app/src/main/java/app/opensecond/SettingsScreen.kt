package app.opensecond

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import kotlin.math.roundToInt
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

const val KOFI = "https://ko-fi.com/opensecond"
const val GITHUB = "https://github.com/Lunenovaura/opensecond"

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    journal: Journal, prefs: Prefs, update: (Prefs) -> Unit, onReplayGuide: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> update(prefs.copy(remindersOn = ok)) }
    var fontsVersion by remember { mutableIntStateOf(0) }
    val fonts = remember(fontsVersion, journal) { journal.fonts() }
    var fontMsg by remember { mutableStateOf<String?>(null) }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            } ?: "police.ttf"
            runCatching { withContext(Dispatchers.IO) { journal.importFont(context, uri, name) } }
                .onSuccess { fontMsg = tr("✓ {1} importée", it.nameWithoutExtension); fontsVersion++ }
                .onFailure { fontMsg = it.message ?: tr("Police illisible") }
        }
    }
    var moving by remember { mutableStateOf(false) }
    var moveConfirm by remember { mutableStateOf<String?>(null) }
    var moveMsg by remember { mutableStateOf<String?>(null) }
    val size by produceState(0L, journal) { value = withContext(Dispatchers.IO) { journal.sizeBytes() } }
    fun pickTime(initial: Int, onPicked: (Int) -> Unit) =
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, true).show()

    Scaffold(modifier = modifier, topBar = { StatusBarIcons(light = false); TopAppBar(title = { Text(tr("Réglages"), fontWeight = FontWeight.Bold) }) }) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {

            // ---------------- réglages du projet choisi (suivent la carte qu'on fait glisser dans l'Agenda)
            val pv = Projects.version
            val projects = remember(pv) { Projects.load(context) }
            val project = remember(pv) { Projects.active(context) }
            var projectSheet by remember { mutableStateOf<String?>(null) }
            var deleteProject by remember { mutableStateOf(false) }
            Text(tr("Projet"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, project.accent.copy(alpha = 0.6f))) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        projects.forEach { p ->
                            FilterChip(selected = p.id == project.id, onClick = { Projects.setActive(context, p) }, label = { Text(p.name) },
                                leadingIcon = { Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.accent)) })
                        }
                        AssistChip(onClick = { projectSheet = "nouveau" }, label = { Text(tr("＋ Nouveau")) })
                    }
                    Text(tr("{1} · du {2} au {3}", project.name, project.start.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", FR)), project.end.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", FR))),
                        fontWeight = FontWeight.SemiBold)
                    Note(tr("Tout ce qui est dans ce cadre (et le texte et la musique de l'onglet Film) est propre à ce projet. Fais glisser la carte de la flamme dans l'Agenda pour changer de projet."))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { projectSheet = project.id }) { Text(tr("Nom, dates et couleur")) }
                        if (projects.size > 1) TextButton(onClick = { deleteProject = true }) { Text(tr("Supprimer"), color = MaterialTheme.colorScheme.error) }
                    }
                    if (deleteProject) DeleteProjectDialog(project, onDismiss = { deleteProject = false }) { Projects.delete(context, project); deleteProject = false }
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp), color = project.accent.copy(alpha = 0.3f))
                    Text(tr("🎬 Le film de ce projet"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Label(tr("Durée des séquences"))
                var customDur by remember(project.id) { mutableStateOf(prefs.durationS !in DURATIONS) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DURATIONS.forEach { d -> FilterChip(selected = !customDur && prefs.durationS == d, onClick = { customDur = false; update(prefs.copy(durationS = d)) }, label = { Text(fmtSeconds(d)) }) }
                    FilterChip(selected = customDur, onClick = { customDur = true }, label = { Text(if (customDur) tr("Personnalisée : {1}", fmtSeconds(prefs.durationS)) else tr("Personnalisée")) })
                }
                if (customDur) {
                    androidx.compose.material3.Slider(prefs.durationS, { v -> update(prefs.copy(durationS = (Math.round(v * 2) / 2f).coerceIn(0.5f, 10f))) },
                        valueRange = 0.5f..10f, steps = 18)
                    Note(tr("De 0,5 à 10 secondes, par demi-seconde."))
                }
                Note(tr("S'applique aux séquences que tu ajoutes à partir de maintenant."))
                Label(tr("Format du film"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ASPECTS.forEach { (id, name, _) -> FilterChip(selected = prefs.aspect == id, onClick = { update(prefs.copy(aspect = id)) }, label = { Text("$name $id") }) }
                }
                Label(tr("Si une vidéo n'a pas ce format"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = prefs.fit == "recadrer", onClick = { update(prefs.copy(fit = "recadrer")) }, label = { Text(tr("Recadrer (zoom)")) })
                    FilterChip(selected = prefs.fit == "bandes", onClick = { update(prefs.copy(fit = "bandes")) }, label = { Text(tr("Fond noir")) })
                    FilterChip(selected = prefs.fit == "flou", onClick = { update(prefs.copy(fit = "flou")) }, label = { Text(tr("Fond flouté")) })
                }
                Note(tr("Tes vidéos ne sont jamais modifiées : le format ne sert qu'au montage."))
                Label(tr("Sauvegarde de ce projet"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !project.keepInCloud, onClick = { Projects.upsert(context, project.copy(keepInCloud = false)) }, label = { Text(tr("Seulement les secondes")) })
                    FilterChip(selected = project.keepInCloud, onClick = { Projects.upsert(context, project.copy(keepInCloud = true)) }, label = { Text(tr("Aussi les vidéos entières")) })
                }
                Note(if (project.keepInCloud) tr("Plus lourd, mais tu pourras rechoisir le moment même sur un nouveau téléphone.")
                    else tr("Très léger. Idéal si tes vidéos sont déjà sauvegardées (Google Photos…)."))
                if (BackupMethod.get(context) == "serveur" && project.keepInCloud) Note(tr("Le serveur Docker reçoit pour l'instant les secondes seulement ; les vidéos entières vont sur Google Drive et le NAS."))
                Label(tr("⚡ Remplissage rapide"))
                var qfOpen by remember { mutableStateOf(false) }
                var qfShown by remember(project.id) { mutableStateOf(!QuickFill.hidden(context, project.id)) }
                OutlinedButton(onClick = { qfOpen = true }) { Text(tr("Remplir les jours vides avec ma galerie")) }
                ToggleRow(tr("Bouton dans l'agenda"), tr("Affiché sous le mois en cours quand des jours vides peuvent être remplis."), qfShown) {
                    QuickFill.setHidden(context, project.id, !it); qfShown = it
                }
                if (qfOpen) QuickFillDialog(journal, prefs, project, java.time.LocalDate.now(), onDismiss = { qfOpen = false }) { msg ->
                    qfOpen = false; android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
                }
                }
            }
            projectSheet?.let { ProjectSheet(journal, 0, onDismiss = { projectSheet = null }, startWith = it) }

            Spacer(Modifier.height(6.dp))
            Text(tr("Réglages de l'appli"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

            Section(tr("🔔 Notifications")) {
                ToggleRow(tr("Recevoir des notifications"), tr("Seulement les jours où ta seconde manque."), prefs.remindersOn) { on ->
                    if (on && Build.VERSION.SDK_INT >= 33) askNotif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else update(prefs.copy(remindersOn = on))
                }
                if (prefs.remindersOn) {
                    Label(tr("📸 Notifications surprise, à une heure au hasard"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to tr("Aucun"), 1 to tr("1 par jour"), 2 to tr("2 par jour")).forEach { (n, l) ->
                            FilterChip(selected = prefs.surpriseCount == n, onClick = { update(prefs.copy(surpriseCount = n)) }, label = { Text(l) })
                        }
                    }
                    if (prefs.surpriseCount > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Entre"), Modifier.padding(end = 4.dp))
                            TextButton(onClick = { pickTime(prefs.surpriseFrom * 60) { update(prefs.copy(surpriseFrom = (it / 60).coerceAtMost(prefs.surpriseTo - 1))) } }) { Text(fmtTime(prefs.surpriseFrom * 60)) }
                            Text("et")
                            TextButton(onClick = { pickTime(prefs.surpriseTo * 60) { update(prefs.copy(surpriseTo = (it / 60).coerceAtLeast(prefs.surpriseFrom + 1))) } }) { Text(fmtTime(prefs.surpriseTo * 60)) }
                        }
                        val times = (0 until prefs.surpriseCount).joinToString(" et ") { fmtTime(Reminder.surpriseTime(prefs, LocalDate.now(), it).let { t -> t.hour * 60 + t.minute }) }
                        Note(tr("Tu ne sais pas quand elle arrive : filme ce qui se passe, là, tout de suite, sans mise en scène. Aujourd'hui : {1}.", times))
                    }
                    ToggleRow(tr("🔥 Notification de fin de journée"), tr("« Ta flamme va s'éteindre » si tu n'as pas encore ta seconde."), prefs.eveningOn) { update(prefs.copy(eveningOn = it)) }
                    if (prefs.eveningOn) TextButton(onClick = { pickTime(prefs.eveningHour * 60 + prefs.eveningMinute) { update(prefs.copy(eveningHour = it / 60, eveningMinute = it % 60)) } }) {
                        Text(tr("À ") + fmtTime(prefs.eveningHour * 60 + prefs.eveningMinute))
                    }
                    Label(tr("⏰ Notifications à heure fixe"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        prefs.fixedTimes.forEach { m -> AssistChip(onClick = { update(prefs.copy(fixedTimes = prefs.fixedTimes - m)) }, label = { Text(fmtTime(m) + "  ✕") }) }
                        AssistChip(onClick = { pickTime(12 * 60) { m -> update(prefs.copy(fixedTimes = (prefs.fixedTimes + m).distinct().sorted().take(8))) } }, label = { Text(tr("＋ Ajouter")) })
                    }
                }
            }

            Section(tr("💾 Sauvegarde")) {
                BackupSection(journal) {}
            }

            Section(tr("⭕ Icône de l'appli")) {
                ToggleRow(tr("L'icône suit mon projet"), tr("L'anneau de l'icône se remplit au fil de ton projet en cours (12 étapes)."), prefs.dynamicIcon) {
                    update(prefs.copy(dynamicIcon = it))
                }
                if (prefs.dynamicIcon) {
                    Label(tr("Projet suivi par l'icône"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = projects.none { it.id == prefs.iconProject }, onClick = { update(prefs.copy(iconProject = "")) },
                            label = { Text(tr("Celui affiché dans l'Agenda")) })
                        projects.filter { !it.end.isBefore(java.time.LocalDate.now()) }.forEach { p ->
                            FilterChip(selected = prefs.iconProject == p.id, onClick = { update(prefs.copy(iconProject = p.id)) }, label = { Text(p.name) },
                                leadingIcon = { Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.accent)) })
                        }
                    }
                }
                Note(tr("L'icône change quand tu quittes l'appli. Sur certains téléphones, elle peut disparaître de l'écran d'accueil à chaque changement : il suffit de la remettre depuis la liste des applis. Le widget (bientôt) n'a pas ce souci."))
            }

            Section(tr("📂 Stockage")) {
                Text(tr("Espace utilisé : {1} Mo", "%.1f".format(size / 1_000_000.0)))
                Note(tr("Les vidéos et photos utilisées pour ton film sont rangées dans le dossier Documents/OpenSecond du téléphone. Tu peux le copier sur un ordinateur ou le sauvegarder comme tu veux. Tes vidéos entières, elles, restent dans ta galerie."))
                if (journal.root != Journal.documentsRoot(context)) Note(tr("Pour l'instant, tes secondes sont encore dans le dossier de l'appli : elles seront déplacées au prochain lancement."))
            }

            Section(tr("🔤 Polices")) {
                Note(tr("Importe tes polices (.ttf ou .otf) pour écrire la date et les légendes dans tes films."))
                fonts.forEach { f ->
                    val family = remember(f) { runCatching { FontFamily(android.graphics.Typeface.createFromFile(f)) }.getOrDefault(FontFamily.Default) }
                    Text(f.nameWithoutExtension, fontFamily = family, fontSize = 20.sp)
                }
                OutlinedButton(onClick = { pickFont.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) }) { Text(tr("＋ Importer une police")) }
                fontMsg?.let { Note(it) }
            }

            Section(tr("🌍 Langue")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = I18n.choice.isEmpty(), onClick = { I18n.set(context, "") }, label = { Text(tr("Langue du téléphone")) })
                    I18n.LANGS.forEach { (code, name) ->
                        FilterChip(selected = I18n.choice == code, onClick = { I18n.set(context, code) }, label = { Text(name) })
                    }
                }
            }

            Section(tr("🎨 Apparence")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to tr("Automatique"), "clair" to tr("☀️ Clair"), "sombre" to tr("🌙 Sombre")).forEach { (id, l) ->
                        FilterChip(selected = prefs.theme == id, onClick = { update(prefs.copy(theme = id)) }, label = { Text(l) })
                    }
                }
                Note(tr("« Automatique » suit le réglage du téléphone."))
                Spacer(Modifier.height(8.dp))
                Text(tr("Colonnes de l'agenda : {1}", prefs.agendaColumns), fontWeight = FontWeight.SemiBold)
                Slider(value = prefs.agendaColumns.toFloat(), onValueChange = { update(prefs.copy(agendaColumns = it.roundToInt())) },
                    valueRange = 1f..7f, steps = 5)
                Note(if (prefs.agendaColumns >= 7) tr("7 : le calendrier classique, une ligne par semaine.")
                     else tr("De grandes miniatures, les jours à la suite. Moins de colonnes = des images plus grandes."))
                TextButton(onClick = onReplayGuide) { Text(tr("Revoir le guide de démarrage")) }
            }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                border = BorderStroke(1.dp, Sky.copy(alpha = 0.6f)),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(tr("💛 Soutenir le projet"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(tr("OpenSecond est gratuite, sans publicité et sans collecte de données. Elle est développée sur du temps libre. Si elle te plaît, un petit don aide à la faire vivre."),
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { open(KOFI) }, Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Sky, contentColor = Color(0xFF0D3550))) { Text(tr("☕ Faire un don sur Ko-fi"), fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(6.dp))
                    Text(tr("Merci ! Même sans don, parler de l'appli autour de toi, ça aide beaucoup."), style = MaterialTheme.typography.bodySmall)
                }
            }

            Section(tr("ℹ️ À propos")) {
                Text(tr("OpenSecond {1} — libre (AGPL-3.0)", appVersion(context)))
                if (!BuildConfig.IS_TEST) ToggleRow(tr("Me prévenir des nouvelles versions"),
                    tr("Une fois par jour, l'appli demande à GitHub le numéro de la dernière version. Aucune donnée n'est envoyée. Inutile si tu passes par F-Droid, le Play Store ou Obtainium."),
                    prefs.updateCheck) { update(prefs.copy(updateCheck = it)) }
                TextButton(onClick = { open(GITHUB) }) { Text(tr("Le projet sur GitHub")) }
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
