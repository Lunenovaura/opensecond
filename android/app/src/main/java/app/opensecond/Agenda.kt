package app.opensecond

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

val FR: Locale = Locale.FRENCH

/** Ce que l'utilisateur est en train d'ajouter. */
data class Draft(val date: LocalDate, val uri: Uri, val isPhoto: Boolean)

fun dayLabel(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR))

@Composable
fun LogoTile(size: Int = 30) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.23f).dp)).background(Orange), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_mark), null, tint = Color.White, modifier = Modifier.size((size * 0.76f).dp))
    }
}

// ----------------------------------------------------------------------------- Agenda

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Agenda(journal: Journal, prefs: Prefs, refresh: Int, modifier: Modifier, onAdd: (Draft) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var sheetDay by remember { mutableStateOf<LocalDate?>(null) }
    var viewing by remember { mutableStateOf<DayEntry?>(null) }
    var galleryOk by remember { mutableStateOf(Gallery.allowed(context)) }

    val days by produceState(emptyMap<LocalDate, DayEntry>(), month, refresh) { value = journal.month(month) }
    val streak by produceState(0 to 0, refresh) { value = journal.streaks(today) }
    val withMedia by produceState(emptySet<LocalDate>(), month, galleryOk, refresh) { value = Gallery.daysWithMedia(context, month) }

    var pickFor by remember { mutableStateOf(today) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onAdd(Draft(pickFor, uri, context.contentResolver.getType(uri)?.startsWith("image/") == true))
    }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = cameraFile
        if (ok && f != null && f.length() > 0) {
            scope.launch { Gallery.copyToGallery(context, f) }   // la vidéo complète reste dans ta galerie
            onAdd(Draft(today, Uri.fromFile(f), false))
        }
    }
    val askGallery = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        galleryOk = Gallery.allowed(context)
    }
    fun film() {
        val f = File(context.cacheDir, "camera-${System.currentTimeMillis()}.mp4")
        cameraFile = f
        camera.launch(FileProvider.getUriForFile(context, context.packageName + ".files", f))
    }
    fun pickFile(day: LocalDate) {
        pickFor = day
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoTile(); Spacer(Modifier.width(10.dp)); Text("OpenSecond", fontWeight = FontWeight.Bold)
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { sheetDay = today }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Filled.PhotoCamera, "Ajouter la seconde d'aujourd'hui", tint = Color.White)
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
            StreakCard(streak.first, streak.second, days.containsKey(today))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, "Mois précédent") }
                Text(month.month.getDisplayName(TextStyle.FULL_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " " + month.year,
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.from(today)) { Icon(Icons.Filled.ChevronRight, "Mois suivant") }
            }
            MonthGrid(journal, month, days, withMedia, today, onEmpty = { sheetDay = it }, onFilled = { viewing = it })
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudDone, null, tint = Sky, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text("enregistrée", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (galleryOk) {
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun)); Spacer(Modifier.width(6.dp))
                    Text("vidéos dans ta galerie", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!galleryOk) {
                Spacer(Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Repérer tes vidéos de chaque jour", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text("Autorise l'accès à ta galerie : l'agenda marquera les jours où tu as filmé quelque chose, et te proposera directement les vidéos de ce jour-là. Rien ne quitte ton téléphone.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        TextButton(onClick = { askGallery.launch(Gallery.permissions) }) { Text("Autoriser") }
                    }
                }
            }
            Spacer(Modifier.height(96.dp))
        }
    }

    sheetDay?.let { day ->
        DaySheet(day, day == today, galleryOk, onDismiss = { sheetDay = null },
            onPick = { item -> sheetDay = null; onAdd(Draft(day, item.uri, item.isPhoto)) },
            onFilm = { sheetDay = null; film() },
            onFile = { sheetDay = null; pickFile(day) })
    }
    viewing?.let { e ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(dayLabel(e.date).replaceFirstChar { it.titlecase(FR) }) },
            text = {
                Column {
                    val mod = Modifier.fillMaxWidth().aspectRatio(prefs.aspectRatio).clip(RoundedCornerShape(10.dp))
                    if (e.type == "video") LoopingVideo(Uri.fromFile(e.file), 0L, (e.duration * 1000).toLong(), prefs.fit, mod)
                    else Thumb(journal, e, mod)
                    if (e.caption.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(e.caption) }
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null; sheetDay = e.date }) { Text("Remplacer") } },
            dismissButton = { TextButton(onClick = { viewing = null }) { Text("Fermer") } },
        )
    }
}

