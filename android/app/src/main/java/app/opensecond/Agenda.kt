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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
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
fun Agenda(journal: Journal, prefs: Prefs, refresh: Int, modifier: Modifier, onCamera: () -> Unit, onOpenFilm: () -> Unit, onAdd: (Draft) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val current = remember { YearMonth.from(today) }
    var sheetDay by remember { mutableStateOf<LocalDate?>(null) }
    var viewing by remember { mutableStateOf<DayEntry?>(null) }
    var deleting by remember { mutableStateOf<DayEntry?>(null) }
    var galleryOk by remember { mutableStateOf(Gallery.allowed(context)) }
    var message by remember { mutableStateOf<String?>(null) }

    val streak by produceState(0 to 0, refresh, journal) { value = withContext(Dispatchers.IO) { journal.streaks(today) } }
    var projectSheet by remember { mutableStateOf<String?>(null) }   // null = fermé, "" = liste, "nouveau", ou l'id à modifier
    val pv = Projects.version
    val projects = remember(pv) { Projects.load(context) }
    val project = remember(pv) { Projects.active(context) }
    var qfAsk by remember { mutableStateOf(false) }
    var qfItems by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var qfHidden by remember(project.id) { mutableStateOf(QuickFill.hidden(context, project.id)) }
    LaunchedEffect(qfAsk, project.id) {
        qfItems = null
        if (qfAsk) qfItems = QuickFill.candidates(context, journal, project.start, minOf(today, project.end), photos = false)
    }
    val todayDone by produceState(false, refresh, journal) { value = withContext(Dispatchers.IO) { journal.load(today) != null } }
    // Tous les mois depuis la première seconde (au moins 2 ans), le mois en cours en bas.
    // Tout est chargé en une fois (journal et galerie), puis chaque mois pioche dedans : le défilement reste fluide.
    // Tous les mois depuis la première seconde (au moins 2 ans) et ceux du projet ; le mois en cours en bas.
    // Les jours hors de la période du projet sont grisés.
    val firstDay by produceState<LocalDate?>(null, refresh, journal) { value = withContext(Dispatchers.IO) { journal.allDays().minOrNull() } }
    val months = remember(project, current, firstDay) {
        val first = listOfNotNull(firstDay?.let { YearMonth.from(it) }, YearMonth.from(project.start), current.minusMonths(24)).min()
        val last = current
        var m = first
        buildList { while (!m.isAfter(last)) { add(m); m = m.plusMonths(1) } }.reversed()
    }
    val allEntries by produceState(emptyMap<LocalDate, DayEntry>(), months, refresh, journal) {
        value = withContext(Dispatchers.IO) { journal.between(months.last().atDay(1), today).associateBy { it.date } }
    }
    val allMedia by produceState(emptySet<LocalDate>(), months, galleryOk, refresh) {
        value = if (galleryOk) Gallery.daysBetween(context, months.last().atDay(1), today) else emptySet()
    }
    // jours vides du projet qui ont au moins une vidéo ou une photo dans la galerie
    val fillable = remember(allEntries, allMedia, project) {
        allMedia.count { it !in allEntries && !it.isBefore(project.start) && !it.isAfter(minOf(today, project.end)) }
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
            if (!readable && e.type == "video") message = tr("La vidéo d'origine n'est plus dans ta galerie : tu peux modifier le cadrage, le son et la légende, mais pas choisir un autre moment.")
            onAdd(Draft(e.date, if (readable && src != null) src else Uri.fromFile(e.file), e.type == "photo", existing = e, isSource = readable))
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // bandeau compact à la couleur du projet (seulement dans l'Agenda)
            StatusBarIcons(light = true)
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).statusBarsPadding().height(50.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LogoTile(28, onColor = true); Spacer(Modifier.width(10.dp))
                Text("OpenSecond", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                if (BuildConfig.IS_TEST) {
                    Spacer(Modifier.width(8.dp))
                    Text("TEST", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF1D1E22)).padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { sheetDay = today }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Filled.PhotoCamera, tr("Ajouter la seconde d'aujourd'hui"), tint = Color.White)
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Spacer(Modifier.height(12.dp))
            ProjectPager(journal, refresh, projects, project, streak, todayDone, Modifier.zIndex(1f)) { projectSheet = it }
            YearBanner(projects, project, today, onOpenFilm)
            // reverseLayout : le mois en cours en bas, on remonte dans le temps en faisant défiler vers le haut
            LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), reverseLayout = true) {
                item {
                    Column(Modifier.padding(top = 6.dp, bottom = 96.dp)) {
                        if (galleryOk && !qfHidden && fillable > 0) {
                            if (!qfAsk) OutlinedButton(onClick = { qfAsk = true }, Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                Text(tr("⚡ Remplir les jours vides avec ma galerie"))
                            } else Card(Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = RoundedCornerShape(16.dp)) {
                                // le bouton devient une question : remplir, ou masquer le bouton pour ce projet
                                Column(Modifier.padding(14.dp)) {
                                    val items = qfItems
                                    Text(when {
                                        items == null -> tr("Je cherche dans ta galerie…")
                                        items.isEmpty() -> tr("Aucun jour vide de « {1} » n'a de vidéo dans ta galerie.", project.name)
                                        else -> tr("Remplir {1} jours vides de « {2} » avec tes vidéos ?", items.size, project.name)
                                    }, fontWeight = FontWeight.SemiBold)
                                    Text(tr("Pour chaque jour : une seconde prise au milieu de la vidéo la plus longue. Tu pourras changer chaque jour ensuite."),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Button(enabled = !items.isNullOrEmpty(), onClick = {
                                            val list = items!!
                                            QuickFill.run(context, journal, prefs, list) { _, _ -> }
                                            message = tr("Remplissage de {1} jours en cours… Tu peux continuer à utiliser l'appli.", list.size)
                                            qfAsk = false
                                        }) { Text(tr("Oui, remplir")) }
                                        Spacer(Modifier.width(6.dp))
                                        TextButton(onClick = { qfAsk = false }) { Text(tr("Pas maintenant")) }
                                    }
                                    TextButton(onClick = { QuickFill.setHidden(context, project.id, true); qfHidden = true; qfAsk = false }) {
                                        Text(tr("Non, masquer ce bouton (il reste dans Réglages → Projet)"), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Legend(galleryOk)
                        if (!galleryOk) GalleryInvite { askGallery.launch(Gallery.permissions) }
                    }
                }
                items(months, key = { it.toString() }, contentType = { "mois" }) { ym ->
                    MonthBlock(journal, ym, today, allEntries, allMedia, project, onEmpty = { sheetDay = it }, onFilled = { viewing = it },
                        columns = prefs.agendaColumns,
                        // 1 ou 2 colonnes : la forme du film ; 3 à 6 : des cases un peu hautes, comme des vignettes
                        ratio = if (prefs.agendaColumns <= 2) prefs.aspectRatio.coerceIn(0.8f, 1.78f) else 0.8f)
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
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(dayLabel(e.date).replaceFirstChar { it.titlecase(FR) }, Modifier.weight(1f))
                    IconButton(onClick = { viewing = null; deleting = e }) {
                        Icon(Icons.Filled.Delete, tr("Supprimer"), tint = MaterialTheme.colorScheme.error)
                    }
                }
            },
            text = {
                Column {
                    val frame = Modifier.fillMaxWidth().aspectRatio(prefs.aspectRatio).clip(RoundedCornerShape(10.dp))
                    if (e.type == "video") VideoFrame(Uri.fromFile(e.file), 0L, (e.duration * 1000).toLong(), e.fit ?: prefs.fit, e.crop, 0, frame, autoplay = true)
                    else PhotoFrame(Uri.fromFile(e.file), e.fit ?: prefs.fit, e.crop, 0, frame)
                    if (e.caption.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(e.caption) }
                }
            },
            confirmButton = { TextButton(onClick = { viewing = null; edit(e) }) { Text(tr("Modifier")) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { viewing = null; sheetDay = e.date }) { Text(tr("Remplacer")) }
                    TextButton(onClick = { viewing = null }) { Text(tr("Fermer")) }
                }
            },
        )
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("Supprimer la seconde du {1} ?", dayLabel(e.date))) },
            text = { Text(tr("Elle part dans la corbeille de l'appli (gardée 30 jours) et sera aussi retirée de ta sauvegarde. Ta vidéo d'origine, dans la galerie, n'est pas touchée.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        withContext(Dispatchers.IO) { journal.deleteDay(e.date) }
                        runCatching { Widgets.refresh(context) }
                        Pending.done++   // l'agenda se recharge
                        message = tr("Seconde supprimée")
                    }
                }) { Text(tr("Supprimer"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Annuler")) } },
        )
    }
    projectSheet?.let { mode -> ProjectSheet(journal, refresh, onDismiss = { projectSheet = null }, startWith = mode.ifEmpty { null }) }
    message?.let { m ->
        AlertDialog(onDismissRequest = { message = null }, text = { Text(m) }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } })
    }
}

