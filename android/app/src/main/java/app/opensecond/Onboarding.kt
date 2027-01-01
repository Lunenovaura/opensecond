package app.opensecond

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Guide de premier lancement : rien n'est gravé dans le marbre. */
@Composable
fun Onboarding(start: Prefs, onFinish: (Prefs) -> Unit) {
    StatusBarIcons(light = false)
    var step by remember { mutableIntStateOf(0) }
    var p by remember { mutableStateOf(start) }
    val last = 4

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(22.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                repeat(last + 1) { i ->
                    Box(Modifier.padding(3.dp).height(7.dp).width(if (i == step) 22.dp else 7.dp).clip(RoundedCornerShape(4.dp))
                        .background(if (i == step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline))
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
                when (step) {
                    0 -> {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LogoTile(96) }
                        Spacer(Modifier.height(18.dp))
                        Title(tr("Bienvenue !"))
                        Body(tr("Chaque jour, garde une seconde de ta journée : un rire, un paysage, un plat, un moment banal. Au bout d'un mois, d'un été ou d'une année, OpenSecond en fait un petit film."))
                        Hint(tr("Quelques questions pour démarrer, et c'est parti."))
                    }
                    1 -> {
                        Title(tr("⏱️ Combien de temps par jour ?"))
                        Hint(tr("La durée de chaque moment dans ton film."))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DURATIONS.forEach { d ->
                                FilterChip(selected = p.durationS == d, onClick = { p = p.copy(durationS = d) }, label = { Text(fmtSeconds(d), fontSize = 17.sp) })
                            }
                        }
                        val year = (365 * p.durationS).toInt()
                        Info(tr("Un mois ≈ {1} s de film · une année ≈ {2} min {3} s", (30 * p.durationS).toInt(), year / 60, "%02d".format(year % 60)))
                        Hint(tr("1 seconde, c'est le classique : rythmé, et ça donne envie de tout revoir."))
                    }
                    2 -> {
                        Title(tr("🎬 Quel format pour ton film ?"))
                        Hint(tr("Là où tu comptes le regarder ou le partager."))
                        ASPECTS.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                                row.forEach { (id, name, use) ->
                                    Choice(p.aspect == id, Modifier.weight(1f), onClick = { p = p.copy(aspect = id) }) {
                                        val r = id.split(":").let { (a, b) -> a.toFloat() / b.toFloat() }
                                        Box(Modifier.height(34.dp).aspectRatio(r).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)))
                                        Spacer(Modifier.height(6.dp))
                                        Text(name, fontWeight = FontWeight.Bold); Text("$id · $use", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Text(tr("Et si une vidéo n'a pas ce format ?"), fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = p.fit == "recadrer", onClick = { p = p.copy(fit = "recadrer") }, label = { Text(tr("Zoom")) })
                            FilterChip(selected = p.fit == "bandes", onClick = { p = p.copy(fit = "bandes") }, label = { Text(tr("Fond noir")) })
                            FilterChip(selected = p.fit == "flou", onClick = { p = p.copy(fit = "flou") }, label = { Text(tr("Fond flouté")) })
                        }
                        Hint(if (p.fit == "recadrer") tr("La vidéo est zoomée pour remplir l'écran : plein cadre, mais les bords sont coupés.")
                        else if (p.fit == "flou") tr("La vidéo garde tout son cadre, sur un fond fait de la même image, agrandie et floutée.")
                        else tr("La vidéo garde tout son cadre, avec un fond noir autour. Sobre, façon cinéma."))
                    }
                    3 -> {
                        Title(tr("💾 Où garder tes secondes ?"))
                        Choice(p.backup == "telephone", Modifier.fillMaxWidth(), onClick = { p = p.copy(backup = "telephone") }) {
                            Text(tr("📱 Seulement sur ce téléphone"), fontWeight = FontWeight.Bold)
                            Text(tr("Rien à configurer, tout marche sans Internet."), style = MaterialTheme.typography.bodySmall)
                            Text(tr("⚠️ Si ton téléphone est perdu, volé ou cassé, tes secondes disparaissent avec lui."), style = MaterialTheme.typography.bodySmall)
                        }
                        if (Drive.available) Spacer(Modifier.height(10.dp))
                        if (Drive.available) Choice(p.backup == "drive", Modifier.fillMaxWidth(), onClick = { p = p.copy(backup = "drive") }) {
                            Text(tr("☁️ Google Drive"), fontWeight = FontWeight.Bold)
                            Text(tr("Une copie automatique en Wi-Fi, dans un dossier réservé à l'appli."), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(10.dp))
                        Choice(p.backup == "serveur", Modifier.fillMaxWidth(), onClick = { p = p.copy(backup = "serveur") }) {
                            Text(tr("🖥️ Mon propre serveur"), fontWeight = FontWeight.Bold)
                            Text(tr("Pour celles et ceux qui ont un NAS ou le serveur OpenSecond (Docker). Voir la page GitHub du projet."), style = MaterialTheme.typography.bodySmall)
                        }
                        Hint(tr("Tu pourras changer de choix à tout moment dans les réglages, sans rien perdre."))
                    }
                    else -> {
                        Title(tr("✨ C'est noté !"))
                        Recap(tr("Durée par jour"), fmtSeconds(p.durationS))
                        Recap(tr("Format"), ASPECTS.first { it.first == p.aspect }.let { "${it.second} ${it.first}" })
                        Recap(tr("Si le format diffère"), when (p.fit) { "bandes" -> tr("fond noir"); "flou" -> tr("fond flouté"); else -> tr("recadré (zoom)") })
                        Recap(tr("Sauvegarde"), when (p.backup) { "drive" -> tr("Google Drive (connexion juste après)"); "serveur" -> tr("mon serveur (à relier dans Réglages)"); else -> tr("sur ce téléphone") })
                        Spacer(Modifier.height(10.dp))
                        Info(tr("🪨 Rien n'est gravé dans le marbre. Tu peux tout changer plus tard dans Réglages → Mon film. Tes vidéos ne sont jamais modifiées : le format ne sert qu'au montage."))
                        Hint(tr("Pour ta première seconde : touche le bouton caméra en bas à droite, ou n'importe quel jour de l'agenda."))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (step > 0) OutlinedButton(onClick = { step-- }, Modifier.weight(1f).height(50.dp)) { Text(tr("Retour")) }
                Button(onClick = { if (step < last) step++ else onFinish(p) }, Modifier.weight(1f).height(50.dp)) {
                    Text(when (step) { 0 -> tr("Commencer"); last -> tr("C'est parti !"); else -> tr("Suivant") }, fontWeight = FontWeight.Bold)
                }
            }
            if (step < last) TextButton(onClick = { onFinish(start) }, Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Passer, je verrai plus tard")) }
            if (step == 0) TextButton(onClick = { Restore.openBackup = true; onFinish(start) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(tr("J'ai déjà une sauvegarde : la restaurer"))
            }
        }
    }
}

@Composable private fun Title(t: String) { Text(t, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Spacer(Modifier.height(10.dp)) }
@Composable private fun Body(t: String) { Text(t, style = MaterialTheme.typography.bodyLarge); Spacer(Modifier.height(10.dp)) }
@Composable private fun Hint(t: String) { Spacer(Modifier.height(8.dp)); Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
@Composable private fun Info(t: String) {
    Spacer(Modifier.height(12.dp))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(14.dp)) {
        Text(t, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
    }
}
@Composable private fun Recap(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp)) {
        Text(k, Modifier.weight(1f)); Text(v, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Choice(selected: Boolean, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.55f),
        ),
    ) { Column(Modifier.padding(14.dp)) { content() } }
}
