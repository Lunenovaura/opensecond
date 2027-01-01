package app.opensecond

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val journal = Journal(applicationContext)
        Reminder.schedule(applicationContext)
        setContent { Root(journal) }
    }
}

@Composable
private fun Root(journal: Journal) {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(Prefs.load(context)) }
    fun update(p: Prefs) { prefs = p; Prefs.save(context, p); Reminder.schedule(context, p) }
    var guide by remember { mutableStateOf(!prefs.onboarded) }

    OpenSecondTheme(prefs.theme) {
        if (guide) {
            Onboarding(prefs, onFinish = { p -> update(p.copy(onboarded = true)); guide = false })
        } else {
            MainScreens(journal, prefs, ::update, onReplayGuide = { guide = true })
        }
    }
}

@Composable
private fun MainScreens(journal: Journal, prefs: Prefs, update: (Prefs) -> Unit, onReplayGuide: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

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
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.CalendarMonth, null) }, label = { Text("Agenda") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.Movie, null) }, label = { Text("Film") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Réglages") })
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (tab) {
            0 -> Agenda(journal, prefs, refresh, m) { draft = it }
            1 -> FilmScreen(journal, prefs, refresh, m, snackbar)
            else -> SettingsScreen(journal, prefs, update, onReplayGuide, m)
        }
    }
}
