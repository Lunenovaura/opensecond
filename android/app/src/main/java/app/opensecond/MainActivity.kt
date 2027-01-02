package app.opensecond

import android.content.Intent
import android.os.Build
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        I18n.init(this)
        preferFastestRefreshRate()
        Reminder.schedule(applicationContext)
        val app = applicationContext
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { Sync.runAll(app, Journal.open(app), auto = true) } }
        handleRedirect(intent)
        setContent { Root() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRedirect(intent)
    }

    /** Retour de la connexion Google Drive. */
    private fun handleRedirect(intent: Intent?) {
        intent?.getStringExtra(Widgets.EXTRA_PROJECT)?.let { pid ->
            Projects.load(this).firstOrNull { it.id == pid }?.let { Projects.setActive(this, it) }
            intent.removeExtra(Widgets.EXTRA_PROJECT)
        }
        if (intent?.getBooleanExtra(Widgets.EXTRA_CAMERA, false) == true) { Restore.openCamera = true; intent.removeExtra(Widgets.EXTRA_CAMERA) }
        val uri = intent?.data ?: return
        if (uri.scheme != packageName || uri.path != "/oauth2redirect") return
        val app = applicationContext
        lifecycleScope.launch {
            val err = Drive.finishLogin(app, uri)
            Drive.lastMessage = err?.let { "⚠️ $it" } ?: tr("✓ Google Drive connecté. Première sauvegarde en cours…")
            android.widget.Toast.makeText(app, Drive.lastMessage, android.widget.Toast.LENGTH_LONG).show()
            if (err == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Sync.runAll(app, Journal.open(app), auto = false) } }
            Drive.version++
        }
    }

    override fun onStop() {
        super.onStop()
        val app = applicationContext
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val prefs = Prefs.load(app)
                val followed = Projects.load(app).firstOrNull { it.id == prefs.iconProject } ?: Projects.active(app)
                val seg = if (prefs.dynamicIcon) Projects.progress(Journal.open(app), followed).segments else 0
                Projects.applyIcon(app, prefs.dynamicIcon, seg)
            }
            runCatching { Widgets.refresh(app) }
            runCatching { Sync.runAll(app, Journal.open(app), auto = true) }   // sauvegarde en partant, si configurée
        }
    }

    /** Demande l'affichage le plus fluide de l'écran (90 ou 120 Hz quand le téléphone le permet). */
    private fun preferFastestRefreshRate() {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val d = display ?: return
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
        }
    }
}

@Composable
private fun Root() {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(Prefs.load(context)) }   // réglages de l'appli
    var journal by remember { mutableStateOf(Journal.open(context)) }
    // Le projet choisi apporte ses propres réglages de film (format, durée, texte, musique) et sa couleur.
    val pv = Projects.version
    val project = remember(pv) { Projects.active(context) }
    val effective = prefs.withFilm(project.film)
    fun saveGlobal(p: Prefs) { prefs = p; Prefs.save(context, p); Reminder.schedule(context, p) }
    fun update(p: Prefs) {
        val film = p.filmJson()
        if (film != effective.filmJson()) Projects.upsert(context, Projects.active(context).copy(film = film))
        saveGlobal(p.withFilm(prefs.filmJson()))   // les réglages de l'appli gardent leurs propres valeurs de film
    }
    var guide by remember { mutableStateOf(!prefs.onboarded) }
    LaunchedEffect(Restore.version) { if (Restore.version > 0) { prefs = Prefs.load(context); journal = Journal.open(context); guide = false } }
    val scope = rememberCoroutineScope()

    fun moveStorage(target: String, done: (String?) -> Unit) {
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                runCatching {
                    val to = if (target == "documents") Journal.documentsRoot(context) else Journal.appRoot(context)
                    if (Build.VERSION.SDK_INT == 29 && target == "documents" && !android.os.Environment.isExternalStorageLegacy()) error(tr("Accès au dossier Documents refusé"))
                    Journal.move(journal.root, to)
                }.exceptionOrNull()?.let { tr("Le déplacement a échoué : {1}. Rien n'a été effacé.", it.message) }
            }
            if (err == null) { saveGlobal(prefs.copy(storage = target)); journal = Journal.open(context) }
            done(err)
        }
    }

    // Les secondes vont dans Documents/OpenSecond : on y déplace (une fois) celles de l'ancien dossier privé.
    var migrating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val legacyOk = Build.VERSION.SDK_INT != 29 || android.os.Environment.isExternalStorageLegacy()
        if (prefs.storage != "documents" && legacyOk) {
            val old = Journal.appRoot(context)
            if (old.exists() && (old.listFiles()?.isNotEmpty() == true)) {
                migrating = true
                moveStorage("documents") { migrating = false }
            } else { saveGlobal(prefs.copy(storage = "documents")); journal = Journal.open(context) }
        }
    }

    OpenSecondTheme(prefs.theme, accent = project.accent) {
        if (migrating) {
            androidx.compose.material3.AlertDialog(onDismissRequest = {}, confirmButton = {},
                title = { Text(tr("Rangement de tes secondes")) },
                text = { Text(tr("OpenSecond les déplace dans Documents/OpenSecond. Chaque fichier est vérifié. Ne ferme pas l'appli.")) })
        }
        if (guide) {
            Onboarding(effective, onFinish = { p ->
                saveGlobal(p.copy(onboarded = true)); update(p.copy(onboarded = true)); guide = false
                WhatsNew.markSeen(context)
                when (p.backup) {
                    "drive" -> { BackupMethod.set(context, "drive"); Drive.startLogin(context) }
                    "serveur" -> BackupMethod.set(context, "serveur")
                    else -> BackupMethod.set(context, "aucune")
                }
            })
        } else {
            MainScreens(journal, effective, ::update, onReplayGuide = { guide = true })
            WhatsNewDialog(onboarded = prefs.onboarded)
            UpdateDialog(effective)
        }
    }
}

@Composable
private fun MainScreens(
    journal: Journal, prefs: Prefs, update: (Prefs) -> Unit, onReplayGuide: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(Restore.openBackup) { if (Restore.openBackup) { tab = 2; Restore.openBackup = false } }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    var camera by remember { mutableStateOf(false) }
    LaunchedEffect(Restore.openCamera) { if (Restore.openCamera) { camera = true; Restore.openCamera = false } }
    if (camera) {
        BackHandler { camera = false }
        CameraScreen(prefs, onClose = { camera = false }) { uri, isPhoto ->
            camera = false
            draft = Draft(java.time.LocalDate.now(), uri, isPhoto, fromCamera = true)
        }
        return
    }
    val d = draft
    if (d != null) {
        BackHandler { draft = null }
        Editor(journal, prefs, d, snackbar, onDone = { draft = null; refresh++ })
        return
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.CalendarMonth, null) }, label = { Text(tr("Agenda")) })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.Movie, null) }, label = { Text(tr("Film")) })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.Settings, null) }, label = { Text(tr("Réglages")) })
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> Agenda(journal, prefs, refresh + Pending.done, m, onCamera = { camera = true }, onOpenFilm = { tab = 1 }) { draft = it }
            1 -> FilmScreen(journal, prefs, update, refresh + Pending.done, m, snackbar)
            else -> SettingsScreen(journal, prefs, update, onReplayGuide, m)
        }
    }
}
