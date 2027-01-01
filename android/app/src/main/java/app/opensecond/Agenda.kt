package app.opensecond

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** Ce que l'utilisateur est en train d'ajouter ou de modifier. */
data class Draft(val date: LocalDate, val uri: Uri, val isPhoto: Boolean, val existing: DayEntry? = null, val isSource: Boolean = true, val fromCamera: Boolean = false)

fun dayLabel(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", FR))
fun monthLabel(ym: YearMonth): String = ym.month.getDisplayName(TextStyle.FULL_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " " + ym.year

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Agenda(journal: Journal, prefs: Prefs, refresh: Int, modifier: Modifier, onCamera: () -> Unit, onAdd: (Draft) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val current = remember { YearMonth.from(today) }
    var sheetDay by remember { mutableStateOf<LocalDate?>(null) }
    var viewing by remember { mutableStateOf<DayEntry?>(null) }
    var galleryOk by remember { mutableStateOf(Gallery.allowed(context)) }
    var message by remember { mutableStateOf<String?>(null) }

    val streak by produceState(0 to 0, refresh, journal) { value = withContext(Dispatchers.IO) { journal.streaks(today) } }
    var projectVersion by remember { mutableStateOf(0) }
    var projectSheet by remember { mutableStateOf(false) }
    val project = remember(projectVersion) { Projects.active(context) }
    val projectProgress by produceState<ProjectProgress?>(null, project, refresh, journal) { value = withContext(Dispatchers.IO) { Projects.progress(journal, project) } }
    val todayDone by produceState(false, refresh, journal) { value = withContext(Dispatchers.IO) { journal.load(today) != null } }
    // Tous les mois depuis la première seconde (au moins 2 ans), le mois en cours en bas.
    // Tout est chargé en une fois (journal et galerie), puis chaque mois pioche dedans : le défilement reste fluide.
    val months by produceState(listOf(current), refresh, journal) {
        value = withContext(Dispatchers.IO) {
            val first = journal.allDays().minOrNull()?.let { YearMonth.from(it) }
            var m = listOfNotNull(first, current.minusMonths(24)).min()
            buildList { while (!m.isAfter(current)) { add(m); m = m.plusMonths(1) } }.reversed()
        }
    }
    val allEntries by produceState(emptyMap<LocalDate, DayEntry>(), months, refresh, journal) {
        value = withContext(Dispatchers.IO) { journal.between(months.last().atDay(1), today).associateBy { it.date } }
    }
    val allMedia by produceState(emptySet<LocalDate>(), months, galleryOk, refresh) {
        value = if (galleryOk) Gallery.daysBetween(context, months.last().atDay(1), today) else emptySet()
    }

    var pickFor by remember { mutableStateOf(today) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onAdd(Draft(pickFor, uri, context.contentResolver.getType(uri)?.startsWith("image/") == true))
        }
    }
    val askGallery = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { galleryOk = Gallery.allowed(context) }
    fun film() = onCamera()
    fun pickFile(day: LocalDate) { pickFor = day; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    fun edit(e: DayEntry) {
        scope.launch {
            val src = e.source.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
            val readable = src != null && withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openFileDescriptor(src, "r")?.close(); true }.getOrDefault(false)
            }
            if (!readable && e.type == "video") message = "La vidéo d'origine n'est plus dans ta galerie : tu peux modifier le cadrage, le son et la légende, mais pas choisir un autre moment."
            onAdd(Draft(e.date, if (readable && src != null) src else Uri.fromFile(e.file), e.type == "photo", existing = e, isSource = readable))
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Row(verticalAlignment = Alignment.CenterVertically) { LogoTile(); Spacer(Modifier.width(10.dp)); Text("OpenSecond", fontWeight = FontWeight.Bold) } }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { sheetDay = today }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Filled.PhotoCamera, "Ajouter la seconde d'aujourd'hui", tint = Color.White)
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            StreakCard(streak.first, streak.second, todayDone, project, projectProgress, { projectSheet = true }, Modifier.padding(horizontal = 16.dp).zIndex(1f))
            // reverseLayout : le mois en cours en bas, on remonte dans le temps en faisant défiler vers le haut
            LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), reverseLayout = true) {
                item {
                    Column(Modifier.padding(top = 6.dp, bottom = 96.dp)) {
                        Legend(galleryOk)
                        if (!galleryOk) GalleryInvite { askGallery.launch(Gallery.permissions) }
                    }
                }
                items(months, key = { it.toString() }, contentType = { "mois" }) { ym ->
                    MonthBlock(journal, ym, today, allEntries, allMedia, onEmpty = { sheetDay = it }, onFilled = { viewing = it })
                }
            }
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
                    val frame = Modifier.fillMaxWidth().aspectRatio(prefs.aspectRatio).clip(RoundedCornerShape(10.dp))
                    if (e.type == "video") VideoFrame(Uri.fromFile(e.file), 0L, (e.duration * 1000).toLong(), e.fit ?: prefs.fit, e.crop, 0, frame, autoplay = true)
                    else PhotoFrame(Uri.fromFile(e.file), e.fit ?: prefs.fit, e.crop, 0, frame)
                    if (e.caption.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(e.caption) }
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null; edit(e) }) { Text("Modifier") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewing = null; sheetDay = e.date }) { Text("Remplacer") }
                    TextButton(onClick = { viewing = null }) { Text("Fermer") }
                }
            },
        )
    }
    if (projectSheet) ProjectSheet(journal, refresh, onDismiss = { projectSheet = false }, onChanged = { projectVersion++ })
    message?.let { m ->
        AlertDialog(onDismissRequest = { message = null }, text = { Text(m) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } })
    }
}

