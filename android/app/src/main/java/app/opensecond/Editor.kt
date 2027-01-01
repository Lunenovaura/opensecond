package app.opensecond

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun Editor(journal: Journal, prefs: Prefs, draft: Draft, snackbar: SnackbarHostState, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ex = draft.existing
    val clipMs = ((ex?.duration?.toFloat() ?: prefs.durationS) * 1000).toLong()
    var totalMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(if (ex != null && draft.isSource) (ex.start * 1000).toLong() else 0L) }
    var rotation by remember { mutableIntStateOf(if (ex != null && draft.isSource) ex.rotation else 0) }
    var fitOverride by remember { mutableStateOf(ex?.fit) }       // null = réglage du film
    var crop by remember { mutableStateOf(ex?.crop ?: if (draft.fromCamera) Crop() else null) }   // caméra : le cadre vu au tournage
    val existingOther = remember { if (ex == null) journal.load(draft.date) else null }
    var caption by remember { mutableStateOf(ex?.caption ?: existingOther?.caption ?: "") }
    var forward by remember { mutableStateOf(ex?.forward ?: false) }
    var motion by remember { mutableStateOf(ex?.motion ?: "zoom") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    val fit = if (crop != null) "recadrer" else (fitOverride ?: prefs.fit)

    LaunchedEffect(draft.uri) { if (!draft.isPhoto) totalMs = Media.durationMs(context, draft.uri) }

    fun save() {
        busy = true; error = null
        scope.launch {
            try {
                val out = File(context.cacheDir, "prep-${System.currentTimeMillis()}." + if (draft.isPhoto) "jpg" else "mp4")
                if (draft.isPhoto) Media.preparePhoto(context, draft.uri, out, rotation)
                else Media.cutVideo(context, draft.uri, startMs, if (totalMs in 1 until clipMs) totalMs else clipMs, out, rotation)
                val source = when {
                    draft.isSource && draft.uri.scheme == "content" -> draft.uri.toString()
                    ex != null -> ex.source
                    else -> ""
                }
                val start = if (draft.isSource) startMs / 1000.0 else (ex?.start ?: 0.0)
                journal.save(draft.date, out, if (draft.isPhoto) "photo" else "video",
                    if (draft.isPhoto) (ex?.duration ?: 2.0) else clipMs / 1000.0, start, caption, forward,
                    rotation = if (draft.isSource) rotation else (((ex?.rotation ?: 0) + rotation) % 360), fit = if (crop != null) "recadrer" else fitOverride, crop = crop, source = source, motion = motion)
                runCatching { Widgets.refresh(context) }
                snackbar.showSnackbar(if (ex != null) tr("Seconde modifiée ✓") else tr("Seconde enregistrée ✓"))
                onDone()
            } catch (e: Exception) {
                error = tr("Impossible de préparer ce fichier : {1}", e.message ?: "erreur inconnue")
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            StatusBarIcons(light = false)
            TopAppBar(
                title = { Text(tr("Seconde du ") + dayLabel(draft.date)) },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text(tr("Format du film : {1} · {2}", prefs.aspect, fmtSeconds(clipMs / 1000f)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val frame = Modifier.fillMaxWidth().aspectRatio(prefs.aspectRatio).clip(RoundedCornerShape(12.dp))
            if (draft.isPhoto) PhotoFrame(draft.uri, fit, crop, rotation, frame, onCrop = { crop = it })
            else VideoFrame(draft.uri, startMs, clipMs, fit, crop, rotation, frame, onCrop = { crop = it })
            Spacer(Modifier.height(6.dp))
            Text(if (crop != null) tr("Cadré à la main · pince pour zoomer") else tr("✋ Fais glisser l'image pour la cadrer, pince pour zoomer."),
                style = MaterialTheme.typography.bodySmall, color = if (crop != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)

            if (!draft.isPhoto && draft.isSource) {
                Spacer(Modifier.height(12.dp))
                if (totalMs > clipMs) {
                    FilmStrip(draft.uri, totalMs, clipMs, startMs) { startMs = it }
                    Spacer(Modifier.height(4.dp))
                    Row {
                        Text(tr("Début %.1f s · durée %s").format(FR, startMs / 1000f, fmtSeconds(clipMs / 1000f)), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(tr("vidéo de %.0f s").format(FR, totalMs / 1000f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(tr("Fais glisser le cadre orange sur le passage que tu veux garder."), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (totalMs > 0) {
                    Text(tr("Vidéo courte : elle sera prise en entier."), style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(tr("Cette seconde dans le cadre"), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = crop == null && fitOverride == null, onClick = { crop = null; fitOverride = null }, label = { Text(tr("Par défaut")) })
                FilterChip(selected = crop != null || fitOverride == "recadrer", onClick = { crop = null; fitOverride = "recadrer" }, label = { Text(tr("Zoom")) })
                FilterChip(selected = crop == null && fitOverride == "bandes", onClick = { crop = null; fitOverride = "bandes" }, label = { Text(tr("Fond noir")) })
                FilterChip(selected = crop == null && fitOverride == "flou", onClick = { crop = null; fitOverride = "flou" }, label = { Text(tr("Fond flouté")) })
            }

            Spacer(Modifier.height(12.dp))
            Text(tr("Rotation"), style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { rotation = (rotation + 270) % 360 }) { Icon(Icons.AutoMirrored.Filled.RotateLeft, null); Spacer(Modifier.width(6.dp)); Text(tr("Gauche")) }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { rotation = (rotation + 90) % 360 }) { Icon(Icons.AutoMirrored.Filled.RotateRight, null); Spacer(Modifier.width(6.dp)); Text(tr("Droite")) }
                Spacer(Modifier.width(10.dp))
                Text("$rotation°", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (draft.isPhoto) {
                Spacer(Modifier.height(12.dp))
                Text(tr("Mouvement de la photo dans le film"), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("zoom" to tr("🔍 Zoom lent"), "defilement" to tr("↔ Défilement"), "aucune" to tr("Immobile")).forEach { (id, l) ->
                        FilterChip(selected = motion == id, onClick = { motion = id }, label = { Text(l) })
                    }
                }
                Text(when (motion) {
                    "zoom" -> tr("La photo s'approche doucement pendant qu'elle est affichée.")
                    "defilement" -> tr("La photo glisse doucement de gauche à droite.")
                    else -> tr("La photo reste fixe.")
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!draft.isPhoto) {
                Spacer(Modifier.height(10.dp))
                ToggleRow(tr("Mettre le son en avant"), tr("La musique du film baisse pendant cette séquence (un rire, une blague…)."), forward) { forward = it }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(caption, { caption = it.take(120) }, Modifier.fillMaxWidth(), label = { Text(tr("Légende (facultatif)")) }, singleLine = true)
            Spacer(Modifier.height(20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(8.dp)) }
            Button(
                onClick = { if (ex == null && existingOther != null) confirmReplace = true else save() },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), contentPadding = PaddingValues(12.dp),
            ) {
                if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White); Spacer(Modifier.width(10.dp)); Text(tr("Préparation…")) }
                else Text(tr("Enregistrer"), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(tr("Remplacer la seconde ?")) },
            text = { Text(tr("Ce jour a déjà une seconde. L'ancienne est gardée 30 jours dans la corbeille.")) },
            confirmButton = { TextButton(onClick = { confirmReplace = false; save() }) { Text(tr("Remplacer")) } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(tr("Annuler")) } },
        )
    }
}