@Composable
private fun Legend(galleryOk: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CloudDone, null, tint = Sky, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(tr("enregistrée"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (galleryOk) {
            Spacer(Modifier.width(14.dp))
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun)); Spacer(Modifier.width(6.dp))
            Text(tr("vidéos dans ta galerie"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GalleryInvite(onAllow: () -> Unit) {
    Spacer(Modifier.height(12.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(tr("Repérer tes vidéos de chaque jour"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(tr("Autorise l'accès à ta galerie : l'agenda marquera les jours où tu as filmé quelque chose, et te proposera directement les vidéos de ce jour-là. Rien ne quitte ton téléphone."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            TextButton(onClick = onAllow) { Text(tr("Autoriser")) }
        }
    }
}

@Composable
private fun MonthBlock(
    journal: Journal, ym: YearMonth, today: LocalDate, allEntries: Map<LocalDate, DayEntry>, withMedia: Set<LocalDate>,
    project: Project, onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
    columns: Int = 7, ratio: Float = 0.75f,
) {
    val days = remember(allEntries, ym) { allEntries.filterKeys { YearMonth.from(it) == ym } }
    Column(Modifier.padding(top = 18.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(monthLabel(ym), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (days.isNotEmpty()) Text(tr("{1} / {2} jours", days.size, if (ym == YearMonth.from(today)) today.dayOfMonth else ym.lengthOfMonth()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        if (columns >= 7) {
            // calendrier classique : une ligne par semaine
            Row(Modifier.fillMaxWidth()) {
                java.time.DayOfWeek.entries.map { d -> d.getDisplayName(TextStyle.NARROW_STANDALONE, FR) }.forEach {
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
                                DayCell(journal, date, days[date], date in withMedia, date == today, date > today,
                                    date.isBefore(project.start) || date.isAfter(project.end), onEmpty, onFilled)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
            }
        } else {
            // grandes miniatures : les jours à la suite, avec le jour de la semaine sur chaque case
            val gap = if (columns <= 2) 8.dp else 6.dp
            val last = if (ym == YearMonth.from(today)) today.dayOfMonth else ym.lengthOfMonth()
            val n = if (ym.isAfter(YearMonth.from(today))) 0 else last
            for (row in 0 until (n + columns - 1) / columns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 0 until columns) {
                        val d = row * columns + col + 1
                        Box(Modifier.weight(1f).aspectRatio(ratio)) {
                            if (d <= n) {
                                val date = ym.atDay(d)
                                DayCell(journal, date, days[date], date in withMedia, date == today, false,
                                    date.isBefore(project.start) || date.isAfter(project.end), onEmpty, onFilled, big = true, columns = columns)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(gap))
            }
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
            Text(tr("Seconde du ") + dayLabel(day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            if (galleryOk) {
                val videos = media.filter { !it.isPhoto }
                val photos = media.filter { it.isPhoto }
                var showPhotos by remember(media) { mutableStateOf(videos.isEmpty() && photos.isNotEmpty()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showPhotos, onClick = { showPhotos = false }, label = { Text(tr("🎥 Vidéos ({1})", videos.size)) })
                    FilterChip(selected = showPhotos, onClick = { showPhotos = true }, label = { Text(tr("📷 Photos ({1})", photos.size)) })
                }
                Spacer(Modifier.height(8.dp))
                val shown = if (showPhotos) photos else videos
                if (showPhotos && !photosOk) {
                    Text(tr("OpenSecond n'a pas encore accès à tes photos (seulement à tes vidéos ou à une sélection)."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { askPhotos.launch(Gallery.permissions) }) { Text(tr("Autoriser l'accès aux photos")) }
                } else if (shown.isEmpty()) {
                    Text(if (showPhotos) tr("Aucune photo prise ce jour-là.") else tr("Aucune vidéo prise ce jour-là."),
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
            if (isToday) TextButton(onClick = onFilm) { Icon(Icons.Filled.Videocam, null); Spacer(Modifier.width(8.dp)); Text(tr("Filmer ou photographier maintenant")) }
            TextButton(onClick = onFile) {
                Icon(if (galleryOk) Icons.Filled.FolderOpen else Icons.Filled.PhotoLibrary, null); Spacer(Modifier.width(8.dp))
                Text(if (galleryOk) tr("Choisir un autre fichier") else tr("Choisir dans la galerie"))
            }
        }
    }
}

/**
 * La carte de la flamme, une par projet : on la fait glisser de gauche à droite pour changer de projet
 * (le calendrier et la couleur de l'appli suivent). La dernière carte sert à créer un projet.
 */
@kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProjectPager(
    journal: Journal, refresh: Int, allProjects: List<Project>, active: Project, streak: Pair<Int, Int>, todayDone: Boolean,
    modifier: Modifier, onSheet: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val total = allProjects.size
    val projects = remember(allProjects, active.id) {
        // les projets terminés restent dans « Mes projets », pas dans les cartes (sauf s'il est choisi)
        val recent = allProjects.filter { !it.end.isBefore(LocalDate.now()) && it.id != active.id }.sortedByDescending { it.start }.take(3) + active
        recent.distinctBy { it.id }.sortedBy { it.start }
    }
    val activeIdx = projects.indexOfFirst { it.id == active.id }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = activeIdx) { projects.size + 1 }
    LaunchedEffect(pager.settledPage, projects) {
        projects.getOrNull(pager.settledPage)?.let { if (it.id != active.id) Projects.setActive(context, it) }
    }
    LaunchedEffect(activeIdx, projects.size) { if (pager.settledPage != activeIdx && !pager.isScrollInProgress) pager.scrollToPage(activeIdx) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val canLeft = pager.currentPage > 0
            val canRight = pager.currentPage < projects.size
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = canLeft, modifier = Modifier.width(28.dp)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, tr("Projet précédent"),
                    tint = if (canLeft) MaterialTheme.colorScheme.primary else Color.Transparent)
            }
            HorizontalPager(pager, Modifier.weight(1f), pageSpacing = 10.dp) { i ->
                val p = projects.getOrNull(i)
                if (p == null) NewProjectCard(total, onNew = { onSheet("nouveau") }, onAll = { onSheet("") })
                else {
                    val pr by produceState<ProjectProgress?>(null, p, refresh, journal) { value = withContext(Dispatchers.IO) { Projects.progress(journal, p) } }
                    StreakCard(streak.first, streak.second, todayDone, p, pr, single = projects.size == 1, onRing = { onSheet(p.id) }, onList = { onSheet("") })
                }
            }
            IconButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = canRight, modifier = Modifier.width(28.dp)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, tr("Projet suivant"),
                    tint = if (canRight) MaterialTheme.colorScheme.primary else Color.Transparent)
            }
        }
        // points : un par projet, et un « + » pour en créer un
        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            for (i in 0..projects.size) {
                val on = pager.currentPage == i
                val c = projects.getOrNull(i)?.accent ?: MaterialTheme.colorScheme.onSurfaceVariant
                if (i == projects.size) Text("+", Modifier.padding(horizontal = 4.dp), color = if (on) c else c.copy(alpha = 0.5f), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                else Box(Modifier.padding(horizontal = 3.dp).size(if (on) 9.dp else 6.dp).clip(CircleShape).background(if (on) c else c.copy(alpha = 0.35f)))
            }
        }
    }
}

@Composable
private fun NewProjectCard(total: Int, onNew: () -> Unit, onAll: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onNew).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text("+", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(tr("Nouveau projet"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onAll).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).clip(CircleShape).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Text("$total", color = MaterialTheme.colorScheme.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(tr("Tous mes projets"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StreakCard(
    current: Int, best: Int, todayDone: Boolean, project: Project, progress: ProjectProgress?, single: Boolean,
    onRing: () -> Unit, onList: () -> Unit,
) {
    val accent = project.accent
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(2.dp, accent.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(Modifier.height(IntrinsicSize.Min).padding(start = 8.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            // À gauche : la flamme, commune à tous les projets (chaque jour filmé compte)
            Column(Modifier.weight(1f)) {
                Text(tr("Ta flamme · tous projets"), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Flame(current > 0, 30)
                    Spacer(Modifier.width(2.dp))
                    Text("$current", fontSize = 28.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(if (current > 1) tr("jours d'affilée") else tr("jour d'affilée"), lineHeight = 16.sp, style = MaterialTheme.typography.bodyMedium)
                }
                Text(if (todayDone) tr("Record : {1} · seconde du jour ✓", best) else tr("Record : {1} · il reste la journée", best),
                    Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.padding(horizontal = 10.dp).fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            // À droite : l'avancement du projet affiché ; l'anneau est un bouton (modifier ce projet ou en créer un autre)
            Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(project.name, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onList), color = accent,
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(50.dp).clip(CircleShape).border(1.5.dp, accent.copy(alpha = 0.5f), CircleShape)
                    .background(accent.copy(alpha = 0.07f)).clickable(onClick = onRing), contentAlignment = Alignment.Center) {
                    ProjectRing(progress?.segments ?: 0, 36, accent)
                }
                Spacer(Modifier.height(3.dp))
                Text(progress?.let { tr("{1} / {2} jours", it.done, it.total) } ?: "", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DayCell(
    journal: Journal, date: LocalDate, entry: DayEntry?, hasMedia: Boolean, isToday: Boolean, future: Boolean,
    outside: Boolean, onEmpty: (LocalDate) -> Unit, onFilled: (DayEntry) -> Unit,
    big: Boolean = false, columns: Int = 7,
) {
    val shape = RoundedCornerShape(if (columns <= 2) 14.dp else 10.dp)
    var m = Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
    if (isToday) m = m.border(2.dp, MaterialTheme.colorScheme.primary, shape)
    if (outside && !future) m = m.alpha(0.35f)   // hors de la période du projet
    m = if (future) m.alpha(0.45f) else m.clickable { if (entry != null) onFilled(entry) else onEmpty(date) }
    Box(m) {
        if (entry != null) {
            Thumb(journal, entry, Modifier.fillMaxSize())
            if (date !in Pending.days) Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(16.dp).clip(RoundedCornerShape(8.dp)).background(Sky), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.CloudDone, tr("Enregistrée"), tint = Color(0xFF0D3550), modifier = Modifier.size(11.dp))
            }
        } else if (hasMedia && !future) {
            Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(Sun))
        }
        if (date in Pending.days) Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
        }
        val label = if (entry != null) Modifier.padding(3.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x8C000000)).padding(horizontal = 4.dp)
        else Modifier.padding(4.dp)
        val text = if (big) date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, FR).replaceFirstChar { it.titlecase(FR) } + " ${date.dayOfMonth}"
            else "${date.dayOfMonth}"
        Text(text, label, fontSize = if (!big) 11.sp else if (columns <= 2) 15.sp else 12.sp, fontWeight = FontWeight.Bold,
            color = if (entry != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Quand le projet en cours se termine (3 jours avant, et après) : bravo, et proposer la suite
 * (mois suivant, trimestre suivant, année suivante…), d'exporter son film ou de le supprimer.
 */
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun YearBanner(projects: List<Project>, active: Project, today: LocalDate, onOpenFilm: () -> Unit) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf<Project?>(null) }
    val store = remember { context.getSharedPreferences("projets", android.content.Context.MODE_PRIVATE) }
    var hidden by remember { mutableStateOf(store.getString("bandeau_cache", "") ?: "") }
    if (today.isBefore(active.end.minusDays(3))) return
    val next = Projects.nextOf(active)
    val hasNext = projects.any { it.start == next.start }
    val key = "fin-${active.id}-${if (hasNext) "suite" else "propose"}"
    if (key == hidden) return
    val ended = active.end.isBefore(today)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(if (ended) tr("🎉 Bravo, « {1} » est terminé !", active.name) else tr("⏳ « {1} » se termine bientôt", active.name), fontWeight = FontWeight.Bold)
            Text(if (hasNext) tr("Exporte son film quand tu veux. Tu peux garder le projet pour le revoir, ou le supprimer (tes secondes restent).")
                else tr("On enchaîne avec « {1} » ? L'ancien projet reste consultable.", next.name), style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.layout.FlowRow {
                if (!hasNext) TextButton(onClick = { Projects.upsert(context, next); Projects.setActive(context, next) }) { Text(tr("Commencer « {1} »", next.name)) }
                if (ended) TextButton(onClick = onOpenFilm) { Text(tr("Exporter le film")) }
                if (ended && projects.size > 1) TextButton(onClick = { deleting = active }) { Text(tr("Supprimer le projet")) }
                TextButton(onClick = { hidden = key; store.edit().putString("bandeau_cache", key).apply() }) { Text(tr("Plus tard")) }
            }
        }
    }
    deleting?.let { d -> DeleteProjectDialog(d, onDismiss = { deleting = null }) { Projects.delete(context, d); deleting = null } }
}

/** Miniatures déjà décodées, gardées en mémoire : pas de rechargement en faisant défiler. */
/** Miniatures en mémoire, limitées à 1/6 de la mémoire de l'appli (elles sont plus grandes en 1 ou 2 colonnes). */
private val thumbCache = object : android.util.LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

@Composable
fun Thumb(journal: Journal, entry: DayEntry, modifier: Modifier) {
    val key = remember(entry) { entry.file.path + ":" + entry.file.lastModified() }
    val bmp by produceState(thumbCache.get(key), key) {
        if (value == null) value = Media.thumbnail(journal, entry)?.asImageBitmap()?.also { thumbCache.put(key, it) }
    }
    bmp?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}
