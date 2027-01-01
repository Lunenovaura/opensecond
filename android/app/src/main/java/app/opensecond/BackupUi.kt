package app.opensecond

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** Les deux sauvegardes possibles : le serveur OpenSecond (Docker) et un NAS en WebDAV. */
/** Où sauvegarder : un seul moyen à la fois, choisi dans une liste (Google Drive par défaut). */
object BackupMethod {
    val ALL get() = listOf("drive", "serveur", "nas", "aucune").filter { it != "drive" || Drive.available }
    fun get(c: android.content.Context): String {
        val p = c.getSharedPreferences("sauvegarde_options", android.content.Context.MODE_PRIVATE)
        p.getString("methode", null)?.takeIf { it in ALL }?.let { return it }
        val cfg = BackupConfig.load(c)   // ancienne configuration : on garde ce qui était branché
        return when { cfg.serverOn -> "serveur"; cfg.davOn -> "nas"; Drive.available -> "drive"; else -> "aucune" }
    }
    fun set(c: android.content.Context, m: String) =
        c.getSharedPreferences("sauvegarde_options", android.content.Context.MODE_PRIVATE).edit().putString("methode", m).apply()
    fun label(m: String) = when (m) {
        "serveur" -> tr("🖥️ Mon serveur (Docker)"); "nas" -> tr("🗄️ Mon NAS (WebDAV)")
        "aucune" -> tr("📱 Seulement sur ce téléphone"); else -> tr("☁️ Google Drive")
    }
}

