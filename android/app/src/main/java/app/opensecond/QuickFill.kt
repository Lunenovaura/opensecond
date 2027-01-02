package app.opensecond

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/**
 * Remplissage rapide : pour chaque jour vide d'une période, prend une vidéo de la galerie
 * filmée ce jour-là (la plus longue, en son milieu), ou une photo si on l'autorise.
 * Tout se prépare en arrière-plan, avec le sablier habituel sur chaque jour.
 */
object QuickFill {
    /** Le bouton de l'agenda peut être masqué, projet par projet ; on le retrouve dans Réglages → Projet. */
    fun hidden(c: Context, projectId: String) = c.getSharedPreferences("reglages", Context.MODE_PRIVATE).getBoolean("rr_masque_$projectId", false)
    fun setHidden(c: Context, projectId: String, v: Boolean) =
        c.getSharedPreferences("reglages", Context.MODE_PRIVATE).edit().putBoolean("rr_masque_$projectId", v).apply()

    /** Les jours vides qu'on peut remplir, avec la vidéo ou la photo choisie pour chacun. */
    suspend fun candidates(c: Context, journal: Journal, from: LocalDate, to: LocalDate, photos: Boolean): List<GalleryItem> =
        withContext(Dispatchers.IO) {
            val filled = journal.allDays()
            val out = mutableListOf<GalleryItem>()
            var d = from
            while (!d.isAfter(to)) {
                if (d !in filled && d !in Pending.days) {
                    val items = Gallery.forDay(c, d)
                    val video = items.filter { !it.isPhoto && it.durationMs >= 500 }.maxByOrNull { it.durationMs }
                    val pick = video ?: if (photos) items.firstOrNull { it.isPhoto } else null
                    if (pick != null) out += pick
                }
                d = d.plusDays(1)
            }
            out
        }

    /** Prépare et enregistre toutes les secondes, une par une, en arrière-plan. */
    fun run(c: Context, journal: Journal, prefs: Prefs, items: List<GalleryItem>, onDone: (Int, Int) -> Unit) {
        val app = c.applicationContext
        val clipMs = (prefs.durationS * 1000).toLong()
        Pending.days.addAll(items.map { it.date })
        Pending.scope.launch {
            var ok = 0; var failed = 0
            for (item in items) {
                try {
                    val out = File(app.cacheDir, "prep-auto-${item.date}." + if (item.isPhoto) "jpg" else "mp4")
                    if (item.isPhoto) {
                        Media.preparePhoto(app, item.uri, out)
                        withContext(Dispatchers.IO) {
                            journal.save(item.date, out, "photo", 2.0, 0.0, "", source = item.uri.toString(), motion = prefs.photoMotion)
                        }
                    } else {
                        val len = minOf(clipMs, item.durationMs)
                        val start = ((item.durationMs - len) / 2).coerceAtLeast(0)   // le milieu de la vidéo
                        Media.cutVideo(app, item.uri, start, len, out)
                        withContext(Dispatchers.IO) {
                            journal.save(item.date, out, "video", len / 1000.0, start / 1000.0, "", source = item.uri.toString())
                        }
                    }
                    ok++
                } catch (e: Exception) { failed++ }
                Pending.days.remove(item.date); Pending.done++
            }
            runCatching { Widgets.refresh(app) }
            onDone(ok, failed)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickFillDialog(journal: Journal, prefs: Prefs, project: Project, today: LocalDate, onDismiss: () -> Unit, onStarted: (String) -> Unit) {
    val context = LocalContext.current
    var period by remember { mutableStateOf("projet") }
    var photos by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<GalleryItem>?>(null) }
    val end = minOf(today, project.end)
    val from = if (period == "mois") maxOf(YearMonth.from(today).atDay(1), project.start) else project.start
    LaunchedEffect(period, photos) {
        items = null
        items = if (from.isAfter(end)) emptyList() else QuickFill.candidates(context, journal, from, end, photos)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("⚡ Remplissage rapide")) },
        text = {
            Column {
                Text(tr("OpenSecond remplit les jours vides de « {1} » avec une vidéo de ta galerie filmée ce jour-là : la plus longue, prise en son milieu. Tu pourras changer chaque jour ensuite.", project.name),
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(period == "projet", { period = "projet" }, { Text(tr("Tout le projet")) })
                    FilterChip(period == "mois", { period = "mois" }, { Text(tr("Ce mois-ci")) })
                }
                if (Gallery.photosAllowed(context)) {
                    FilterChip(photos, { photos = !photos }, { Text(tr("Utiliser une photo s'il n'y a pas de vidéo")) })
                }
                Spacer(Modifier.height(10.dp))
                val list = items
                if (list == null) CircularProgressIndicator(Modifier.height(24.dp))
                else Text(if (list.isEmpty()) tr("Aucun jour vide à remplir avec ta galerie sur cette période.")
                          else tr("{1} jours vides peuvent être remplis.", list.size), fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            val list = items
            TextButton(enabled = !list.isNullOrEmpty(), onClick = {
                val n = list!!.size
                QuickFill.run(context, journal, prefs, list) { _, _ -> }
                onStarted(tr("Remplissage de {1} jours en cours… Tu peux continuer à utiliser l'appli.", n))
            }) { Text(if (list.isNullOrEmpty()) tr("Remplir") else tr("Remplir {1} jours", list.size)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}
