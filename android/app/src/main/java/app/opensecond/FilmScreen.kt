package app.opensecond

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilmScreen(journal: Journal, prefs: Prefs, update: (Prefs) -> Unit, refresh: Int, modifier: Modifier, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    var period by remember { mutableStateOf("projet") }
    val project = remember(Projects.version) { Projects.active(context) }
    var custom by remember { mutableStateOf(today.minusDays(6) to today) }
    var pickDates by remember { mutableStateOf(false) }
    var aspect by remember(prefs.aspect) { mutableStateOf(prefs.aspect) }
    var uhd by remember { mutableStateOf(false) }
    val can4k = remember(aspect) { Exporter.supports4k(aspect) }
    var progress by remember { mutableIntStateOf(-1) }
    var result by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", FR)

    val (start, end, label) = when (period) {
        "projet" -> Triple(project.start, if (project.end.isAfter(today)) today else project.end, project.name)
        "mois" -> Triple(YearMonth.from(today).atDay(1), today, monthLabel(YearMonth.from(today)))
        "tout" -> Triple(LocalDate.of(2000, 1, 1), today, tr("Depuis le début"))
        "perso" -> Triple(custom.first, custom.second, tr("Du {1} au {2}", custom.first.format(fmt), custom.second.format(fmt)))
        else -> Triple(LocalDate.of(today.year, 1, 1), today, tr("Année {1}", today.year))
    }
    val entries by produceState(emptyList<DayEntry>(), start, end, refresh, journal) { value = withContext(Dispatchers.IO) { journal.between(start, end) } }
    val total = entries.sumOf { it.duration }

    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            } ?: "musique.m4a"
            runCatching { withContext(Dispatchers.IO) { journal.importMusic(context, uri, name) } }
                .onSuccess { update(prefs.copy(musicFile = it, musicName = name.substringBeforeLast('.'))) }
                .onFailure { error = tr("Musique illisible : {1}", it.message) }
        }
    }

    Scaffold(modifier = modifier, topBar = { StatusBarIcons(light = false); TopAppBar(title = { Text(tr("Mon film"), fontWeight = FontWeight.Bold) }) }) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val ratio = aspect.split(":").let { (a, b) -> a.toFloat() / b.toFloat() }
            FilmPreview(journal, entries, prefs, Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(12.dp)))
            Text(tr("{1} séquence{2} · {3} min {4} s", entries.size, if (entries.size > 1) "s" else "", (total / 60).toInt(), "%02d".format((total % 60).toInt())),
                fontWeight = FontWeight.SemiBold)

            Group(tr("Période")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("projet" to tr("Projet : {1}", project.name), "annee" to tr("Cette année"), "mois" to tr("Ce mois-ci"), "tout" to tr("Tout"), "perso" to tr("Personnalisée")).forEach { (id, l) ->
                        FilterChip(selected = period == id, onClick = { period = id; result = null; if (id == "perso") pickDates = true }, label = { Text(l) })
                    }
                }
                if (period == "perso") TextButton(onClick = { pickDates = true }) { Text(label) }
            }
            Group(tr("Format")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ASPECTS.forEach { (id, name, _) -> FilterChip(selected = aspect == id, onClick = { aspect = id; result = null }, label = { Text("$name $id") }) }
                }
                if (aspect != prefs.aspect) Text(tr("Format changé pour cet export seulement : le cadrage de certaines secondes peut changer."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            Group(tr("Qualité")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !uhd || !can4k, onClick = { uhd = false; result = null }, label = { Text(tr("Full HD (1080p)")) })
                    FilterChip(selected = uhd && can4k, enabled = can4k, onClick = { uhd = true; result = null }, label = { Text(tr("4K (2160p)")) })
                }
                Text(
                    if (!can4k) tr("Ton téléphone ne sait pas encoder la 4K dans ce format.")
                    else if (uhd) tr("La 4K donne un fichier environ 4 fois plus lourd et un montage plus long.")
                    else tr("Idéal pour partager et regarder sur un téléphone."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            Group(tr("Texte sur les images")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("date" to tr("Date"), "legende" to tr("Légende"), "les-deux" to tr("Les deux"), "aucun" to tr("Rien")).forEach { (id, l) ->
                        FilterChip(selected = prefs.textMode == id, onClick = { update(prefs.copy(textMode = id)) }, label = { Text(l) })
                    }
                }
                if (prefs.textMode != "aucun") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("bas-gauche" to tr("↙ Bas gauche"), "bas-centre" to tr("↓ Bas centre"), "bas-droite" to tr("↘ Bas droite"),
                            "haut-gauche" to tr("↖ Haut gauche"), "haut-droite" to tr("↗ Haut droite")).forEach { (id, l) ->
                            FilterChip(selected = prefs.textPosition == id, onClick = { update(prefs.copy(textPosition = id)) }, label = { Text(l) })
                        }
                    }
                    val fonts = remember(refresh, journal) { journal.fonts() }
                    if (fonts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = prefs.fontFile.isEmpty(), onClick = { update(prefs.copy(fontFile = "")) }, label = { Text(tr("Police de l'appli")) })
                        fonts.forEach { f ->
                            val rel = "polices/${f.name}"
                            FilterChip(selected = prefs.fontFile == rel, onClick = { update(prefs.copy(fontFile = rel)) }, label = { Text("★ " + f.nameWithoutExtension) })
                        }
                    }
                }
            }
            Group(tr("Musique")) {
                if (prefs.musicFile.isEmpty()) {
                    OutlinedButton(onClick = { pickMusic.launch(arrayOf("audio/*")) }) { Text(tr("＋ Importer une musique")) }
                    Text(tr("Sans musique, on entend le son de tes vidéos."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("♪ ${prefs.musicName}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { update(prefs.copy(musicFile = "", musicName = "")) }) { Text(tr("Retirer")) }
                    }
                    Text(tr("Volume de la musique : {1} %", prefs.musicVolume), style = MaterialTheme.typography.bodySmall)
                    Slider(prefs.musicVolume.toFloat(), { update(prefs.copy(musicVolume = it.toInt())) }, valueRange = 0f..100f)
                    ToggleRow(tr("Musique seule"), tr("On n'entend que la musique, sauf sur les secondes au son mis en avant."), prefs.musicOnly) { update(prefs.copy(musicOnly = it)) }
                    if (!prefs.musicOnly) {
                        Text(tr("Volume des vidéos : {1} %", prefs.clipVolume), style = MaterialTheme.typography.bodySmall)
                        Slider(prefs.clipVolume.toFloat(), { update(prefs.copy(clipVolume = it.toInt())) }, valueRange = 0f..100f)
                    }
                    Text(tr("Fondu au début"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0f, 1f, 2f, 3f).forEach { v -> FilterChip(selected = prefs.fadeIn == v, onClick = { update(prefs.copy(fadeIn = v)) }, label = { Text(if (v == 0f) tr("Aucun") else fmtSeconds(v)) }) }
                    }
                    Text(tr("Fondu à la fin"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0f, 2f, 3f, 5f).forEach { v -> FilterChip(selected = prefs.fadeOut == v, onClick = { update(prefs.copy(fadeOut = v)) }, label = { Text(if (v == 0f) tr("Aucun") else fmtSeconds(v)) }) }
                    }
                    Text(tr("Sur les secondes au son mis en avant, la musique baisse à"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to tr("Coupée"), 15 to "15 %", 25 to "25 %", 50 to "50 %", 100 to tr("Ne baisse pas")).forEach { (v, l) ->
                            FilterChip(selected = prefs.duckLevel == v, onClick = { update(prefs.copy(duckLevel = v)) }, label = { Text(l) })
                        }
                    }
                }
            }
            Text(tr("Qualité 1080p."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (progress >= 0) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                Text(tr("Montage en cours… {1} %", progress), style = MaterialTheme.typography.bodySmall)
            } else {
                Button(
                    onClick = {
                        error = null; result = null; progress = 0
                        scope.launch {
                            try {
                                val name = "OpenSecond " + label.replace(Regex("[^A-Za-z0-9À-ÿ-]+"), "-")
                                result = Exporter.export(context, journal, entries, aspect, prefs, name, uhd && can4k) { progress = it }
                                snackbar.showSnackbar(tr("Film enregistré dans ta galerie (Films/OpenSecond) ✓"))
                            } catch (e: Exception) {
                                error = tr("Le montage a échoué : {1}", e.message ?: "erreur inconnue")
                            }
                            progress = -1
                        }
                    },
                    enabled = entries.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(tr("Créer le film"), fontWeight = FontWeight.Bold) }
            }
            result?.let { uri ->
                OutlinedButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                }, Modifier.fillMaxWidth()) { Text(tr("▶ Regarder le film")) }
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4")
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Partager le film")))
                    }
                }, Modifier.fillMaxWidth()) { Text(tr("Partager")) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickDates) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = custom.first.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            initialSelectedEndDateMillis = custom.second.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDates = false },
            confirmButton = {
                TextButton(onClick = {
                    val a = state.selectedStartDateMillis; val b = state.selectedEndDateMillis ?: a
                    if (a != null && b != null) {
                        custom = Instant.ofEpochMilli(a).atZone(ZoneOffset.UTC).toLocalDate() to Instant.ofEpochMilli(b).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickDates = false
                }) { Text(tr("Valider")) }
            },
            dismissButton = { TextButton(onClick = { pickDates = false }) { Text(tr("Annuler")) } },
        ) {
            DateRangePicker(state, Modifier.weight(1f), title = { Text(tr("Choisis la période"), Modifier.padding(16.dp)) })
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** Aperçu du film : ne démarre que quand on appuie sur lecture. */
@Composable
private fun FilmPreview(journal: Journal, entries: List<DayEntry>, prefs: Prefs, modifier: Modifier) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val videos = remember(entries) { entries.filter { it.type == "video" } }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(videos) {
        playing = false; player.pause()
        player.setMediaItems(videos.map { MediaItem.fromUri(Uri.fromFile(it.file)) }); player.prepare()
    }
    LaunchedEffect(playing) {
        if (playing) { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0, 0); player.play() } else player.pause()
        while (playing) {
            delay(200); index = player.currentMediaItemIndex
            if (player.playbackState == Player.STATE_ENDED) playing = false
        }
    }
    Box(modifier.background(Color.Black).clickable(enabled = videos.isNotEmpty()) { playing = !playing }, contentAlignment = Alignment.Center) {
        if (videos.isEmpty()) {
            Text(if (entries.isEmpty()) tr("Aucune seconde sur cette période") else tr("Aperçu des vidéos seulement"), color = Color.White)
        } else {
            AndroidView(factory = { TextureView(it).also { tv -> player.setVideoTextureView(tv) } }, modifier = Modifier.fillMaxSize())
            if (!playing) {
                Thumb(journal, videos[index.coerceIn(0, videos.lastIndex)], Modifier.fillMaxSize())
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xCCFF5A36)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, tr("Lire l'aperçu"), tint = Color.White, modifier = Modifier.size(40.dp))
                }
            } else {
                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Pause, tr("Pause"), tint = Color.White)
                }
                val e = videos.getOrNull(index)
                if (e != null && prefs.textMode != "aucun") {
                    val t = when (prefs.textMode) {
                        "legende" -> e.caption
                        "les-deux" -> listOf(e.caption, e.date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", FR))).filter { it.isNotBlank() }.joinToString("\n")
                        else -> e.date.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", FR))
                    }
                    if (t.isNotBlank()) Text(t, Modifier.align(Alignment.BottomStart).padding(12.dp), color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
