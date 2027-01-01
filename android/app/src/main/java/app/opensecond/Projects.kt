package app.opensecond

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Un projet vidéo : une période à remplir (une année, un été, la première année d'un enfant…). */
data class Project(val id: String, val name: String, val start: LocalDate, val end: LocalDate, val color: Long = 0xFFFF5A36,
                   val film: String = "",     // réglages du film propres au projet (JSON, vide = ceux de l'appli)
                   val keepInCloud: Boolean = false) {   // sauvegarder aussi les vidéos entières de ce projet (sinon : seulement les secondes)
    val accent: Color get() = Color(color)
    val totalDays: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt().coerceAtLeast(1)
}

data class ProjectProgress(val done: Int, val total: Int) {
    val fraction: Float get() = done.toFloat() / total
    /** Segments de l'anneau (0 à 12), au moins 1 dès la première seconde. */
    val segments: Int get() = if (done == 0) 0 else (12 * done / total).coerceIn(1, 12)
}

object Projects {
    private const val FILE = "projets"

    /** Change à chaque modification des projets : les écrans (et la couleur de l'appli) se mettent à jour. */
    var version by androidx.compose.runtime.mutableIntStateOf(0)

    fun upsert(c: Context, p: Project) {
        val list = load(c)
        save(c, if (list.any { it.id == p.id }) list.map { if (it.id == p.id) p else it } else list + p)
        version++
    }

    fun defaultProject(today: LocalDate = LocalDate.now()) =
        Project("annee-${today.year}", tr("Année {1}", today.year), LocalDate.of(today.year, 1, 1), LocalDate.of(today.year, 12, 31))

    fun load(c: Context): List<Project> {
        val raw = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("liste", null)
            ?: runCatching { File(Journal.open(c).root, "projets.json").takeIf { it.exists() }?.readText() }.getOrNull()   // nouveau téléphone
        val list = runCatching {
            val a = JSONArray(raw ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Project(it.getString("id"), it.getString("nom"), LocalDate.parse(it.getString("debut")), LocalDate.parse(it.getString("fin")),
                    it.optLong("couleur", 0xFFFF5A36), it.optString("film", ""), if (it.has("sauvegarde_videos_entieres")) it.getBoolean("sauvegarde_videos_entieres")
                        else c.getSharedPreferences("sauvegarde_options", Context.MODE_PRIVATE).getBoolean("videos_entieres", false))
            }
        }.getOrDefault(emptyList())
        return list.ifEmpty { listOf(defaultProject()) }
    }

    fun save(c: Context, list: List<Project>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("nom", it.name).put("debut", it.start.toString()).put("fin", it.end.toString()).put("couleur", it.color).put("film", it.film).put("sauvegarde_videos_entieres", it.keepInCloud)) }
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("liste", a.toString()).apply()
        runCatching {   // copie dans le journal : elle part avec les sauvegardes (Google Drive, NAS)
            val f = File(Journal.open(c).root, "projets.json")
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "projets.json.partiel"); tmp.writeText(a.toString(2)); tmp.renameTo(f)
        }
    }

    fun active(c: Context): Project {
        val list = load(c)
        val id = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("actif", null)
        return list.firstOrNull { it.id == id } ?: list.first()
    }

    /** Le projet qui suit : mois, trimestre ou année suivants, sinon une période de même durée. */
    fun nextOf(p: Project): Project {
        val s = p.start; val e = p.end
        val month = s.dayOfMonth == 1 && e == s.plusMonths(1).minusDays(1)
        val quarter = s.dayOfMonth == 1 && (s.monthValue - 1) % 3 == 0 && e == s.plusMonths(3).minusDays(1)
        val year = s.dayOfYear == 1 && e == s.plusYears(1).minusDays(1)
        val (ns, ne, name) = when {
            year -> Triple(s.plusYears(1), e.plusYears(1), tr("Année {1}", s.year + 1))
            quarter -> s.plusMonths(3).let { n -> Triple(n, n.plusMonths(3).minusDays(1), "T${(n.monthValue - 1) / 3 + 1} ${n.year}") }
            month -> s.plusMonths(1).let { n -> Triple(n, n.plusMonths(1).minusDays(1),
                n.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " ${n.year}") }
            else -> e.plusDays(1).let { n -> Triple(n, n.plusDays(p.totalDays - 1L), "${p.name} (suite)") }
        }
        return Project("p-${System.currentTimeMillis()}", name, ns, ne, p.color, p.film)
    }

    /** Que faire des projets terminés dans la sauvegarde : « garder », « secondes » ou « supprimer ». */
    fun finishedPolicy(c: Context) = c.getSharedPreferences("sauvegarde_options", Context.MODE_PRIVATE).getString("projets_termines", "garder") ?: "garder"
    fun setFinishedPolicy(c: Context, v: String) { c.getSharedPreferences("sauvegarde_options", Context.MODE_PRIVATE).edit().putString("projets_termines", v).apply(); version++ }

    private fun around(c: Context, date: LocalDate) = load(c).filter { !date.isBefore(it.start) && !date.isAfter(it.end) }

    /** Ce jour doit-il avoir sa vidéo entière dans la sauvegarde ? (un de ses projets le demande, et n'est pas terminé-allégé) */
    fun wantsFull(c: Context, date: LocalDate): Boolean {
        val now = LocalDate.now(); val policy = finishedPolicy(c)
        return around(c, date).any { it.keepInCloud && (!it.end.isBefore(now) || policy == "garder") }
    }
    fun onlySeconds(c: Context, date: LocalDate) = !wantsFull(c, date)

    /** Ce jour doit-il disparaître de la sauvegarde ? (tous ses projets sont terminés, et le réglage dit « supprimer ») */
    fun dropFromBackup(c: Context, date: LocalDate): Boolean {
        if (finishedPolicy(c) != "supprimer") return false
        val now = LocalDate.now(); val inside = around(c, date)
        return inside.isNotEmpty() && inside.all { it.end.isBefore(now) }
    }

    /** Supprime un projet (jamais le dernier). Les secondes ne sont pas touchées. */
    fun delete(c: Context, p: Project) {
        val list = load(c)
        if (list.size <= 1) return
        val rest = list.filter { it.id != p.id }
        save(c, rest)
        if (active(c).id == p.id || rest.none { it.id == active(c).id }) setActive(c, rest.firstOrNull { it.start <= LocalDate.now() && it.end >= LocalDate.now() } ?: rest.first())
        version++
    }

    fun setActive(c: Context, p: Project) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("actif", p.id).apply()
        version++
    }

    fun progress(journal: Journal, p: Project, today: LocalDate = LocalDate.now()): ProjectProgress {
        val last = if (p.end.isBefore(today)) p.end else today
        val done = if (last.isBefore(p.start)) 0 else journal.between(p.start, last).size
        return ProjectProgress(done, p.totalDays)
    }

    /**
     * Change l'icône de l'appli (option) : l'anneau se remplit au fil du projet.
     * Appelé quand on quitte l'appli, car certains lanceurs la ferment au changement d'icône.
     */
    fun applyIcon(c: Context, enabled: Boolean, segments: Int) {
        val pm = c.packageManager
        val wanted = if (enabled) "app.opensecond.LauncherP%02d".format(segments) else "app.opensecond.Launcher"
        val all = listOf("app.opensecond.Launcher") + (0..12).map { "app.opensecond.LauncherP%02d".format(it) }
        fun state(n: String) = pm.getComponentEnabledSetting(ComponentName(c.packageName, n))
        val wantedOn = state(wanted).let { it == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (it == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && wanted == "app.opensecond.Launcher") }
        val othersOff = all.filter { it != wanted }.all { n ->
            state(n).let { it == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                (it == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && n != "app.opensecond.Launcher") }
        }
        if (wantedOn && othersOff) return
        pm.setComponentEnabledSetting(ComponentName(c.packageName, wanted), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it != wanted }.forEach {
            pm.setComponentEnabledSetting(ComponentName(c.packageName, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}

/** Ce que la sauvegarde garde de ce projet, en clair. */
fun backupLabel(c: Context, p: Project): String {
    val ended = p.end.isBefore(LocalDate.now())
    val policy = Projects.finishedPolicy(c)
    return when {
        ended && policy == "supprimer" -> tr("💾 Retiré de la sauvegarde (projet terminé) : seulement sur ce téléphone")
        ended && policy == "secondes" -> tr("💾 Sauvegarde : seulement les secondes (projet terminé)")
        p.keepInCloud -> tr("💾 Sauvegarde : secondes et vidéos entières")
        else -> tr("💾 Sauvegarde : seulement les secondes")
    }
}

/** L'anneau de 12 segments du logo, rempli selon l'avancée du projet. */
@Composable
fun ProjectRing(segments: Int, size: Int = 44, color: Color = MaterialTheme.colorScheme.primary) {
    Canvas(Modifier.size(size.dp)) {
        val stroke = this.size.width * 0.16f
        val inset = stroke / 2
        val arc = Size(this.size.width - stroke, this.size.height - stroke)
        for (i in 0 until 12) {
            drawArc(
                color = if (i < segments) color else color.copy(alpha = 0.22f),
                startAngle = -90f + i * 30f + 3f, sweepAngle = 24f, useCenter = false,
                topLeft = Offset(inset, inset), size = arc, style = Stroke(stroke),
            )
        }
    }
}

private val dfmt = DateTimeFormatter.ofPattern("d MMM yyyy", FR)
private fun millis(d: LocalDate) = d.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

/** Choisir, créer, modifier ou supprimer un projet. startWith = "nouveau" ou l'id d'un projet à modifier. */
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProjectSheet(journal: Journal, refresh: Int, onDismiss: () -> Unit, startWith: String? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val v = Projects.version
    val projects = remember(v) { Projects.load(context) }
    val active = remember(v) { Projects.active(context) }
    var editing by remember { mutableStateOf<Project?>(if (startWith != null && startWith != "nouveau") projects.firstOrNull { it.id == startWith } else null) }
    var creating by remember { mutableStateOf(startWith == "nouveau") }
    var deleting by remember { mutableStateOf<Project?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text(tr("Mes projets ({1})", projects.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(tr("Un projet, c'est une période à remplir, une seconde par jour : une année, un été, la première année d'un enfant… Fais glisser la carte de la flamme pour passer de l'un à l'autre. Les projets terminés restent ici, pour les revoir quand tu veux."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            // en cours et à venir, puis l'historique des projets terminés (du plus récent au plus ancien)
            val now = LocalDate.now()
            listOf(
                tr("En cours et à venir") to projects.filter { !it.end.isBefore(now) }.sortedBy { it.start },
                tr("🏁 Projets terminés") to projects.filter { it.end.isBefore(now) }.sortedByDescending { it.start },
            ).forEach { (title, group) -> if (group.isNotEmpty()) {
            Text(title, Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            group.forEach { p ->
                val pr by produceState(ProjectProgress(0, p.totalDays), p, refresh) { value = withContext(Dispatchers.IO) { Projects.progress(journal, p) } }
                val shots by produceState(emptyList<DayEntry>(), p, refresh) {
                    value = withContext(Dispatchers.IO) {
                        val all = journal.between(p.start, if (p.end.isBefore(LocalDate.now())) p.end else LocalDate.now())
                        if (all.size <= 40) all else all.filterIndexed { i, _ -> i % ((all.size + 39) / 40) == 0 }   // au plus ~40 vignettes
                    }
                }
                Row(Modifier.fillMaxWidth().clickable { Projects.setActive(context, p) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = p.id == active.id, onClick = { Projects.setActive(context, p) })
                    ProjectRing(pr.segments, 34, p.accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, color = p.accent)
                        Text(tr("{1} → {2} · {3} / {4} jours", p.start.format(dfmt), p.end.format(dfmt), pr.done, pr.total),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(progress = { pr.fraction }, color = p.accent, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        Text(backupLabel(context, p), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (shots.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            shots.forEach { e -> Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(p.accent.copy(alpha = 0.2f))) { Thumb(journal, e, Modifier.size(14.dp)) } }
                        }
                    }
                    TextButton(onClick = { editing = p }) { Text(tr("Modifier")) }
                    if (projects.size > 1) androidx.compose.material3.IconButton(onClick = { deleting = p }) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Delete, tr("Supprimer ce projet"), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            } }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { creating = true }) { Text(tr("＋ Nouveau projet")) }
            Text(tr("Tes secondes ne sont jamais supprimées avec un projet : il ne fait que choisir une période."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    deleting?.let { d -> DeleteProjectDialog(d, onDismiss = { deleting = null }) { Projects.delete(context, d); deleting = null } }
    if (creating) ProjectDialog(null, canDelete = false, onDismiss = { creating = false }, onDelete = {}) { p ->
        Projects.upsert(context, p); Projects.setActive(context, p); creating = false
    }
    editing?.let { e ->
        ProjectDialog(e, canDelete = projects.size > 1, onDismiss = { editing = null },
            onDelete = { Projects.delete(context, e); editing = null }) { p ->
            Projects.upsert(context, p); editing = null
        }
    }
}

@Composable
fun DeleteProjectDialog(p: Project, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(tr("Supprimer « {1} » ?", p.name)) },
        text = { Text(tr("Seul le projet disparaît : toutes tes secondes restent dans ton journal (et dans tes sauvegardes). Pense à exporter son film avant, si ce n'est pas déjà fait.")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Supprimer"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } })
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProjectDialog(initial: Project?, canDelete: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (Project) -> Unit) {
    val today = remember { LocalDate.now() }
    var kind by remember { mutableStateOf(if (initial == null) "annee" else "perso") }
    var name by remember { mutableStateOf(initial?.name ?: tr("Année {1}", today.year)) }
    var start by remember { mutableStateOf(initial?.start ?: LocalDate.of(today.year, 1, 1)) }
    var end by remember { mutableStateOf(initial?.end ?: LocalDate.of(today.year, 12, 31)) }
    var color by remember { mutableStateOf(initial?.color ?: 0xFFFF5A36) }
    var pickOne by remember { mutableStateOf(false) }
    var pickRange by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun preset(k: String) {
        kind = k
        when (k) {
            "annee" -> { name = tr("Année {1}", today.year); start = LocalDate.of(today.year, 1, 1); end = LocalDate.of(today.year, 12, 31) }
            "ete" -> { name = tr("Été {1}", today.year); start = LocalDate.of(today.year, 6, 21); end = LocalDate.of(today.year, 9, 22); color = 0xFFE8A200 }
            "naissance" -> { name = tr("Sa première année"); start = today; end = today.plusYears(1).minusDays(1); color = 0xFF4FA3D1; pickOne = true }
            "perso" -> { if (initial == null) name = tr("Mon projet"); pickRange = true }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) tr("Nouveau projet") else tr("Modifier le projet")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initial == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("annee" to tr("📅 Une année"), "ete" to tr("☀️ Un été"), "naissance" to tr("👶 Une naissance"), "perso" to tr("✏️ Mes dates")).forEach { (id, l) ->
                        FilterChip(selected = kind == id, onClick = { preset(id) }, label = { Text(l) })
                    }
                }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text(tr("Nom")) }, singleLine = true)
                TextButton(onClick = { if (kind == "naissance") pickOne = true else pickRange = true }) {
                    Text("📅 ${start.format(dfmt)} → ${end.format(dfmt)}")
                }
                if (kind == "naissance") Text(tr("Choisis le jour de naissance : le projet dure un an à partir de ce jour."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(tr("Couleur du projet"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PROJECT_COLORS.forEach { (c, label) ->
                        Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c))
                            .border(if (color == c) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape)
                            .clickable { color = c }, contentAlignment = Alignment.Center) {
                            if (color == c) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(tr("L'appli prend cette couleur quand ce projet est choisi."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (initial != null && canDelete) TextButton(onClick = { confirmDelete = true }) {
                    Text(tr("Supprimer ce projet"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !end.isBefore(start), onClick = {
                onSave(Project(initial?.id ?: "p-${System.currentTimeMillis()}", name.trim(), start, end, color, initial?.film ?: "", initial?.keepInCloud ?: false))
            }) { Text(if (initial == null) tr("Créer") else tr("Enregistrer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(tr("Supprimer « {1} » ?", initial?.name)) },
        text = { Text(tr("Seul le projet disparaît : toutes tes secondes restent dans ton journal.")) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Supprimer")) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Annuler")) } })
    if (pickOne) {
        val st = rememberDatePickerState(initialSelectedDateMillis = millis(start))
        DatePickerDialog(onDismissRequest = { pickOne = false },
            confirmButton = { TextButton(onClick = {
                st.selectedDateMillis?.let { start = date(it); end = start.plusYears(1).minusDays(1) }; pickOne = false
            }) { Text(tr("Valider")) } },
            dismissButton = { TextButton(onClick = { pickOne = false }) { Text(tr("Annuler")) } }) { DatePicker(st) }
    }
    if (pickRange) {
        val st = rememberDateRangePickerState(initialSelectedStartDateMillis = millis(start), initialSelectedEndDateMillis = millis(end))
        DatePickerDialog(onDismissRequest = { pickRange = false },
            confirmButton = { TextButton(onClick = {
                val a = st.selectedStartDateMillis; val b = st.selectedEndDateMillis ?: a
                if (a != null && b != null) { start = date(a); end = date(b) }
                pickRange = false
            }) { Text(tr("Valider")) } },
            dismissButton = { TextButton(onClick = { pickRange = false }) { Text(tr("Annuler")) } }) {
            DateRangePicker(st, Modifier.weight(1f), title = { Text(tr("Début et fin du projet"), Modifier.padding(16.dp)) })
        }
    }
}