@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BackupSection(journal: Journal, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(BackupConfig.load(context)) }
    fun save(c: BackupConfig) { cfg = c; BackupConfig.save(context, c) }
    var method by remember { mutableStateOf(BackupMethod.get(context)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var conflicts by remember { mutableStateOf<List<java.time.LocalDate>>(emptyList()) }
    var pairing by remember { mutableStateOf(false) }
    var davEdit by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var restoreFrom by remember { mutableStateOf<String?>(null) }
    val dv = Drive.version
    val driveOn = remember(dv) { Drive.connected(context) }
    val ready = when (method) { "drive" -> driveOn; "serveur" -> cfg.serverOn; "nas" -> cfg.davOn; else -> false }

    fun run(block: suspend () -> SyncReport?) {
        busy = true; message = null
        scope.launch {
            val r = runCatching { block() }.getOrElse { SyncReport(errors = listOf(it.message ?: "erreur")) }
            busy = false
            cfg = BackupConfig.load(context)
            if (r != null) { message = r.text(); conflicts = r.conflicts }
            onChanged()
        }
    }

    // ---- le choix : une liste déroulante
    androidx.compose.material3.ExposedDropdownMenuBox(expanded = menu, onExpandedChange = { menu = it }) {
        OutlinedTextField(
            value = BackupMethod.label(method), onValueChange = {}, readOnly = true,
            label = { Text(tr("Où sauvegarder ?")) },
            trailingIcon = { androidx.compose.material3.ExposedDropdownMenuDefaults.TrailingIcon(expanded = menu) },
            modifier = Modifier.fillMaxWidth().menuAnchor(androidx.compose.material3.MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            BackupMethod.ALL.forEach { m ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(BackupMethod.label(m)) }, onClick = {
                    method = m; BackupMethod.set(context, m); menu = false; message = null; conflicts = emptyList()
                })
            }
        }
    }

    // ---- seulement le moyen choisi
    when (method) {
        "drive" -> {
            if (driveOn) Text(tr("Connecté. Tes secondes sont copiées dans le dossier « OpenSecond » de ton Drive, automatiquement à l'ouverture et à la fermeture de l'appli."),
                style = MaterialTheme.typography.bodySmall)
            else {
                Text(tr("OpenSecond ne voit que son propre dossier, jamais le reste de ton Drive."), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { Drive.startLogin(context) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Se connecter à Google Drive")) }
            }
            Drive.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                color = if (it.startsWith("⚠️")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
            if (driveOn) TextButton(onClick = { Drive.disconnect(context) }) { Text(tr("Déconnecter Google Drive")) }
        }
        "serveur" -> {
            if (cfg.serverOn) {
                Text(tr("Connecté à {1} (compte {2}). Sauvegarde automatique à l'ouverture et à la fermeture de l'appli, quand le serveur est joignable.", cfg.serverUrl, cfg.serverUser),
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { save(cfg.copy(serverUrl = "", serverToken = "", serverUser = "")) }) { Text(tr("Déconnecter")) }
            } else {
                Text(tr("Le serveur Docker OpenSecond, chez toi. Envoie tes secondes et récupère celles ajoutées depuis l'ordinateur."),
                    style = MaterialTheme.typography.bodySmall)
                Button(onClick = { pairing = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("Connecter mon serveur")) }
                TextButton(onClick = {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$GITHUB/tree/main/server"))) }
                }) { Text(tr("Installer le serveur OpenSecond (Docker)")) }
            }
        }
        "nas" -> {
            Text(if (cfg.davOn) tr("Copie vers {1}. Seuls les fichiers nouveaux ou modifiés sont envoyés ; rien n'est jamais supprimé sur le NAS.", cfg.davUrl)
                else tr("Synology, QNAP, Nextcloud… : une copie de ton dossier OpenSecond, avec la même organisation."), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { davEdit = true }, modifier = Modifier.fillMaxWidth()) { Text(if (cfg.davOn) tr("Modifier") else tr("Configurer mon NAS")) }
        }
        else -> Text(tr("📱 Sur ce téléphone, toujours : dans Documents/OpenSecond. Tes vidéos entières restent dans ta galerie.") + " " +
            tr("⚠️ Si ton téléphone est perdu, volé ou cassé, tes secondes disparaissent avec lui."), style = MaterialTheme.typography.bodySmall)
    }

    if (ready) {
        Text(tr("Ce que garde chaque projet (secondes ou vidéos entières) se règle avec le projet, en haut des Réglages."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tr("🏁 Quand un projet est terminé"), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        val pv2 = Projects.version
        val policy = remember(pv2) { Projects.finishedPolicy(context) }
        var confirmDrop by remember { mutableStateOf(false) }
        Choice(policy == "garder", Modifier.fillMaxWidth(), onClick = { Projects.setFinishedPolicy(context, "garder") }) {
            Text(tr("Tout garder"), fontWeight = FontWeight.SemiBold)
            Text(tr("La sauvegarde reste comme pendant le projet (secondes, et vidéos entières si le projet les gardait)."), style = MaterialTheme.typography.bodySmall)
        }
        Choice(policy == "secondes", Modifier.fillMaxWidth(), onClick = { Projects.setFinishedPolicy(context, "secondes") }) {
            Text(tr("Ne garder que les secondes"), fontWeight = FontWeight.SemiBold)
            Text(tr("Les vidéos entières sont retirées de la sauvegarde pour gagner de la place ; les secondes restent."), style = MaterialTheme.typography.bodySmall)
        }
        Choice(policy == "supprimer", Modifier.fillMaxWidth(), onClick = { if (policy != "supprimer") confirmDrop = true }) {
            Text(tr("Retirer de la sauvegarde"), fontWeight = FontWeight.SemiBold)
            Text(tr("Tout le projet est retiré de la sauvegarde : il ne reste que sur ce téléphone."), style = MaterialTheme.typography.bodySmall)
        }
        if (confirmDrop) AlertDialog(onDismissRequest = { confirmDrop = false },
            title = { Text(tr("Retirer les projets terminés de la sauvegarde ?")) },
            text = { Text(tr("Les jours qui n'appartiennent qu'à des projets terminés seront effacés de la sauvegarde à la prochaine synchronisation. Ils resteront sur ce téléphone, mais si tu le perds, ils seront perdus.")) },
            confirmButton = { TextButton(onClick = { confirmDrop = false; Projects.setFinishedPolicy(context, "supprimer") }) { Text(tr("Retirer"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDrop = false }) { Text(tr("Annuler")) } })
        ToggleRow(tr("Seulement en Wi-Fi"), tr("Pour les sauvegardes automatiques."), cfg.wifiOnly) { save(cfg.copy(wifiOnly = it)) }
        Button(onClick = { run { Sync.runAll(context, journal, auto = false) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text(tr("  Sauvegarde en cours…")) } else Text(tr("Sauvegarder maintenant"))
        }
        if (cfg.lastRun.isNotEmpty()) Text(tr("Dernière sauvegarde : {1} — {2}", cfg.lastRun, cfg.lastResult), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    message?.let { androidx.compose.foundation.text.selection.SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) } }
    if (conflicts.isNotEmpty()) {
        Text(tr("Ces jours ont une seconde différente sur le téléphone et sur le serveur : {1}{2}. Laquelle garder ?", conflicts.take(6).joinToString { dayLabel(it) }, if (conflicts.size > 6) "…" else ""),
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { val only = conflicts.toSet(); run { Sync.syncServer(context, journal, cfg, "telephone", only) } }) { Text(tr("Celles du téléphone")) }
            OutlinedButton(onClick = { val only = conflicts.toSet(); run { Sync.syncServer(context, journal, cfg, "serveur", only) } }) { Text(tr("Celles du serveur")) }
        }
        Text(tr("Rien n'est perdu : la seconde remplacée part dans la corbeille (30 jours)."), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    // ---- restauration (nouveau téléphone, réinstallation)
    if (ready) {
        TextButton(onClick = { restoreFrom = method }, enabled = !busy) { Text(tr("♻️ Restaurer une sauvegarde")) }
        restoreFrom?.let { from ->
            AlertDialog(onDismissRequest = { restoreFrom = null },
                title = { Text(tr("Restaurer la sauvegarde ?")) },
                text = { Text(tr("OpenSecond récupère ce qui manque sur ce téléphone : secondes, projets, réglages et séries. Rien n'est effacé, ni ici ni dans la sauvegarde. Ça peut prendre quelques minutes.")) },
                confirmButton = { TextButton(onClick = { restoreFrom = null; run { Restore.run(context, from) } }) { Text(tr("Restaurer")) } },
                dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text(tr("Annuler")) } })
        }
    } else if (method != "aucune") {
        Text(tr("Pour restaurer une sauvegarde, connecte d'abord Google Drive, ton serveur ou ton NAS : le bouton « Restaurer » apparaîtra ici."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (pairing) PairDialog(onDismiss = { pairing = false }) { c ->
        save(cfg.copy(serverUrl = c.serverUrl, serverToken = c.serverToken, serverUser = c.serverUser)); pairing = false
        run { Sync.runAll(context, journal, auto = false) }
    }
    if (davEdit) DavDialog(cfg, onDismiss = { davEdit = false }, onRemove = { save(cfg.copy(davUrl = "", davUser = "", davPassword = "")); davEdit = false }) { c ->
        save(c); davEdit = false
        run { Sync.runAll(context, journal, auto = false) }
    }
}

@Composable
private fun PairDialog(onDismiss: () -> Unit, onPaired: (BackupConfig) -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun go(s: String, c: String) {
        busy = true; error = null
        scope.launch {
            runCatching { Sync.pair(s, c) }
                .onSuccess { onPaired(it) }
                .onFailure { error = it.message ?: tr("Connexion impossible") }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Connecter mon serveur")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Sur l'ordinateur, dans l'appli web OpenSecond : Réglages → Téléphones connectés → Connecter un téléphone. Puis scanne le QR code."),
                    style = MaterialTheme.typography.bodySmall)
                if (scanning) {
                    Text(tr("Vise le QR code affiché sur l'ordinateur, à 20-30 cm."), style = MaterialTheme.typography.bodySmall)
                    QrScanner(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp))) { text ->
                        val parsed = Sync.parseQr(text)
                        if (parsed != null && !busy) { scanning = false; server = parsed.first; code = parsed.second; go(parsed.first, parsed.second) }
                        else if (parsed == null) error = tr("Ce QR code n'est pas celui d'OpenSecond")
                    }
                } else Button(onClick = { scanning = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("📷 Scanner le QR code")) }
                Text(tr("Ou à la main :"), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(server, { server = it.trim() }, label = { Text(tr("Adresse (ex. 192.168.1.1:8095)")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(code, { code = it.trim() }, label = { Text(tr("Code affiché sous le QR code")) }, singleLine = true)
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text(tr("Le téléphone reçoit un accès propre à ton compte, que tu peux retirer depuis l'appli web. Aucune donnée ne passe par Internet si le serveur est chez toi."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = server.isNotBlank() && code.isNotBlank() && !busy, onClick = { go(server, code) }) { Text(tr("Connecter")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

@Composable
private fun DavDialog(cfg: BackupConfig, onDismiss: () -> Unit, onRemove: () -> Unit, onSave: (BackupConfig) -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(cfg.davUrl) }
    var user by remember { mutableStateOf(cfg.davUser) }
    var pass by remember { mutableStateOf(cfg.davPassword) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Mon NAS (WebDAV)")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Synology : installe le paquet « WebDAV Server », puis indique l'adresse du dossier, par ex. http://192.168.1.30:5005/home/OpenSecond (il est créé s'il n'existe pas)."),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(url, { url = it.trim() }, label = { Text(tr("Adresse du dossier")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(user, { user = it.trim() }, label = { Text(tr("Identifiant")) }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text(tr("Mot de passe")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Text(tr("Conseil : crée sur le NAS un compte réservé à OpenSecond, qui n'a accès qu'à ce dossier. Le mot de passe reste dans l'espace privé de l'appli."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (cfg.davOn) TextButton(onClick = onRemove) { Text(tr("Ne plus sauvegarder sur le NAS"), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = url.isNotBlank() && !busy, onClick = {
                val c = cfg.copy(davUrl = Sync.cleanUrl(url), davUser = user, davPassword = pass)
                busy = true; error = null
                scope.launch {
                    runCatching { Sync.testDav(c) }.onSuccess { onSave(c) }.onFailure { error = tr("Connexion impossible : {1}", it.message) }
                    busy = false
                }
            }) { Text(tr("Tester et enregistrer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

/** Lecture d'un QR code avec la caméra (sans service Google). */
@Composable
fun QrScanner(modifier: Modifier, onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var ok by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it }
    LaunchedEffect(Unit) { if (!ok) ask.launch(Manifest.permission.CAMERA) }
    // COMPATIBLE : l'aperçu s'affiche bien dans une fenêtre de dialogue
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }; executor.shutdown() } }
    LaunchedEffect(ok) {
        if (!ok) return@LaunchedEffect
        val f = ProcessCameraProvider.getInstance(context)
        val provider = suspendCancellableCoroutine { c -> f.addListener({ c.resume(f.get()) }, ContextCompat.getMainExecutor(context)) }
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        val reader = MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
        }
        // image assez grande pour lire un QR code dense, même à une certaine distance
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(executor) { img ->
            try {
                val plane = img.planes[0]
                val buf = plane.buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                val src = PlanarYUVLuminanceSource(bytes, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
                val text = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))).text }
                    .recoverCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src.invert()))).text }   // QR clair sur fond sombre
                    .getOrNull()
                reader.reset()
                if (text != null) ContextCompat.getMainExecutor(context).execute { onText(text) }
            } finally { img.close() }
        }
        runCatching { provider.unbindAll(); provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (ok) AndroidView({ view }, Modifier.fillMaxWidth().height(260.dp))
        else Text(tr("Autorise la caméra pour scanner."), Modifier.padding(12.dp))
    }
}