@Composable
private fun Legend(galleryOk: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CloudDone, null, tint = Sky, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text("enregistrée", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (galleryOk) {
            Spacer(Modifier.width(14.dp))
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun)); Spacer(Modifier.width(6.dp))
            Text("vidéos dans ta galerie", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GalleryInvite(onAllow: () -> Unit) {
    Spacer(Modifier.height(12.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("Repérer tes vidéos de chaque jour", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text("Autorise l'accès à ta galerie : l'agenda marquera les jours où tu as filmé quelque chose, et te proposera directement les vidéos de ce jour-là. Rien ne quitte ton téléphone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            TextButton(onClick = onAllow) { Text("Autoriser") }
        }
    }
}

@Composable
private fun MonthBlock(
    journal: Journal, ym: YearMonth, today: LocalDate, allEntries: Map<LocalDate, DayEntry>, withMedia: Set<LocalDate>,
    onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
) {
    val days = remember(allEntries, ym) { allEntries.filterKeys { YearMonth.from(it) == ym } }
    Column(Modifier.padding(top = 18.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(monthLabel(ym), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (days.isNotEmpty()) Text("${days.size} / ${if (ym == YearMonth.from(today)) today.dayOfMonth else ym.lengthOfMonth()} jours",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("L", "M", "M", "J", "V", "S", "D").forEach {
                Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))
        val offset = ym.atDay(1).dayOfWeek.value - 1
        val cells = offset + ym.lengthOfMonth()
        for (week in 0 until (cells + 6) / 7) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (col in 0 until 7) {
                    val n = week * 7 + col - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(0.75f)) {
                        if (n in 1..ym.lengthOfMonth()) {
                            val date = ym.atDay(n)
                            DayCell(journal, date, days[date], date in withMedia, date == today, date > today, onEmpty, onFilled)
                        }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DaySheet(
    day: LocalDate, isToday: Boolean, galleryOk: Boolean,
    onDismiss: () -> Unit, onPick: (GalleryItem) -> Unit, onFilm: () -> Unit, onFile: () -> Unit,
) {
    val context = LocalContext.current
    var photosOk by remember { mutableStateOf(Gallery.photosAllowed(context)) }
    val askPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { photosOk = Gallery.photosAllowed(context) }
    val media by produceState(emptyList<GalleryItem>(), day, galleryOk, photosOk) { value = Gallery.forDay(context, day) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Seconde du " + dayLabel(day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (galleryOk) {
                val videos = media.filter { !it.isPhoto }
                val photos = media.filter { it.isPhoto }
                var showPhotos by remember(media) { mutableStateOf(videos.isEmpty() && photos.isNotEmpty()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showPhotos, onClick = { showPhotos = false }, label = { Text("🎥 Vidéos (${videos.size})") })
                    FilterChip(selected = showPhotos, onClick = { showPhotos = true }, label = { Text("📷 Photos (${photos.size})") })
                }
                Spacer(Modifier.height(8.dp))
                val shown = if (showPhotos) photos else videos
                if (showPhotos && !photosOk) {
                    Text("OpenSecond n'a pas encore accès à tes photos (seulement à tes vidéos ou à une sélection).",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { askPhotos.launch(Gallery.permissions) }) { Text("Autoriser l'accès aux photos") }
                } else if (shown.isEmpty()) {
                    Text(if (showPhotos) "Aucune photo prise ce jour-là." else "Aucune vidéo prise ce jour-là.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 340.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        gridItems(shown, key = { it.uri.toString() }) { g ->
                            val bmp by produceState<android.graphics.Bitmap?>(null, g.uri) { value = Gallery.thumbnail(context, g.uri) }
                            Box(Modifier.aspectRatio(0.75f).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onPick(g) }) {
                                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                if (!g.isPhoto) Text(fmtSeconds(g.durationMs / 1000f), Modifier.align(Alignment.BottomStart).padding(4.dp)
                                    .clip(RoundedCornerShape(5.dp)).background(Color(0x99000000)).padding(horizontal = 4.dp), color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (isToday) TextButton(onClick = onFilm) { Icon(Icons.Filled.Videocam, null); Spacer(Modifier.width(8.dp)); Text("Filmer ou photographier maintenant") }
            TextButton(onClick = onFile) {
                Icon(if (galleryOk) Icons.Filled.FolderOpen else Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(8.dp))
                Text(if (galleryOk) "Choisir un autre fichier" else "Choisir dans la galerie")
            }
        }
    }
}

@Composable
private fun StreakCard(current: Int, best: Int, todayDone: Boolean, project: Project?, progress: ProjectProgress?, onProject: () -> Unit, modifier: Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, Orange.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Flame(current > 0, 36)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row {
                    Text("$current", Modifier.alignByBaseline(), fontSize = 30.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(if (current > 1) "jours d'affilée" else "jour d'affilée", Modifier.alignByBaseline(), lineHeight = 18.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(if (todayDone) "Record : $best · seconde du jour ✓" else "Record : $best · il reste la journée pour ta seconde",
                    style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (project != null && progress != null) {
                Spacer(Modifier.width(10.dp))
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onProject).padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ProjectRing(progress.segments, 40)
                    Spacer(Modifier.height(3.dp))
                    Text("${progress.done}/${progress.total}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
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
            Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun))
        }
        val label = if (entry != null) Modifier.padding(3.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x8C000000)).padding(horizontal = 4.dp)
        else Modifier.padding(4.dp)
        Text("${date.dayOfMonth}", label, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            color = if (entry != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Miniatures déjà décodées, gardées en mémoire : pas de rechargement en faisant défiler. */
private val thumbCache = android.util.LruCache<String, ImageBitmap>(240)

@Composable
fun Thumb(journal: Journal, entry: DayEntry, modifier: Modifier) {
    val key = remember(entry) { entry.file.path + ":" + entry.file.lastModified() }
    val bmp by produceState(thumbCache.get(key), key) {
        if (value == null) value = Media.thumbnail(journal, entry)?.asImageBitmap()?.also { thumbCache.put(key, it) }
    }
    bmp?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}