/** Choix de la vidéo d'un jour : celles de la galerie prises ce jour-là, filmer, ou un autre fichier. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(
    day: LocalDate, isToday: Boolean, galleryOk: Boolean,
    onDismiss: () -> Unit, onPick: (GalleryItem) -> Unit, onFilm: () -> Unit, onFile: () -> Unit,
) {
    val context = LocalContext.current
    val media by produceState(emptyList<GalleryItem>(), day, galleryOk) { value = Gallery.forDay(context, day) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Seconde du " + dayLabel(day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (galleryOk) {
                if (media.isEmpty()) {
                    Text("Aucune vidéo ni photo prise ce jour-là dans ta galerie.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("Prises ce jour-là", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(media) { g ->
                            val bmp by produceState<android.graphics.Bitmap?>(null, g.uri) { value = Gallery.thumbnail(context, g.uri) }
                            Box(Modifier.width(96.dp).aspectRatio(0.75f).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onPick(g) }) {
                                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                if (!g.isPhoto) Text(fmtSeconds(g.durationMs / 1000f), Modifier.align(Alignment.BottomStart).padding(4.dp)
                                    .clip(RoundedCornerShape(5.dp)).background(Color(0x99000000)).padding(horizontal = 4.dp),
                                    color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (isToday) TextButton(onClick = onFilm) { Icon(Icons.Filled.Videocam, null); Spacer(Modifier.width(8.dp)); Text("Filmer maintenant") }
            TextButton(onClick = onFile) {
                Icon(if (galleryOk) Icons.Filled.FolderOpen else Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(8.dp))
                Text(if (galleryOk) "Choisir un autre fichier" else "Choisir dans la galerie")
            }
        }
    }
}

@Composable
private fun StreakCard(current: Int, best: Int, todayDone: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔥", fontSize = 40.sp, modifier = Modifier.alpha(if (current > 0) 1f else 0.4f))
            Spacer(Modifier.width(14.dp))
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$current", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(if (current > 1) "jours d'affilée" else "jour d'affilée", Modifier.padding(bottom = 5.dp))
                }
                Text(if (todayDone) "Record : $best · seconde du jour ✓" else "Record : $best · il reste la journée pour ta seconde",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MonthGrid(
    journal: Journal, month: YearMonth, days: Map<LocalDate, DayEntry>, withMedia: Set<LocalDate>, today: LocalDate,
    onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
) {
    val offset = month.atDay(1).dayOfWeek.value - 1
    Row(Modifier.fillMaxWidth()) {
        listOf("L", "M", "M", "J", "V", "S", "D").forEach {
            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(6.dp))
    val cells = offset + month.lengthOfMonth()
    for (week in 0 until (cells + 6) / 7) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (col in 0 until 7) {
                val n = week * 7 + col - offset + 1
                Box(Modifier.weight(1f).aspectRatio(0.75f)) {
                    if (n in 1..month.lengthOfMonth()) {
                        val date = month.atDay(n)
                        DayCell(journal, date, days[date], date in withMedia, date == today, date > today, onEmpty, onFilled)
                    }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
    }
}

@Composable
private fun DayCell(
    journal: Journal, date: LocalDate, entry: DayEntry?, hasMedia: Boolean, isToday: Boolean, future: Boolean,
    onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    var m = Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
    if (isToday) m = m.border(2.dp, MaterialTheme.colorScheme.primary, shape)
    m = if (future) m.alpha(0.45f) else m.clickable { if (entry != null) onFilled(entry) else onEmpty(date) }
    Box(m) {
        if (entry != null) {
            Thumb(journal, entry, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(RoundedCornerShape(8.dp)).background(Sky), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.CloudDone, "Enregistrée", tint = Color(0xFF0D3550), modifier = Modifier.size(11.dp))
            }
        } else if (hasMedia && !future) {
            // Contenu dans la galerie, mais rien d'importé ce jour-là
            Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun))
        }
        val label = if (entry != null) Modifier.padding(3.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x8C000000)).padding(horizontal = 4.dp)
        else Modifier.padding(4.dp)
        Text("${date.dayOfMonth}", label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            color = if (entry != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Thumb(journal: Journal, entry: DayEntry, modifier: Modifier) {
    val bmp by produceState<android.graphics.Bitmap?>(null, entry.file, entry.file.lastModified()) { value = Media.thumbnail(journal, entry) }
    bmp?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
}

// ----------------------------------------------------------------------------- Éditeur

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Editor(journal: Journal, prefs: Prefs, draft: Draft, snackbar: SnackbarHostState, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipMs = (prefs.durationS * 1000).toLong()
    var totalMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    val existing = remember { journal.load(draft.date) }
    var caption by remember { mutableStateOf(existing?.caption ?: "") }
    var forward by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }

    LaunchedEffect(draft.uri) { if (!draft.isPhoto) totalMs = Media.durationMs(context, draft.uri) }

    fun save() {
        busy = true; error = null
        scope.launch {
            try {
                val out = File(context.cacheDir, "prep-${System.currentTimeMillis()}." + if (draft.isPhoto) "jpg" else "mp4")
                if (draft.isPhoto) Media.preparePhoto(context, draft.uri, out)
                else Media.cutVideo(context, draft.uri, startMs, if (totalMs in 1 until clipMs) totalMs else clipMs, out)
                journal.save(draft.date, out, if (draft.isPhoto) "photo" else "video",
                    if (draft.isPhoto) 2.0 else prefs.durationS.toDouble(), startMs / 1000.0, caption, forward)
                snackbar.showSnackbar("Seconde enregistrée ✓")
                onDone()
            } catch (e: Exception) {
                error = "Impossible de préparer ce fichier : ${e.message ?: "erreur inconnue"}"
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Seconde du " + dayLabel(draft.date)) },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Format du film : ${prefs.aspect} · ${if (prefs.fit == "bandes") "bandes noires" else "recadré"} · ${fmtSeconds(prefs.durationS)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val frame = Modifier.fillMaxWidth().aspectRatio(prefs.aspectRatio).clip(RoundedCornerShape(12.dp))
            if (draft.isPhoto) {
                val bmp by produceState<android.graphics.Bitmap?>(null, draft.uri) {
                    value = runCatching {
                        context.contentResolver.openInputStream(draft.uri)?.use {
                            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 })
                        }
                    }.getOrNull()
                }
                Box(frame.background(Color.Black)) {
                    bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (prefs.fit == "bandes") ContentScale.Fit else ContentScale.Crop) }
                }
            } else {
                LoopingVideo(draft.uri, startMs, clipMs, prefs.fit, frame)
                Spacer(Modifier.height(12.dp))
                if (totalMs > clipMs) {
                    Text("Début : %.1f s · durée %s".format(FR, startMs / 1000f, fmtSeconds(prefs.durationS)), style = MaterialTheme.typography.bodyMedium)
                    Slider(value = startMs.toFloat(), onValueChange = { startMs = (it / 50).toLong() * 50 }, valueRange = 0f..(totalMs - clipMs).toFloat())
                    Text("Fais glisser pour choisir le passage à garder.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (totalMs > 0) {
                    Text("Vidéo courte : elle sera prise en entier.", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mettre le son en avant", fontWeight = FontWeight.SemiBold)
                        Text("La musique du film baisse pendant cette séquence (un rire, une blague…).",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = forward, onCheckedChange = { forward = it })
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(caption, { caption = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Légende (facultatif)") }, singleLine = true)
            Spacer(Modifier.height(20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(8.dp)) }
            Button(
                onClick = { if (existing != null) confirmReplace = true else save() },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), contentPadding = PaddingValues(12.dp),
            ) {
                if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White); Spacer(Modifier.width(10.dp)); Text("Préparation…") }
                else Text("Enregistrer", fontWeight = FontWeight.Bold)
            }
        }
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text("Remplacer la seconde ?") },
            text = { Text("Ce jour a déjà une seconde. L'ancienne est gardée 30 jours dans la corbeille.") },
            confirmButton = { TextButton(onClick = { confirmReplace = false; save() }) { Text("Remplacer") } },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text("Annuler") } },
        )
    }
}

/** Lecteur qui boucle sur un passage, cadré comme dans le film. */
@OptIn(UnstableApi::class)
@Composable
fun LoopingVideo(uri: Uri, startMs: Long, lengthMs: Long, fit: String, modifier: Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri)); playWhenReady = true; prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, startMs, lengthMs) {
        player.seekTo(startMs); player.play()
        while (true) {
            delay(50)
            if (player.currentPosition >= startMs + lengthMs || player.playbackState == Player.STATE_ENDED) { player.seekTo(startMs); player.play() }
        }
    }
    AndroidView(
        factory = { PlayerView(it).apply { useController = false; this.player = player } },
        update = { it.resizeMode = if (fit == "bandes") AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM },
        modifier = modifier.background(Color.Black),
    )
}
