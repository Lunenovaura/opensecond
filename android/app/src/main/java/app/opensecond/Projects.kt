package app.opensecond

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Un projet vidéo : une période à remplir (une année, un été, la première année d'un enfant…). */
data class Project(val id: String, val name: String, val start: LocalDate, val end: LocalDate) {
    val totalDays: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt().coerceAtLeast(1)
}

data class ProjectProgress(val done: Int, val total: Int) {
    val fraction: Float get() = done.toFloat() / total
    /** Segments de l'anneau (0 à 12), au moins 1 dès la première seconde. */
    val segments: Int get() = if (done == 0) 0 else (12 * done / total).coerceIn(1, 12)
}

object Projects {
    private const val FILE = "projets"

    fun defaultProject(today: LocalDate = LocalDate.now()) =
        Project("annee-${today.year}", "Année ${today.year}", LocalDate.of(today.year, 1, 1), LocalDate.of(today.year, 12, 31))

    fun load(c: Context): List<Project> {
        val raw = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("liste", null)
        val list = runCatching {
            val a = JSONArray(raw ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Project(it.getString("id"), it.getString("nom"), LocalDate.parse(it.getString("debut")), LocalDate.parse(it.getString("fin")))
            }
        }.getOrDefault(emptyList())
        return list.ifEmpty { listOf(defaultProject()) }
    }

    fun save(c: Context, list: List<Project>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("nom", it.name).put("debut", it.start.toString()).put("fin", it.end.toString())) }
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("liste", a.toString()).apply()
    }

    fun active(c: Context): Project {
        val list = load(c)
        val id = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("actif", null)
        return list.firstOrNull { it.id == id } ?: list.first()
    }

    fun setActive(c: Context, p: Project) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("actif", p.id).apply()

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

/** L'anneau de 12 segments du logo, rempli selon l'avancée du projet. */
@Composable
fun ProjectRing(segments: Int, size: Int = 44, color: Color = Orange) {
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

/** Choisir, créer ou supprimer un projet. */
@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProjectSheet(journal: Journal, refresh: Int, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var version by remember { mutableStateOf(0) }
    val projects = remember(version) { Projects.load(context) }
    val active = remember(version) { Projects.active(context) }
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text("Mes projets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Un projet, c'est une période à remplir, une seconde par jour : une année, un été, la première année d'un enfant…",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            projects.forEach { p ->
                val pr by produceState(ProjectProgress(0, p.totalDays), p, refresh) { value = withContext(Dispatchers.IO) { Projects.progress(journal, p) } }
                Row(Modifier.fillMaxWidth().clickable { Projects.setActive(context, p); version++; onChanged() }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = p.id == active.id, onClick = { Projects.setActive(context, p); version++; onChanged() })
                    ProjectRing(pr.segments, 34)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        Text("${p.start.format(dfmt)} → ${p.end.format(dfmt)} · ${pr.done} / ${pr.total} jours",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(progress = { pr.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                    if (projects.size > 1) TextButton(onClick = {
                        Projects.save(context, projects.filter { it.id != p.id }); version++; onChanged()
                    }) { Text("✕") }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { creating = true }) { Text("＋ Nouveau projet") }
            Text("Tes secondes ne sont jamais supprimées avec un projet : il ne fait que choisir une période.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (creating) NewProjectDialog(onDismiss = { creating = false }) { p ->
        Projects.save(context, projects + p); Projects.setActive(context, p); creating = false; version++; onChanged()
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NewProjectDialog(onDismiss: () -> Unit, onCreate: (Project) -> Unit) {
    val today = remember { LocalDate.now() }
    var kind by remember { mutableStateOf("annee") }
    var name by remember { mutableStateOf("Année ${today.year}") }
    var start by remember { mutableStateOf(LocalDate.of(today.year, 1, 1)) }
    var end by remember { mutableStateOf(LocalDate.of(today.year, 12, 31)) }
    var pickOne by remember { mutableStateOf(false) }
    var pickRange by remember { mutableStateOf(false) }
    fun preset(k: String) {
        kind = k
        when (k) {
            "annee" -> { name = "Année ${today.year}"; start = LocalDate.of(today.year, 1, 1); end = LocalDate.of(today.year, 12, 31) }
            "ete" -> { name = "Été ${today.year}"; start = LocalDate.of(today.year, 6, 21); end = LocalDate.of(today.year, 9, 22) }
            "naissance" -> { name = "Sa première année"; start = today; end = today.plusYears(1).minusDays(1); pickOne = true }
            "perso" -> { name = "Mon projet"; pickRange = true }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouveau projet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("annee" to "📅 Une année", "ete" to "☀️ Un été", "naissance" to "👶 Une naissance", "perso" to "✏️ Mes dates").forEach { (id, l) ->
                        FilterChip(selected = kind == id, onClick = { preset(id) }, label = { Text(l) })
                    }
                }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nom") }, singleLine = true)
                TextButton(onClick = { if (kind == "naissance") pickOne = true else pickRange = true }) {
                    Text("${start.format(dfmt)} → ${end.format(dfmt)}")
                }
                if (kind == "naissance") Text("Choisis le jour de naissance : le projet dure un an à partir de ce jour.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !end.isBefore(start), onClick = {
                onCreate(Project("p-${System.currentTimeMillis()}", name.trim(), start, end))
            }) { Text("Créer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (pickOne) {
        val st = rememberDatePickerState(initialSelectedDateMillis = millis(start))
        DatePickerDialog(onDismissRequest = { pickOne = false },
            confirmButton = { TextButton(onClick = {
                st.selectedDateMillis?.let { start = date(it); end = start.plusYears(1).minusDays(1) }; pickOne = false
            }) { Text("Valider") } },
            dismissButton = { TextButton(onClick = { pickOne = false }) { Text("Annuler") } }) { DatePicker(st) }
    }
    if (pickRange) {
        val st = rememberDateRangePickerState(initialSelectedStartDateMillis = millis(start), initialSelectedEndDateMillis = millis(end))
        DatePickerDialog(onDismissRequest = { pickRange = false },
            confirmButton = { TextButton(onClick = {
                val a = st.selectedStartDateMillis; val b = st.selectedEndDateMillis ?: a
                if (a != null && b != null) { start = date(a); end = date(b) }
                pickRange = false
            }) { Text("Valider") } },
            dismissButton = { TextButton(onClick = { pickRange = false }) { Text("Annuler") } }) {
            DateRangePicker(st, Modifier.weight(1f), title = { Text("Début et fin du projet", Modifier.padding(16.dp)) })
        }
    }
}
