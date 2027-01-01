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
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BackupSection(journal: Journal, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(BackupConfig.load(context)) }
    fun save(c: BackupConfig) { cfg = c; BackupConfig.save(context, c) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var conflicts by remember { mutableStateOf<List<java.time.LocalDate>>(emptyList()) }
    var pairing by remember { mutableStateOf(false) }
    var davEdit by remember { mutableStateOf(false) }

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

    Text(tr("📱 Sur ce téléphone, toujours : dans Documents/OpenSecond. Tes vidéos entières restent dans ta galerie."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    // ---- Google Drive
    val dv = Drive.version
    val driveOn = remember(dv) { Drive.connected(context) }
    val driveFull = remember(dv) { Drive.fullVideos(context) }
    Choice(driveOn, Modifier.fillMaxWidth(), onClick = { if (!driveOn) Drive.startLogin(context) }) {
        Text(tr("☁️ Google Drive"), fontWeight = FontWeight.Bold)
        if (driveOn) Text(tr("Connecté. Tes secondes sont copiées dans le dossier « OpenSecond » de ton Drive, automatiquement à l'ouverture et à la fermeture de l'appli."),
            style = MaterialTheme.typography.bodySmall)
        else Text(tr("Touche pour te connecter à ton compte Google. OpenSecond ne voit que son propre dossier, jamais le reste de ton Drive."),
            style = MaterialTheme.typography.bodySmall)
    }
    Drive.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
        color = if (it.startsWith("⚠️")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
    if (driveOn) {
        TextButton(onClick = { Drive.disconnect(context) }) { Text(tr("Déconnecter Google Drive")) }
    }

    // ---- options avancées : serveur maison et NAS
    var advanced by remember { mutableStateOf(cfg.serverOn || cfg.davOn) }
    TextButton(onClick = { advanced = !advanced }) {
        Text((if (advanced) "▾ " else "▸ ") + tr("Options avancées (Docker, WebDAV)"))
    }
    if (advanced) {
        // ---- serveur OpenSecond
        Choice(cfg.serverOn, Modifier.fillMaxWidth(), onClick = { if (!cfg.serverOn) pairing = true }) {
            Text(tr("🖥️ Mon serveur (Docker)"), fontWeight = FontWeight.Bold)
            if (cfg.serverOn) {
                Text(tr("Connecté à {1} (compte {2}). Sauvegarde automatique à l'ouverture et à la fermeture de l'appli, quand le serveur est joignable.", cfg.serverUrl, cfg.serverUser),
                    style = MaterialTheme.typography.bodySmall)
            } else Text(tr("Le serveur Docker OpenSecond, chez toi. Envoie tes secondes et récupère celles ajoutées depuis l'ordinateur."),
                style = MaterialTheme.typography.bodySmall)
        }
        if (cfg.serverOn) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { save(cfg.copy(serverUrl = "", serverToken = "", serverUser = "")) }) { Text(tr("Déconnecter")) }
        }

        // ---- NAS WebDAV
        Choice(cfg.davOn, Modifier.fillMaxWidth(), onClick = { davEdit = true }) {
            Text(tr("🗄️ Mon NAS (WebDAV)"), fontWeight = FontWeight.Bold)
            if (cfg.davOn) Text(tr("Copie vers {1}. Seuls les fichiers nouveaux ou modifiés sont envoyés ; rien n'est jamais supprimé sur le NAS.", cfg.davUrl),
                style = MaterialTheme.typography.bodySmall)
            else Text(tr("Synology, QNAP, Nextcloud… : une copie de ton dossier OpenSecond, avec la même organisation."),
                style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$GITHUB/tree/main/server"))) }
        }) { Text(tr("Installer le serveur OpenSecond (Docker)")) }
    }

    if (cfg.serverOn || cfg.davOn || driveOn) {
        Text(tr("Que sauvegarder ?"), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        Choice(!driveFull, Modifier.fillMaxWidth(), onClick = { Drive.setFullVideos(context, false) }) {
            Text(tr("Seulement mes secondes"), fontWeight = FontWeight.SemiBold)
            Text(tr("Très léger. Idéal si tes vidéos sont déjà sauvegardées (Google Photos…)."), style = MaterialTheme.typography.bodySmall)
        }
        Choice(driveFull, Modifier.fillMaxWidth(), onClick = { Drive.setFullVideos(context, true) }) {
            Text(tr("Aussi les vidéos entières"), fontWeight = FontWeight.SemiBold)
            Text(tr("Plus lourd, mais tu pourras rechoisir le moment même sur un nouveau téléphone. Pour les projets terminés, tu peux ensuite ne garder que les secondes (Mes projets)."),
                style = MaterialTheme.typography.bodySmall)
        }
        if (driveFull && cfg.serverOn) Text(tr("Le serveur Docker reçoit pour l'instant les secondes seulement ; les vidéos entières vont sur Google Drive et le NAS."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    if (cfg.serverOn || cfg.davOn || driveOn) {
        var restoreFrom by remember { mutableStateOf<String?>(null) }
        Text(tr("♻️ Restaurer une sauvegarde"), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Text(tr("Nouveau téléphone ou appli réinstallée : récupère tes secondes, tes projets et tes réglages."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (driveOn) OutlinedButton(onClick = { restoreFrom = "drive" }, enabled = !busy) { Text(tr("Depuis Google Drive")) }
            if (cfg.davOn) OutlinedButton(onClick = { restoreFrom = "nas" }, enabled = !busy) { Text(tr("Depuis mon NAS")) }
            if (cfg.serverOn) OutlinedButton(onClick = { restoreFrom = "serveur" }, enabled = !busy) { Text(tr("Depuis mon serveur")) }
        }
        restoreFrom?.let { from ->
            AlertDialog(onDismissRequest = { restoreFrom = null },
                title = { Text(tr("Restaurer la sauvegarde ?")) },
                text = { Text(tr("OpenSecond récupère ce qui manque sur ce téléphone : secondes, projets, réglages et séries. Rien n'est effacé, ni ici ni dans la sauvegarde. Ça peut prendre quelques minutes.")) },
                confirmButton = { TextButton(onClick = { restoreFrom = null; run { Restore.run(context, from) } }) { Text(tr("Restaurer")) } },
                dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text(tr("Annuler")) } })
        }
    } else if (Restore.openBackup.not()) {
        Text(tr("Pour restaurer une sauvegarde, connecte d'abord Google Drive, ton serveur ou ton NAS : le bouton « Restaurer » apparaîtra ici."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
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
