package app.medifiche.ui

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import app.medifiche.BuildConfig

import android.Manifest
import android.content.pm.PackageManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.medifiche.data.BoxCode
import app.medifiche.data.Drug
import app.medifiche.data.Fmt
import app.medifiche.data.BoxVotes
import app.medifiche.data.Gs1
import app.medifiche.labs.BoxReader
import app.medifiche.labs.SquareReader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// ====================================================================== Recherche

@Composable
fun FindDrugScreen(r: Route.FindDrug, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var q by rememberSaveable { mutableStateOf("") }
    val bdState by app.bdpm.state.collectAsState()
    val found by load(q, bdState.running) {
        val ok = q.trim().length >= 2
        Triple(q, if (ok) bdpm.withSubstances(bdpm.search(q)) else emptyList(), if (ok) bdpm.withSubstances(bdpm.withSubstance(q)) else emptyList())
    }
    // Relu à chaque changement d'état du téléchargement
    val installed = bdState.let { app.bdpm.installed }

    fun picked(p: DrugPick) {
        if (r.purpose == PickFor.LOOKUP || r.onPick == null) { if (p.drug != null) nav.replace(Route.DrugInfo(p.drug.cis, p.code)) }
        else r.onPick.invoke(p)
    }

    val scan: () -> Unit = {
        nav.push(Route.Scan { code ->
            nav.pop()
            val d = app.bdpm.byBox(code)
            if (d != null) picked(DrugPick(d, code, d.shortName))
            else nav.toast = if (app.bdpm.installed) "Boîte inconnue : tapez son nom" else "Téléchargez d'abord la liste des médicaments"
        })
    }

    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Field(q, { q = it }, "Nom du médicament ou substance", placeholder = "Doliprane, ibuprofène…", trailing = {
                if (q.isNotBlank()) IconButton(scan) { Icon(Icons.Default.QrCodeScanner, "Scanner une boîte", tint = c.accent) }
            })
        }
        if (q.isBlank()) item {
            SecondaryButton("Scanner une boîte", scan, icon = Icons.Default.QrCodeScanner)
        }
        if (!installed && q.isBlank()) item { DrugBaseCard() }
        if (!installed && q.isBlank() && r.purpose != PickFor.LOOKUP) item {
            Text("Sans télécharger, tapez simplement le nom : vous pourrez l'ajouter tel quel.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
        }
        if (q.isNotBlank() && r.purpose != PickFor.LOOKUP) item {
            MvCard(onClick = { picked(DrugPick(null, null, q.trim())) }) {
                Text("Ajouter « ${q.trim()} »", style = MaterialTheme.typography.titleMedium, color = c.accent)
                Text(if (installed) "Tel que vous l'avez écrit, s'il n'est pas dans la liste (préparation, médicament étranger, complément…)" else "Tel que vous l'avez écrit, sans rien télécharger.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        if (!installed && q.isNotBlank()) item { DrugBaseCard() }
        val list = found?.second ?: emptyList()
        val others = found?.third ?: emptyList()
        // Par paquets de 10 : seuls ceux à l'écran sont dessinés
        fun cards(drugs: List<Drug>) = items(drugs.chunked(10).size) { i ->
            MvList {
                drugs.chunked(10)[i].forEach { d ->
                    RowItem(d.shortName, listOf(d.form, d.substances.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · ") +
                        if (!d.marketed) " · plus commercialisé" else "",
                        Icons.Default.Medication, iconTint = if (d.marketed) null else c.textSecondary,
                        onClick = { picked(DrugPick(d, null, d.shortName)) })
                }
            }
        }
        cards(list)
        if (others.isNotEmpty()) {
            item { SectionTitle(if (list.isEmpty()) "Contiennent cette substance" else "Autres noms, même substance") }
            cards(others)
        }
        if (list.isEmpty() && others.isEmpty() && q.trim().length >= 2 && installed && found?.first == q) item { EmptyHint("Aucun résultat", "Vérifiez l'orthographe, ou cherchez la substance (paracétamol…).") }
        item {
            Text("Source : base de données publique des médicaments (ANSM). Médifiche ne donne aucun conseil de traitement : suivez l'ordonnance et la notice.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
        }
    }
}

/** Proposer de télécharger la liste des médicaments (une fois, environ 10 Mo). */
@Composable
fun DrugBaseCard() {
    val app = LocalApp.current
    val c = Palette.colors
    val scope = rememberCoroutineScope()
    val st by app.bdpm.state.collectAsState()
    MvCard(color = c.accent.copy(alpha = 0.10f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.CloudDownload, c.accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (app.bdpm.installed) "Mettre à jour la liste des médicaments" else "Télécharger la liste des médicaments",
                    style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(if (app.bdpm.installed) "Elle se met à jour toute seule une fois par mois, en Wi-Fi. Vous pouvez aussi le faire maintenant (environ 10 Mo)."
                    else "Environ 10 Mo, pour reconnaître les noms et les boîtes. Ensuite, tout fonctionne sans Internet.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (st.running) {
            Text(st.step, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
        } else {
            PrimaryButton(if (app.bdpm.installed) "Mettre à jour la liste" else "Télécharger", { scope.launch { app.bdpm.download() } })
            if (st.error.isNotEmpty()) Text(st.error, color = c.bad, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ====================================================================== Fiche d'un médicament

@Composable
fun DrugInfoScreen(cis: String, code: BoxCode?, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val drug by load(cis, code) {
        when {
            cis.isNotEmpty() -> bdpm.byCis(cis)?.let { d -> code?.let { bdpm.byBox(it) } ?: d }
            code != null -> bdpm.byBox(code)
            else -> null
        } ?: Drug("", "", "", "", "", false)
    }
    val d = drug ?: return
    val me = app.repo.current()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (d.cis.isEmpty()) {
            MvCard {
                Text("Médicament non trouvé", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(if (app.bdpm.installed) "Ce code n'est pas dans la base française (médicament étranger, dispositif médical, complément alimentaire…)."
                    else "La liste des médicaments n'est pas encore sur le téléphone.", color = c.textSecondary)
            }
            if (!app.bdpm.installed) DrugBaseCard()
        } else MvCard {
            Text(d.name, style = MaterialTheme.typography.titleLarge, color = c.text)
            if (d.substances.isNotEmpty()) Text(d.substances.joinToString(", "), color = c.text, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(6.dp))
            listOfNotNull(
                "Forme" to d.form, "Voie" to d.routes, "Laboratoire" to d.holder,
                if (d.box.isNotBlank()) "Boîte" to d.box else null,
                "Commercialisé" to if (d.marketed) "oui" else "non",
            ).filter { it.second.isNotBlank() }.forEach { (k, v) ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(k, color = c.textSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp))
                    Text(v, color = c.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (code != null && (code.expiry != null || code.lot.isNotEmpty())) MvCard {
            Text("Lu sur la boîte", style = MaterialTheme.typography.titleMedium, color = c.text)
            code.expiry?.let { e ->
                val past = e.isBefore(LocalDate.now())
                Text("Péremption : ${Fmt.date(e)}" + if (past) " (périmé)" else "", color = if (past) c.bad else c.text, fontWeight = if (past) FontWeight.Bold else FontWeight.Normal)
            }
            if (code.lot.isNotEmpty()) Text("Lot : ${code.lot}", color = c.text)
            if (code.serial.isNotEmpty()) Text("N° de série : ${code.serial}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        if (d.cis.isNotEmpty()) OfficialCards(d.cis, d.cip13, d.shortName, me?.id, compare = true)
        if (d.cis.isNotEmpty()) MvCard(onClick = { openUrl(context, d.noticeUrl) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notice, effets indésirables, précautions", style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text("Site officiel de la base publique des médicaments", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = c.accent)
            }
        }
        if (me != null) PrimaryButton("Ajouter à mes traitements", {
            nav.replace(Route.TreatmentEdit(TreatmentDraft(treatmentFrom(DrugPick(d.takeIf { it.cis.isNotEmpty() }, code, d.shortName), me.id))))
        }, icon = Icons.Default.Medication)
        SecondaryButton("Ranger dans l'armoire à pharmacie", {
            nav.replace(Route.PharmacyEdit(PharmacyDraft(pharmacyFrom(DrugPick(d.takeIf { it.cis.isNotEmpty() }, code, d.shortName)))))
        }, icon = Icons.Default.Inventory2)
    }
}

// ====================================================================== Scanner

@Composable
fun ScanScreen(r: Route.Scan) {
    val nav = LocalNav.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    var manual by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hint by remember { mutableStateOf("Visez le petit carré noir et blanc, ou les lignes PC, SN, Lot, EXP à côté") }
    val done = remember { AtomicBoolean(false) }
    // Oublié sur cet écran, ou tout est lu : la caméra s'éteint (batterie, chauffe)
    var paused by remember { mutableStateOf(false) }
    // Lu dans les écritures : montré, jamais retenu sans que la personne ait comparé avec la boîte
    var written by remember { mutableStateOf<BoxCode?>(null) }
    val drug by load(written?.cip13) { written?.takeIf { it.cip13.isNotEmpty() }?.let { bdpm.byBox(it) } }

    LaunchedEffect(Unit) { if (!granted) perm.launch(Manifest.permission.CAMERA) }
    LifecycleResumeEffect(Unit) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        torch = false // la lampe s'éteint avec l'appareil photo quand on quitte l'appli
        onPauseOrDispose { }
    }
    val complete = written?.let { it.cip13.isNotEmpty() && it.lot.isNotEmpty() && it.expiry != null } == true
    val filming = granted && !paused && !manual && !complete
    LaunchedEffect(filming) { torch = false; if (!filming) camera = null else { delay(60_000); paused = true } }
    LaunchedEffect(granted) { if (granted) { delay(9000); if (!done.get()) hint = "Le carré ne se lit pas ? Tenez les lignes PC, Lot et EXP à l'endroit dans le cadre, bien éclairées" } }

    fun found(code: BoxCode) {
        if (done.getAndSet(true)) return
        runCatching {
            val v = context.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        r.onCode(code)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (filming) {
            CameraPreview(onCamera = { camera = it }, onWritten = { if (!done.get()) written = it }) { text ->
                Gs1.parse(text)?.takeIf { !it.isEmpty || it.expiry != null }?.let { code -> found(code) }
            }
            // Cadre de visée
            // Calque à part : « Clear » n'efface que le voile, pas l'image de la caméra
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                // Assez large pour les lignes écrites à côté du carré, et au centre : là où l'image est lue
                val s = Size(size.minDimension * 0.86f, size.minDimension * 0.62f)
                val tl = Offset((size.width - s.width) / 2, (size.height - s.height) / 2)
                drawRect(Color.Black.copy(alpha = 0.45f))
                drawRoundRect(Color.Transparent, tl, s, CornerRadius(28f), blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
                drawRoundRect(Color.White, tl, s, CornerRadius(28f), style = Stroke(5f))
            }
        } else if (granted) {
            if (paused && !manual && !complete) Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Caméra en pause pour économiser la batterie", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Reprendre", { paused = false })
            }
        } else {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("L'appareil photo sert à lire le code de la boîte. Rien n'est enregistré ni envoyé.", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                if (asked) PrimaryButton("Autoriser l'appareil photo", {
                    // Refusé deux fois : Android ne redemande plus, il faut passer par les réglages
                    if ((context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false) openAppSettings(context)
                    else perm.launch(Manifest.permission.CAMERA)
                })
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.pop() }, Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))) { Icon(Icons.Default.Close, "Fermer", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            if (camera?.cameraInfo?.hasFlashUnit() == true) IconButton({ torch = !torch; camera?.cameraControl?.enableTorch(torch) },
                Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.5f))) {
                Icon(if (torch) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn, "Lampe", tint = Color.White)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp)) {
            val w = written?.takeIf { !it.isEmpty || r.partial && (it.expiry != null || it.lot.isNotEmpty()) }
            if (w != null && !manual) {
                MvCard(color = Palette.colors.card) {
                    val c = Palette.colors
                    Text("Lu sur la boîte", style = MaterialTheme.typography.titleMedium, color = c.text)
                    drug?.let { Text(it.shortName, color = c.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
                    listOf("Code (PC)" to w.cip13.ifEmpty { w.gtin }, "Lot" to w.lot, "Péremption" to w.expiry?.let { Fmt.date(it) }.orEmpty()).forEach { (k, v) ->
                        Text("$k : ${v.ifEmpty { "pas encore lu" }}", color = if (v.isEmpty()) c.textSecondary else c.text, modifier = Modifier.padding(top = 2.dp))
                    }
                    Text("Comparez avec la boîte avant de continuer.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(vertical = 6.dp))
                    PrimaryButton("C'est bien ça", { found(w) })
                    if (complete) { Spacer(Modifier.height(8.dp)); SecondaryButton("Relire la boîte", { written = null; paused = false }) }
                }
                Spacer(Modifier.height(10.dp))
            } else Text(hint, color = Color.White, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 10.dp))
            if (manual) {
                MvCard {
                    Field(typed, { typed = it.filter(Char::isDigit) }, "Code CIP (13 ou 7 chiffres sous le code-barres)", number = true)
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton("Valider", {
                        val code = Gs1.parse(typed)
                        if (code == null || code.isEmpty) hint = "Ce code n'est pas valable : 13 chiffres commençant par 3400, ou 7 chiffres."
                        else found(code)
                    })
                }
            } else SecondaryButton("Taper le code à la main", { manual = true }, icon = Icons.Default.Keyboard, color = Color.White)
        }
    }
}

/** Aperçu caméra + lecture Datamatrix / code-barres (ZXing) et des écritures (Tesseract), sur le téléphone. */
@Composable
private fun CameraPreview(onCamera: (Camera) -> Unit, onWritten: (BoxCode) -> Unit, onText: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    // Les écritures se lisent à part : bien plus lent, cela ne doit pas retarder le carré
    val textExecutor = remember { Executors.newSingleThreadExecutor() }
    val boxReader = remember { BoxReader(context.applicationContext) }
    val votes = remember { BoxVotes() }
    val reading = remember { AtomicBoolean(false) }
    val nextText = remember { java.util.concurrent.atomic.AtomicLong(0) }
    val reader = remember { SquareReader() }
    val main = remember { ContextCompat.getMainExecutor(context) }
    DisposableEffect(Unit) { onDispose { executor.shutdown(); runCatching { textExecutor.execute { boxReader.close() } }; textExecutor.shutdown(); runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() } } }
    AndroidView(factory = { ctx ->
        val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                // Par défaut 640 × 480 : trop peu pour un petit carré ou des lettres de 2 mm
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(android.util.Size(1600, 1200), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            var last = 0L
            // Le carré d'abord : il se lit d'habitude tout de suite, les écritures attendent un peu
            nextText.set(android.os.SystemClock.elapsedRealtime() + 1500)
            analysis.setAnalyzer(executor) { img ->
                try {
                    // 5 lectures par seconde suffisent pour un code tenu devant l'appareil
                    val t = android.os.SystemClock.elapsedRealtime()
                    if (t - last < 190) return@setAnalyzer
                    last = t
                    val plane = img.planes[0]
                    val buf = plane.buffer
                    val rowStride = plane.rowStride
                    val w = img.width; val h = img.height
                    val data = ByteArray(rowStride * h)
                    buf.rewind(); buf.get(data, 0, minOf(data.size, buf.remaining()))
                    // Zone centrale (là où l'on vise), plus rapide et plus fiable
                    val result = reader.read(data, rowStride, w, h, (minOf(w, h) * 0.8).toInt())
                    if (result != null) main.execute { onText(result) }
                    else if (t > nextText.get() && reading.compareAndSet(false, true)) {
                        val turn = img.imageInfo.rotationDegrees
                        val short = minOf(w, h)
                        val cw = short * 7 / 10; val ch = short / 2
                        runCatching {
                            val g = BoxReader.upright(data, rowStride, w, h, turn, cw, ch)
                            textExecutor.execute {
                                val t0 = android.os.SystemClock.elapsedRealtime()
                                try { val seen = votes.add(boxReader.read(g, cw, ch)); main.execute { onWritten(seen) } }
                                catch (_: Exception) { } finally {
                                    // Repos deux fois plus long que la lecture : jamais plus d'un tiers du temps, même sur un téléphone lent
                                    val t1 = android.os.SystemClock.elapsedRealtime()
                                    nextText.set(t1 + maxOf(500, 2 * (t1 - t0))); reading.set(false)
                                }
                            }
                        }.onFailure { reading.set(false) }
                    }
                } finally { img.close() }
            }
            runCatching {
                provider.unbindAll()
                onCamera(provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
            }
        }, ContextCompat.getMainExecutor(ctx))
        view
    }, modifier = Modifier.fillMaxSize())
}
