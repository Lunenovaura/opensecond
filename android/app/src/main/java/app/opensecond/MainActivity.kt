package app.opensecond

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PhotoCamera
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val journal = Journal(applicationContext)
        setContent { OpenSecondTheme { App(journal) } }
    }
}

private val FR = Locale.FRENCH

/** Ce que l'utilisateur est en train d'ajouter. */
private data class Draft(val date: LocalDate, val uri: Uri, val isPhoto: Boolean)

@Composable
private fun App(journal: Journal) {
    var draft by remember { mutableStateOf<Draft?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val d = draft
    if (d == null) {
        Agenda(journal, refresh, snackbar) { draft = it }
    } else {
        BackHandler { draft = null }
        Editor(journal, d, onDone = {
            draft = null
            refresh++  // l'agenda se recharge
        }, snackbar = snackbar)
    }
}

// ----------------------------------------------------------------------------- Agenda

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Agenda(journal: Journal, refresh: Int, snackbar: SnackbarHostState, onAdd: (Draft) -> Unit) {
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var pickFor by remember { mutableStateOf<LocalDate?>(null) }   // jour pour lequel on choisit
    var viewing by remember { mutableStateOf<DayEntry?>(null) }

    val days by produceState(initialValue = emptyMap<LocalDate, DayEntry>(), month, refresh) { value = journal.month(month) }
    val streak by produceState(initialValue = 0 to 0, refresh) { value = journal.streaks(today) }

    var cameraFile by remember { mutableStateOf<File?>(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val day = pickFor ?: today
        pickFor = null
        if (uri != null) {
            val isPhoto = context.contentResolver.getType(uri)?.startsWith("image/") == true
            onAdd(Draft(day, uri, isPhoto))
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val f = cameraFile
        if (ok && f != null && f.length() > 0) onAdd(Draft(today, Uri.fromFile(f), false))
    }
    fun filmNow() {
        val f = File(context.cacheDir, "camera-${System.currentTimeMillis()}.mp4")
        cameraFile = f
        camera.launch(FileProvider.getUriForFile(context, context.packageName + ".files", f))
    }
    var chooser by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(Orange),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(painterResource(R.drawable.ic_mark), null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(23.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("OpenSecond", fontWeight = FontWeight.Bold)
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { chooser = true }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = "Ajouter la seconde d'aujourd'hui", tint = androidx.compose.ui.graphics.Color.White)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
            StreakCard(streak.first, streak.second)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) { Icon(Icons.Filled.ChevronLeft, "Mois précédent") }
                Text(
                    month.month.getDisplayName(TextStyle.FULL_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " " + month.year,
                    Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                IconButton(onClick = { month = month.plusMonths(1) }, enabled = month < YearMonth.from(today)) { Icon(Icons.Filled.ChevronRight, "Mois suivant") }
            }
            MonthGrid(journal, month, days, today,
                onEmpty = { pickFor = it; gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                onFilled = { viewing = it })
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudDone, null, tint = Sky, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Enregistrée sur ce téléphone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(96.dp))
        }
    }

    if (chooser) {
        AlertDialog(
            onDismissRequest = { chooser = false },
            title = { Text("Seconde d'aujourd'hui") },
            text = {
                Column {
                    TextButton(onClick = { chooser = false; filmNow() }) {
                        Icon(Icons.Filled.Videocam, null); Spacer(Modifier.width(8.dp)); Text("Filmer maintenant")
                    }
                    TextButton(onClick = {
                        chooser = false; pickFor = today
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }) {
                        Icon(Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(8.dp)); Text("Choisir dans la galerie")
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { chooser = false }) { Text("Annuler") } },
        )
    }
    viewing?.let { e ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            title = { Text(e.date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR)).replaceFirstChar { it.titlecase(FR) }) },
            text = {
                Column {
                    if (e.type == "video") LoopingVideo(Uri.fromFile(e.file), 0L, (e.duration * 1000).toLong(), Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    else Thumb(journal, e, Modifier.fillMaxWidth().aspectRatio(4f / 3f))
                    if (e.caption.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(e.caption) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewing = null; pickFor = e.date
                    gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }) { Text("Remplacer") }
            },
            dismissButton = { TextButton(onClick = { viewing = null }) { Text("Fermer") } },
        )
    }
}

@Composable
private fun StreakCard(current: Int, best: Int) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔥", fontSize = 40.sp, modifier = Modifier.alpha(if (current > 0) 1f else 0.4f))
            Spacer(Modifier.width(14.dp))
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$current", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(if (current > 1) "jours d'affilée" else "jour d'affilée", Modifier.padding(bottom = 5.dp))
                }
                Text("Record : $best", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MonthGrid(
    journal: Journal, month: YearMonth, days: Map<LocalDate, DayEntry>, today: LocalDate,
    onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
) {
    val offset = month.atDay(1).dayOfWeek.value - 1
    Row(Modifier.fillMaxWidth()) {
        listOf("L", "M", "M", "J", "V", "S", "D").forEach {
            Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        DayCell(journal, date, days[date], date == today, date > today, onEmpty, onFilled)
                    }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
    }
}

@Composable
private fun DayCell(
    journal: Journal, date: LocalDate, entry: DayEntry?, isToday: Boolean, future: Boolean,
    onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    var m = Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
    if (isToday) m = m.border(2.dp, MaterialTheme.colorScheme.primary, shape)
    if (future) m = m.alpha(0.45f)
    else m = m.clickable { if (entry != null) onFilled(entry) else onEmpty(date) }
    Box(m) {
        if (entry != null) {
            Thumb(journal, entry, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(RoundedCornerShape(8.dp)).background(Sky),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.CloudDone, "Enregistrée", tint = androidx.compose.ui.graphics.Color(0xFF0D3550), modifier = Modifier.size(11.dp))
            }
        }
        val label = Modifier.padding(4.dp).let {
            if (entry != null) it.clip(RoundedCornerShape(5.dp)).background(androidx.compose.ui.graphics.Color(0x8C000000)).padding(horizontal = 4.dp) else it
        }
        Text("${date.dayOfMonth}", label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            color = if (entry != null) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Thumb(journal: Journal, entry: DayEntry, modifier: Modifier) {
    val bmp by produceState<android.graphics.Bitmap?>(null, entry.file, entry.file.lastModified()) {
        value = Media.thumbnail(journal, entry)
    }
    bmp?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
}

// ----------------------------------------------------------------------------- Éditeur

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Editor(journal: Journal, draft: Draft, onDone: (Boolean) -> Unit, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipMs = 1000L
    var totalMs by remember { mutableLongStateOf(0L) }
    var startMs by remember { mutableLongStateOf(0L) }
    var caption by remember { mutableStateOf(journal.load(draft.date)?.caption ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(draft.uri) { if (!draft.isPhoto) totalMs = Media.durationMs(context, draft.uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Seconde du " + draft.date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR))) },
                navigationIcon = { IconButton(onClick = { onDone(false) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            if (draft.isPhoto) {
                val bmp by produceState<android.graphics.Bitmap?>(null, draft.uri) {
                    value = runCatching {
                        context.contentResolver.openInputStream(draft.uri)?.use {
                            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 })
                        }
                    }.getOrNull()
                }
                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
            } else {
                LoopingVideo(draft.uri, startMs, clipMs, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.height(12.dp))
                if (totalMs > clipMs) {
                    Text("Début : %.1f s · durée 1 s".format(FR, startMs / 1000f), style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = startMs.toFloat(),
                        onValueChange = { startMs = (it / 50).toLong() * 50 },
                        valueRange = 0f..(totalMs - clipMs).toFloat(),
                    )
                    Text("Fais glisser pour choisir le passage à garder.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (totalMs > 0) {
                    Text("Vidéo courte : elle sera prise en entier.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(caption, { caption = it.take(120) }, Modifier.fillMaxWidth(),
                label = { Text("Légende (facultatif)") }, singleLine = true)
            Spacer(Modifier.height(20.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(8.dp)) }
            Button(
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val out = File(context.cacheDir, "prep-${System.currentTimeMillis()}." + if (draft.isPhoto) "jpg" else "mp4")
                            if (draft.isPhoto) Media.preparePhoto(context, draft.uri, out)
                            else Media.cutVideo(context, draft.uri, startMs, minOf(clipMs, if (totalMs > 0) totalMs else clipMs), out)
                            journal.save(draft.date, out, if (draft.isPhoto) "photo" else "video",
                                if (draft.isPhoto) 2.0 else 1.0, startMs / 1000.0, caption)
                            snackbar.showSnackbar("Seconde enregistrée ✓")
                            onDone(true)
                        } catch (e: Exception) {
                            error = "Impossible de préparer cette vidéo : ${e.message ?: "erreur inconnue"}"
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                contentPadding = PaddingValues(12.dp),
            ) {
                if (busy) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = androidx.compose.ui.graphics.Color.White); Spacer(Modifier.width(10.dp)); Text("Préparation…") }
                else Text("Enregistrer", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Lecteur qui boucle sur un passage [startMs, startMs + lengthMs]. */
@Composable
private fun LoopingVideo(uri: Uri, startMs: Long, lengthMs: Long, modifier: Modifier) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, startMs) {
        player.seekTo(startMs)
        player.play()
        while (true) {
            delay(50)
            if (player.currentPosition >= startMs + lengthMs || player.playbackState == Player.STATE_ENDED) {
                player.seekTo(startMs); player.play()
            }
        }
    }
    AndroidView(
        factory = { PlayerView(it).apply { useController = false; this.player = player } },
        modifier = modifier.background(androidx.compose.ui.graphics.Color.Black),
    )
}
