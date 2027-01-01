package app.opensecond

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilmScreen(journal: Journal, prefs: Prefs, refresh: Int, modifier: Modifier, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    var period by remember { mutableStateOf("annee") }
    var aspect by remember(prefs.aspect) { mutableStateOf(prefs.aspect) }
    var progress by remember { mutableIntStateOf(-1) }
    var result by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val (start, end, label) = when (period) {
        "mois" -> Triple(YearMonth.from(today).atDay(1), today,
            today.month.getDisplayName(TextStyle.FULL_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " " + today.year)
        "tout" -> Triple(LocalDate.of(2000, 1, 1), today, "Depuis le début")
        else -> Triple(LocalDate.of(today.year, 1, 1), today, "Année ${today.year}")
    }
    val entries by produceState(emptyList<DayEntry>(), period, refresh) { value = journal.between(start, end) }
    val total = entries.sumOf { it.duration }

    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Mon film", fontWeight = FontWeight.Bold) }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val first = entries.firstOrNull()
            val frame = Modifier.fillMaxWidth().aspectRatio(aspect.split(":").let { (a, b) -> a.toFloat() / b.toFloat() }).clip(RoundedCornerShape(12.dp))
            if (first != null) {
                if (first.type == "video") LoopingVideo(Uri.fromFile(first.file), 0L, (first.duration * 1000).toLong(), prefs.fit, frame)
                else Thumb(journal, first, frame)
            }
            Text("${entries.size} séquence${if (entries.size > 1) "s" else ""} · ${(total / 60).toInt()} min ${"%02d".format((total % 60).toInt())} s",
                fontWeight = FontWeight.SemiBold)

            Text("Période", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("annee" to "Cette année", "mois" to "Ce mois-ci", "tout" to "Tout").forEach { (id, l) ->
                    FilterChip(selected = period == id, onClick = { period = id; result = null }, label = { Text(l) })
                }
            }
            Text("Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ASPECTS.forEach { (id, name, _) -> FilterChip(selected = aspect == id, onClick = { aspect = id; result = null }, label = { Text("$name $id") }) }
            }
            if (aspect != prefs.aspect) Text("Format changé pour cet export seulement : vérifie le cadrage.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary)
            Text("Qualité 1080p, son des vidéos. Musique, texte et date incrustés : bientôt.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (progress >= 0) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Montage en cours… $progress %", style = MaterialTheme.typography.bodySmall)
            } else {
                Button(
                    onClick = {
                        error = null; result = null; progress = 0
                        scope.launch {
                            try {
                                val name = "OpenSecond ${label.replace(" ", "-")}"
                                result = Exporter.export(context, entries, aspect, prefs.fit, name) { progress = it }
                                snackbar.showSnackbar("Film enregistré dans ta galerie (Films/OpenSecond) ✓")
                            } catch (e: Exception) {
                                error = "Le montage a échoué : ${e.message ?: "erreur inconnue"}"
                            }
                            progress = -1
                        }
                    },
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Créer le film · $label", fontWeight = FontWeight.Bold) }
            }
            result?.let { uri ->
                OutlinedButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }, Modifier.fillMaxWidth()) { Text("▶ Regarder le film") }
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Partager le film"))
                    }
                }, Modifier.fillMaxWidth()) { Text("Partager") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
