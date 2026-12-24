package app.medifiche.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.medifiche.data.Fmt
import app.medifiche.labs.Analyte
import app.medifiche.labs.Catalog
import app.medifiche.labs.Family
import app.medifiche.labs.Lab
import app.medifiche.labs.LabCompare
import app.medifiche.labs.LabException
import app.medifiche.labs.LabInbox
import app.medifiche.labs.LabParser
import app.medifiche.labs.LabReader
import app.medifiche.rx.RxSession
import app.medifiche.labs.LabValue
import app.medifiche.labs.State
import app.medifiche.labs.Units
import app.medifiche.labs.num
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** Dossier « Documents », où le choix commence. */
private val DOCUMENTS: Uri get() = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/** Rappel présent partout où un résultat est expliqué. */
const val LAB_NOTE = "Médifiche compare avec les valeurs de référence imprimées par votre laboratoire. Ce n'est pas un diagnostic : un résultat hors de ces valeurs peut être sans gravité, " +
    "et un résultat dedans ne garantit rien. C'est votre médecin qui interprète."

@Composable
fun stateColor(s: State?): Color = when (s) { State.HIGH, State.LOW -> Palette.colors.warn; State.IN -> Palette.colors.good; null -> Palette.colors.textSecondary }

fun stateWord(s: State?) = when (s) { State.HIGH -> "au-dessus"; State.LOW -> "en dessous"; State.IN -> "dans les valeurs"; null -> "" }

/** Nom d'un dossier choisi. */
fun folderName(context: Context, uri: Uri): String = runCatching {
    val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
    context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: "Dossier choisi"

/** Prendre une photo avec l'appli du téléphone ; [onPhoto] reçoit son adresse. */
@Composable
fun rememberCamera(onPhoto: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) target?.let { onPhoto(Uri.parse(it)) } }
    fun shoot() {
        val f = File(File(context.cacheDir, "exports").apply { mkdirs() }, "photo-${System.currentTimeMillis()}.jpg")
        val u = uriFor(context, f)
        target = u.toString()
        runCatching { take.launch(u) }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) shoot() else if ((context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false) openAppSettings(context)
    }
    return { if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shoot() else perm.launch(Manifest.permission.CAMERA) }
}

// ====================================================================== Liste

@Composable
fun LabsScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val personId by app.prefs.person.collectAsState()
    val inbox by app.labs.state.collectAsState()
    var folder by remember { mutableStateOf(app.prefs.labFolderName) }
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, db.labs(me.id)) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching { folderName(context, uri).let { n -> app.labs.setFolder(uri, n); folder = n } }.onSuccess { app.labs.scan() }
            .onFailure { nav.toast = "Ce dossier ne peut pas être gardé : choisissez-en un autre." }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) nav.push(Route.LabRead(listOf(u))) }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { l -> if (l.isNotEmpty()) nav.push(Route.LabRead(l)) }
    val camera = rememberCamera { nav.push(Route.LabRead(listOf(it))) }
    // Nouveaux documents dans le dossier : regardés en ouvrant cet écran, jamais en arrière-plan
    LaunchedEffect(Unit) { if (app.labs.folderSet && inbox.found.isEmpty()) app.labs.scan() }
    val (persons, me, labs) = data ?: return
    val days = remember(labs) { LabCompare.byDay(labs) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
        if (days.isNotEmpty()) item { LabOverview(days) }
        item { SectionTitle("Ajouter une prise de sang") }
        item {
            TileRow {
                tile("Un PDF", Icons.Default.PictureAsPdf) { pickFile.launch(arrayOf("application/pdf", "image/*")) }
                tile("Photo", Icons.Default.PhotoCamera) { camera() }
                tile("Galerie", Icons.Default.PhotoLibrary) { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                tile("À la main", Icons.Default.Edit) { nav.push(Route.LabEdit(LabDraft(Lab(personId = me.id, date = nav.today)))) }
            }
        }
        item {
            MvCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, null, tint = c.accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (folder.isEmpty()) "Un dossier d'analyses" else "Dossier « $folder »", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text(if (folder.isEmpty()) "Vous rangez vos comptes rendus dans un dossier ? Médifiche les lit tous, sous-dossiers compris, sans les modifier."
                            else "Les nouveaux documents sont lus quand vous ouvrez cet écran.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (inbox.running) {
                    Text(if (inbox.total == 0) "Recherche des documents…" else "Lecture : ${inbox.done} / ${inbox.total}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    if (inbox.total > 0) LinearProgressIndicator({ inbox.done / inbox.total.toFloat() }, Modifier.fillMaxWidth(), color = c.accent, trackColor = c.field)
                    else LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
                    TextButton({ app.labs.stop() }) { Text("Arrêter", color = c.accent) }
                } else if (folder.isEmpty()) PrimaryButton("Choisir le dossier", { pickFolder.launch(DOCUMENTS) })
                else {
                    if (inbox.error.isNotEmpty()) Text(inbox.error, color = c.bad, style = MaterialTheme.typography.bodySmall)
                    else if (inbox.scannedOnce) Text(when {
                        inbox.found.isNotEmpty() -> "${inbox.found.size} document${if (inbox.found.size > 1) "s" else ""} à enregistrer ci-dessous."
                        else -> "Rien de nouveau."
                    } + if (inbox.others > 0) " ${inbox.others} sans résultat d'analyse ou déjà enregistré${if (inbox.others > 1) "s" else ""}." else "", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    ChipFlow {
                        Chip("Relire tout", false, { app.labs.scan(again = true) })
                        Chip("Changer", false, { pickFolder.launch(DOCUMENTS) })
                        Chip("Ne plus suivre", false, { app.labs.setFolder(null, ""); folder = "" })
                    }
                }
            }
        }
        if (inbox.found.isNotEmpty()) {
            val ready = inbox.found.count { it.ready }
            item { SectionTitle("Trouvés dans le dossier") }
            if (ready > 0 && !inbox.running) item {
                PrimaryButton(if (ready == 1) "Enregistrer celui qui est sûr" else "Enregistrer les $ready sûrs", {
                    val n = app.labs.importReady()
                    nav.toast = "$n prise${if (n > 1) "s" else ""} de sang enregistrée${if (n > 1) "s" else ""}"
                }, icon = Icons.Default.Add)
            }
            items(inbox.found, key = { it.file.stamp }) { f -> FoundCard(f, persons.size > 1) }
        }
        if (days.isNotEmpty()) {
            item { SectionTitle("Mes prises de sang", trailing = { Text("${days.size}", color = c.textSecondary, style = MaterialTheme.typography.labelMedium) }) }
            item {
                MvCard {
                    labs.forEach { l ->
                        val out = l.values.count { it.state == State.HIGH || it.state == State.LOW }
                        RowItem(Fmt.date(l.date), listOf(l.lab, "${l.values.size} résultat${if (l.values.size > 1) "s" else ""}", if (out > 0) "$out hors des valeurs" else "").filter { it.isNotBlank() }.joinToString(" · "),
                            Icons.Default.Bloodtype, iconTint = if (out > 0) c.warn else c.good, onClick = { nav.push(Route.LabView(l.id)) })
                    }
                }
            }
        } else if (inbox.found.isEmpty() && !inbox.running) item {
            MvCard { EmptyHint("Aucune prise de sang", "Ajoutez-en au moins deux pour voir ce qui s'améliore d'une année à l'autre.", Icons.Default.Bloodtype) }
        }
        item { Text("La lecture se fait entièrement sur ce téléphone. $LAB_NOTE", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp)) }
    }
}

@Composable
private fun FoundCard(f: LabInbox.Found, many: Boolean) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val l = f.lab
    MvCard {
        Text(f.file.name, style = MaterialTheme.typography.titleMedium, color = c.text)
        if (l == null) Text(f.error, style = MaterialTheme.typography.bodySmall, color = c.warn)
        else {
            Text(listOfNotNull(if (f.dated) Fmt.date(l.date) else "date à indiquer", (f.person?.name ?: "personne à choisir").takeIf { many || f.person == null }, l.lab.ifBlank { null }, "${l.values.size} résultats").joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            val why = listOfNotNull("lu sur une image".takeIf { f.scanned }, "${f.doubtful} valeur${if (f.doubtful > 1) "s" else ""} surprenante${if (f.doubtful > 1) "s" else ""}".takeIf { f.doubtful > 0 }, "un seul résultat trouvé".takeIf { l.values.size == 1 })
            if (why.isNotEmpty()) Text("À vérifier : ${why.joinToString(", ")}.", style = MaterialTheme.typography.bodySmall, color = c.warn)
        }
        Spacer(Modifier.height(6.dp))
        ChipFlow {
            if (l != null) Chip("Vérifier et enregistrer", true, { nav.push(Route.LabEdit(LabDraft(if (l.personId == 0L) l.copy(personId = app.repo.current()?.id ?: 0L) else l, dated = f.dated, scanned = f.scanned, sure = f.person != null, found = f))) })
            else if (f.needsPassword) Chip("Ouvrir avec le mot de passe", true, { nav.push(Route.LabRead(listOf(f.file.uri), f)) })
            Chip("Ignorer", false, { app.labs.drop(f) })
        }
    }
}

/** Le plus important en premier : la dernière prise de sang, comparée. */
@Composable
private fun LabOverview(days: List<Lab>) {
    val nav = LocalNav.current
    val c = Palette.colors
    val last = days.first()
    val year = remember(days) { LabCompare.yearBefore(days, last) }
    val before = year ?: LabCompare.previous(days, last)
    val r = remember(days) { before?.let { LabCompare.compare(it, last) } }
    MvCard {
        Text("Dernière : ${Fmt.date(last.date)}", style = MaterialTheme.typography.titleLarge, color = c.text)
        val out = last.values.filter { it.state == State.HIGH || it.state == State.LOW }
        val judged = last.values.count { it.state != null }
        Text(when {
            judged == 0 -> "Pas de valeurs de référence imprimées."
            out.isEmpty() -> "Les $judged résultats sont dans les valeurs du laboratoire."
            else -> "${out.size} résultat${if (out.size > 1) "s" else ""} sur $judged hors des valeurs du laboratoire : " + out.take(4).joinToString(", ") { it.label } + if (out.size > 4) "…" else "."
        }, color = if (out.isEmpty()) c.textSecondary else c.text, style = MaterialTheme.typography.bodyMedium)
        if (before != null && r != null) {
            Spacer(Modifier.height(10.dp))
            Text("Par rapport au ${Fmt.date(before.date)}" + if (year != null) " (il y a un an)" else "", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            CompareCounts(r)
            Spacer(Modifier.height(8.dp))
            PrimaryButton("Voir la comparaison", { nav.push(Route.LabCompared(before.date, last.date)) }, icon = Icons.AutoMirrored.Filled.CompareArrows)
        }
    }
}

@Composable
private fun CompareCounts(r: LabCompare.Result) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(r.better.size, "en mieux", c.good), Triple(r.worse.size, "à surveiller", c.warn), Triple(r.stable.size, "sans vrai changement", c.textSecondary)).forEach { (n, l, col) ->
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.12f)).padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$n", style = MaterialTheme.typography.headlineSmall, color = c.text)
                FitLabel(l, MaterialTheme.typography.labelSmall, c.textSecondary, androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

// ====================================================================== Lecture

@Composable
fun LabReadScreen(r: Route.LabRead, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<LabException?>(null) }
    var empty by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        error = null
        try {
            // Écran quitté pendant la lecture : ne rien ouvrir par-dessus un autre
            fun here() = nav.stack.lastOrNull() === r
            val read = if (r.uris.size == 1) LabReader.read(context, r.uris[0], password) else LabReader.readPages(context, r.uris)
            if (!here()) return@LaunchedEffect
            if (read.result.values.isEmpty()) { empty = true; return@LaunchedEffect }
            val people = app.repo.persons()
            val who = LabParser.whose(read.result, people, { it.name }, { it.birth })
            val lab = Lab(personId = who?.id ?: app.repo.current()?.id ?: 0L, date = read.result.date ?: LocalDate.now(), lab = read.result.lab, fileName = read.name, hash = read.hash,
                source = r.found?.file?.uri?.toString().orEmpty(), values = read.result.values)
            val known = read.hash in app.db.labHashes()
            nav.replace(Route.LabEdit(LabDraft(lab, dated = read.result.date != null, scanned = read.scanned, sure = who != null || people.size == 1, known = known, found = r.found)))
        } catch (e: CancellationException) { throw e } catch (e: LabException) { error = e }
        catch (e: OutOfMemoryError) { error = LabException("Ce document est trop lourd pour ce téléphone.") } catch (e: Exception) { error = LabException("Ce document n'a pas pu être lu.") }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val e = error
        when {
            empty -> {
                EmptyHint("Aucun résultat reconnu", "Ce document ne ressemble pas à une prise de sang, ou la photo n'est pas assez nette. Posez la feuille bien à plat, sans ombre, et cadrez-la en entier.", Icons.Default.Bloodtype)
                SecondaryButton("C'est une ordonnance", { nav.replace(Route.Rx(RxSession(r.uris))) }, icon = Icons.Default.Medication)
                PrimaryButton("Saisir à la main", { nav.replace(Route.LabEdit(LabDraft(Lab(personId = app.repo.current()?.id ?: 0L, date = nav.today)))) })
            }
            e != null -> {
                EmptyHint("Lecture impossible", e.message.orEmpty(), Icons.Default.PictureAsPdf)
                if (e.needsPassword) { Field(typed, { typed = it }, "Mot de passe du PDF"); PrimaryButton("Ouvrir", { password = typed.trim(); attempt++ }, enabled = typed.isNotBlank()) }
            }
            else -> MvCard {
                Text("Lecture du document…", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Sur ce téléphone, sans Internet. Une photo ou un scan prend quelques secondes.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
            }
        }
    }
}

// ====================================================================== Vérification et saisie

/** Brouillon d'une prise de sang (lue ou tapée). */
class LabDraft(
    l: Lab, val dated: Boolean = true, val scanned: Boolean = false, /** La personne a été trouvée dans le document. */ val sure: Boolean = true,
    /** Ce document est déjà enregistré. */ val known: Boolean = false, val found: LabInbox.Found? = null,
) : Draft {
    val id = l.id
    private val base = l
    var personId by mutableStateOf(l.personId)
    var date by mutableStateOf(l.date.takeIf { dated })
    var lab by mutableStateOf(l.lab)
    var notes by mutableStateOf(l.notes)
    val values = mutableStateListOf<LabValue>().apply { addAll(l.values) }

    fun build(today: LocalDate = LocalDate.now()) = base.copy(personId = personId, date = date ?: today, lab = lab, notes = notes, values = values.toList())
    private val initial = Triple(build(LocalDate.MIN), dated, 0)
    override val changed get() = build(LocalDate.MIN) != initial.first || id == 0L && values.isNotEmpty()
}

@Composable
fun LabEditScreen(d: LabDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val persons by load { db.persons() }
    var editing by remember { mutableStateOf<Int?>(null) }
    var picking by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<LabValue?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val nextPage = rememberCamera { uri ->
        scope.launch {
            busy = true
            runCatching { LabReader.read(context, uri) }.onSuccess { r ->
                val have = d.values.map { it.code }.toSet()
                val more = r.result.values.filter { it.code !in have }
                d.values.addAll(more); if (d.date == null) d.date = r.result.date
                nav.toast = if (more.isEmpty()) "Rien de nouveau sur cette page" else "${more.size} résultat${if (more.size > 1) "s" else ""} de plus"
            }.onFailure { nav.toast = (it as? LabException)?.message ?: "Cette photo n'a pas pu être lue" }
            busy = false
        }
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (d.known) item { MvCard(color = c.warn.copy(alpha = 0.14f)) { Text("Ce document est déjà enregistré. L'enregistrer encore créerait un doublon.", color = c.text) } }
        if (d.id == 0L && d.values.isNotEmpty()) item {
            MvCard(color = c.accent.copy(alpha = 0.10f)) {
                Text("Vérifiez avant d'enregistrer", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(if (d.scanned) "Lu sur une image : comparez chaque valeur avec la feuille, une virgule peut se perdre. Touchez une ligne pour la corriger."
                    else "Comparez avec le compte rendu. Touchez une ligne pour la corriger ou l'enlever.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        item {
            MvCard {
                persons?.let { ps -> if (ps.size > 1) {
                    Text(if (d.sure || d.id != 0L) "Pour qui ?" else "Pour qui ? (pas trouvé dans le document)", style = MaterialTheme.typography.labelLarge, color = if (d.sure) c.textSecondary else c.warn)
                    PersonChips(ps, d.personId) { d.personId = it }
                } }
                DateField("Date de la prise de sang", d.date, { it?.let { v -> d.date = v } }, Modifier.fillMaxWidth(), placeholder = "À indiquer (pas trouvée)")
                Spacer(Modifier.height(8.dp))
                Field(d.lab, { d.lab = it }, "Laboratoire (facultatif)")
            }
        }
        val doubtful = d.values.count { it.doubtful }
        if (doubtful > 0) item { Text("$doubtful valeur${if (doubtful > 1) "s" else ""} surprenante${if (doubtful > 1) "s" else ""} à vérifier ci-dessous.", color = c.warn, style = MaterialTheme.typography.bodyMedium) }
        Family.entries.forEach { fam ->
            val idx = d.values.indices.filter { (d.values[it].analyte?.family ?: Family.OTHER) == fam }
            if (idx.isNotEmpty()) {
                item(key = fam.name) { SectionTitle(fam.label) }
                item(key = "l-" + fam.name) { MvCard { idx.forEach { i -> d.values.getOrNull(i)?.let { v -> ValueRow(v, check = true) { editing = i } } } } }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Ajouter un résultat", { picking = true }, icon = Icons.Default.Add)
                if (d.scanned) SecondaryButton(if (busy) "Lecture…" else "Photographier la page suivante", { if (!busy) nextPage() }, icon = Icons.Default.PhotoCamera)
                Field(d.notes, { d.notes = it }, "Notes (à jeun, malade, nouveau traitement…)", singleLine = false)
                error?.let { Text(it, color = c.bad) }
                PrimaryButton("Enregistrer", {
                    error = when { d.date == null -> "Indiquez la date de la prise de sang."; d.date!!.isAfter(LocalDate.now()) -> "Cette date est dans le futur."; d.values.isEmpty() -> "Ajoutez au moins un résultat."; else -> null }
                    if (error != null) return@PrimaryButton
                    val id = app.repo.write { save(d.build()) }
                    d.found?.let { app.labs.drop(it) }
                    app.prefs.setPerson(d.personId)
                    nav.toast = "Prise de sang enregistrée"
                    nav.replace(Route.LabView(id))
                })
            }
        }
    }
    if (picking) AnalytePicker(d.values.map { it.code }.toSet(), { picking = false }) { v -> picking = false; adding = v }
    adding?.let { v -> ValueDialog(v, true, { adding = null }, null) { d.values.add(it); adding = null } }
    editing?.let { i -> d.values.getOrNull(i)?.let { v -> ValueDialog(v, false, { editing = null }, { d.values.removeAt(i); editing = null }) { d.values[i] = it; editing = null } } }
}

/** Une ligne de résultat : nom, valeur, valeurs de référence, position. */
@Composable
fun ValueRow(v: LabValue, check: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = Palette.colors
    val warn = check && v.doubtful
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (warn) c.bad else stateColor(v.state)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(v.label, style = MaterialTheme.typography.bodyLarge, color = c.text)
            val range = v.rangeText()
            Text(when { warn -> "Valeur surprenante : à vérifier"; range.isEmpty() -> "Pas de valeurs de référence"; else -> "Référence : $range" + if (v.state == State.HIGH || v.state == State.LOW) " · ${stateWord(v.state)}" else "" },
                style = MaterialTheme.typography.bodySmall, color = if (warn) c.bad else c.textSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Text(v.text(), style = MaterialTheme.typography.titleMedium, color = if (v.state == State.HIGH || v.state == State.LOW) c.warn else c.text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AnalytePicker(have: Set<String>, onClose: () -> Unit, onPick: (LabValue) -> Unit) {
    var q by remember { mutableStateOf("") }
    val c = Palette.colors
    val norm = Catalog.flat(q).trim()
    val list = remember(norm) { Catalog.all.filter { a -> a.code !in have && (norm.isEmpty() || Catalog.flat(a.label).contains(norm) || a.aliases.any { Catalog.flat(it).startsWith(norm) }) } }
    AlertDialog(onDismissRequest = onClose, title = { Text("Quelle analyse ?") }, confirmButton = {}, dismissButton = { TextButton(onClose) { Text("Annuler") } }, text = {
        Column {
            Field(q, { q = it }, "Chercher", placeholder = "Cholestérol, TSH…")
            LazyColumn(Modifier.heightIn(max = 340.dp).padding(top = 8.dp)) {
                items(list, key = { it.code }) { a -> Text(a.label, color = c.text, modifier = Modifier.fillMaxWidth().clickable { onPick(LabValue(code = a.code, name = a.label, value = 0.0, unit = a.unit)) }.padding(vertical = 12.dp)) }
                if (q.trim().length >= 2) item { Text("Ajouter « ${q.trim()} »", color = c.accent, modifier = Modifier.fillMaxWidth().clickable { onPick(LabValue(code = "x:$norm", name = q.trim(), value = 0.0)) }.padding(vertical = 12.dp)) }
            }
        }
    })
}

private fun plain(v: Double?): String = v?.let { java.math.BigDecimal(it).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',') }.orEmpty()

@Composable
private fun ValueDialog(v: LabValue, new: Boolean, onClose: () -> Unit, onDelete: (() -> Unit)?, onSave: (LabValue) -> Unit) {
    val c = Palette.colors
    var value by remember(v) { mutableStateOf(if (new) "" else plain(v.value)) }
    var op by remember(v) { mutableStateOf(v.op) }
    var unit by remember(v) { mutableStateOf(v.unit) }
    var low by remember(v) { mutableStateOf(plain(v.low)) }
    var high by remember(v) { mutableStateOf(plain(v.high)) }
    val a: Analyte? = v.analyte
    val n = parseNum(value)
    AlertDialog(onDismissRequest = onClose, title = { Text(v.label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(value, { value = it }, "Résultat", number = true, suffix = unit)
            ChipFlow { listOf("" to "Exact", "<" to "Inférieur à", ">" to "Supérieur à").forEach { (k, l) -> Chip(l, op == k, { op = k }) } }
            if (a != null) { if (a.units.size > 1) { Text("Unité", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); ChipFlow { a.units.keys.forEach { u -> Chip(u, unit == u, { unit = u }) } } } }
            else Field(unit, { unit = it }, "Unité")
            Text("Valeurs de référence imprimées", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(low, { low = it }, "De", Modifier.weight(1f), number = true); Field(high, { high = it }, "À", Modifier.weight(1f), number = true)
            }
            if (onDelete != null) TextButton(onDelete) { Icon(Icons.Default.Delete, null, tint = c.bad); Spacer(Modifier.width(6.dp)); Text("Enlever ce résultat", color = c.bad) }
        }
    }, confirmButton = { TextButton({ onSave(v.copy(value = n!!, op = op, unit = if (a != null) unit else Units.norm(unit), low = parseNum(low), high = parseNum(high), check = false)) }, enabled = n != null) { Text("OK") } },
        dismissButton = { TextButton(onClose) { Text("Annuler") } })
}

// ====================================================================== Une prise de sang

@Composable
fun LabScreen(id: Long, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    val data by load(id) { val l = db.labs().firstOrNull { it.id == id } ?: return@load null; l to LabCompare.byDay(db.labs(l.personId)) }
    val (l, days) = data ?: return
    val before = LabCompare.yearBefore(days, days.firstOrNull { it.date == l.date } ?: l) ?: days.firstOrNull { it.date.isBefore(l.date) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            MvCard {
                Text(Fmt.date(l.date), style = MaterialTheme.typography.titleLarge, color = c.text)
                if (l.lab.isNotBlank()) Text(l.lab, color = c.textSecondary)
                if (l.notes.isNotBlank()) Text(l.notes, color = c.text, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                if (before != null) PrimaryButton("Comparer avec le ${Fmt.date(before.date)}", { nav.push(Route.LabCompared(before.date, l.date)) }, icon = Icons.AutoMirrored.Filled.CompareArrows)
                if (l.source.isNotBlank()) TextButton({
                    val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(l.source), context.contentResolver.getType(Uri.parse(l.source)) ?: "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(i) }.onFailure { nav.toast = "Le document n'est plus dans le dossier" }
                }) { Icon(Icons.Default.PictureAsPdf, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text("Ouvrir le document", color = c.accent) }
            }
        }
        val out = l.values.filter { it.state == State.HIGH || it.state == State.LOW }
        if (out.isNotEmpty()) {
            item { SectionTitle("Hors des valeurs du laboratoire") }
            item { MvCard { out.forEach { v -> ValueRow(v) { nav.push(Route.AnalyteView(l.personId, v.code, v.label)) } } } }
        }
        Family.entries.forEach { fam ->
            val list = l.values.filter { it !in out && (it.analyte?.family ?: Family.OTHER) == fam }
            if (list.isNotEmpty()) {
                item { SectionTitle(fam.label) }
                item { MvCard { list.forEach { v -> ValueRow(v) { nav.push(Route.AnalyteView(l.personId, v.code, v.label)) } } } }
            }
        }
        item { Text("Touchez un résultat pour savoir à quoi il sert et voir son évolution. $LAB_NOTE", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp)) }
        item { SecondaryButton("Modifier", { nav.push(Route.LabEdit(LabDraft(l))) }, icon = Icons.Default.Edit) }
        item { SecondaryButton("Supprimer", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad) }
    }
    if (confirmDelete) Confirm("Supprimer cette prise de sang ?", "Le document d'origine n'est pas touché.", "Supprimer") { ok -> confirmDelete = false; if (ok) { app.repo.write { deleteLab(l.id) }; nav.pop() } }
}

// ====================================================================== Comparaison

@Composable
fun LabCompareScreen(r: Route.LabCompared, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val personId by app.prefs.person.collectAsState()
    var a by rememberSaveable { mutableStateOf(r.before) }
    var b by rememberSaveable { mutableStateOf(r.after) }
    val data by load(personId) { val me = repo.current() ?: return@load null; me to LabCompare.byDay(db.labs(me.id)) }
    val (me, days) = data ?: return
    // Toujours de la plus ancienne à la plus récente, dans quelque ordre qu'on les choisisse
    val old = days.firstOrNull { it.date == minOf(a, b) }; val new = days.firstOrNull { it.date == maxOf(a, b) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            MvCard {
                Text("Avant", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                ChipFlow { days.reversed().forEach { l -> Chip(Fmt.date(l.date), a == l.date, { a = l.date }) } }
                Spacer(Modifier.height(10.dp))
                Text("Après", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                ChipFlow { days.reversed().forEach { l -> Chip(Fmt.date(l.date), b == l.date, { b = l.date }) } }
            }
        }
        if (old == null || new == null || old === new) { item { EmptyHint("Choisissez deux dates différentes", "") }; return@LazyColumn }
        val res = LabCompare.compare(old, new)
        item {
            MvCard {
                Text("Du ${Fmt.date(old.date)} au ${Fmt.date(new.date)}", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(headline(res), color = c.text, modifier = Modifier.padding(top = 4.dp))
                CompareCounts(res)
            }
        }
        fun section(title: String, rows: List<LabCompare.Row>) {
            if (rows.isEmpty()) return
            item { SectionTitle(title) }
            item { MvCard { rows.forEach { CompareRow(it) { nav.push(Route.AnalyteView(me.id, it.code, it.label)) } } } }
        }
        section("À surveiller", res.worse)
        section("En mieux", res.better)
        section("Toujours en dehors", res.stable.filter { it.verdict == LabCompare.Verdict.SAME_OUT })
        section("Dans les valeurs, les deux fois", res.stable.filter { it.verdict == LabCompare.Verdict.SAME_IN })
        section("Sans valeurs de référence", res.stable.filter { it.verdict == LabCompare.Verdict.UNKNOWN })
        if (res.onlyAfter.isNotEmpty() || res.onlyBefore.isNotEmpty()) item {
            MvCard {
                if (res.onlyAfter.isNotEmpty()) Text("Seulement le ${Fmt.date(new.date)} : " + res.onlyAfter.joinToString(", ") { it.label }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                if (res.onlyBefore.isNotEmpty()) Text("Seulement le ${Fmt.date(old.date)} : " + res.onlyBefore.joinToString(", ") { it.label }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
        item {
            Text("« En mieux » veut dire plus près des valeurs de référence du laboratoire. Une valeur change toujours un peu d'une prise à l'autre : un petit écart n'est compté que s'il fait passer la limite. " +
                "Les unités différentes sont converties. $LAB_NOTE", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
        }
    }
}

fun headline(r: LabCompare.Result): String {
    if (r.rows.isEmpty()) return "Aucune analyse en commun entre ces deux prises de sang."
    fun n(k: Int, one: String, many: String) = if (k == 1) "1 $one" else "$k $many"
    return when {
        r.better.isEmpty() && r.worse.isEmpty() -> "Pas de vrai changement sur ${n(r.rows.size, "analyse comparée", "analyses comparées")}."
        r.worse.isEmpty() -> "Plutôt mieux : ${n(r.better.size, "résultat se rapproche", "résultats se rapprochent")} des valeurs de référence, aucun ne s'en éloigne."
        r.better.isEmpty() -> "${n(r.worse.size, "résultat s'éloigne", "résultats s'éloignent")} des valeurs de référence : à montrer à votre médecin."
        else -> "Mitigé : ${n(r.better.size, "résultat se rapproche", "résultats se rapprochent")} des valeurs de référence, ${n(r.worse.size, "autre s'en éloigne", "autres s'en éloignent")}."
    }
}

@Composable
private fun CompareRow(r: LabCompare.Row, onClick: () -> Unit) {
    val c = Palette.colors
    val col = when { r.verdict.better -> c.good; r.verdict.worse -> c.warn; else -> c.textSecondary }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp)) {
        Text(r.label, style = MaterialTheme.typography.bodyLarge, color = c.text, fontWeight = FontWeight.Medium)
        val dec = r.after.analyte?.decimals ?: 2
        // Dans la même unité ; celle du laboratoire si elle n'a pas changé
        val same = r.before.unit == r.after.unit
        fun t(v: LabValue, common: Double) = (if (v.op.isEmpty()) "" else v.op + " ") + if (same) num(v.value) else Fmt.num(common, dec)
        Text("${t(r.before, r.a.value)}  →  ${t(r.after, r.b.value)} ${if (same) r.after.unit else r.b.unit}" + (r.percent?.let { p -> "   (${if (p > 0) "+" else if (p < 0) "−" else ""}${Math.round(kotlin.math.abs(p))} %)" } ?: ""),
            style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(r.verdict.label + when {
            !r.small || r.verdict == LabCompare.Verdict.SAME_OUT -> ""
            r.verdict == LabCompare.Verdict.BACK_IN || r.verdict == LabCompare.Verdict.OUT -> ", mais l'écart est petit"
            else -> ", écart habituel d'une prise à l'autre"
        }, style = MaterialTheme.typography.bodySmall, color = col)
    }
}

// ====================================================================== Une analyse dans le temps

@Composable
fun AnalyteScreen(r: Route.AnalyteView, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val data by load(r) { val labs = db.labs(r.personId); Triple(LabCompare.history(labs, r.code), labs, db.changes(r.personId)) }
    val (hist, labs, changes) = data ?: return
    val a = Catalog[r.code]
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val last = hist.lastOrNull()
        if (last != null) MvCard {
            val v = last.first.values.first { it.code == r.code }
            Text(v.text(), style = MaterialTheme.typography.displaySmall, color = c.text)
            Text("Le ${Fmt.date(last.first.date)}" + v.rangeText().let { if (it.isEmpty()) "" else " · référence : $it" }, color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
            if (v.state != null) Text(stateWord(v.state).replaceFirstChar { it.uppercase() } + if (v.state == State.IN) " de référence" else " des valeurs de référence", color = stateColor(v.state), style = MaterialTheme.typography.labelLarge)
            if (hist.size > 1) {
                Spacer(Modifier.height(12.dp))
                TimeChart(hist.map { (l, cm) -> ChartPoint(l.date, cm.value, l.values.first { it.code == r.code }.state.let { it == State.HIGH || it == State.LOW }) }, r.name, last.second.unit, last.second.low, last.second.high, marks = marksOf(changes))
            }
        }
        if (a != null) MvCard {
            Text("À quoi ça sert", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(a.about, color = c.text, style = MaterialTheme.typography.bodyMedium)
            if (a.high.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text("Souvent plus haut avec", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); Text(a.high, color = c.text, style = MaterialTheme.typography.bodyMedium) }
            if (a.low.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text("Souvent plus bas avec", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); Text(a.low, color = c.text, style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(8.dp))
            Text("D'une prise de sang à l'autre, un écart de ${a.usual} % environ est habituel. Ces causes sont générales : elles ne disent pas laquelle est la vôtre.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (hist.isNotEmpty()) MvCard {
            Text("Toutes les valeurs", style = MaterialTheme.typography.titleMedium, color = c.text)
            hist.reversed().forEach { (l, _) ->
                val v = l.values.first { it.code == r.code }
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(stateColor(v.state))); Spacer(Modifier.width(10.dp))
                    Text(Fmt.date(l.date), color = c.text, modifier = Modifier.weight(1f)); Text(v.text(), color = c.text, fontWeight = FontWeight.Medium)
                }
            }
            val skipped = labs.count { l -> l.values.any { it.code == r.code } } - labs.filter { l -> l.values.any { it.code == r.code } }.groupBy { it.date }.size
            if (skipped > 0) Text("Deux documents du même jour sont réunis.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        AskButton(r.personId, last?.let { (l, _) -> "Mon résultat « ${r.name} » (${l.values.first { it.code == r.code }.text()}, le ${Fmt.date(l.date)}) : qu'en pensez-vous ?" } ?: "À quoi sert l'analyse « ${r.name} » pour moi ?")
        Text(LAB_NOTE, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
    }
}

/** « Demander à mon médecin » : ajoute la question au prochain rendez-vous. */
@Composable
fun AskButton(personId: Long, question: String, label: String = "Demander à mon médecin") {
    val app = LocalApp.current
    val nav = LocalNav.current
    SecondaryButton(label, { app.repo.ask(personId, question); nav.toast = "Question ajoutée au prochain rendez-vous (onglet Médecin)" }, icon = Icons.AutoMirrored.Filled.HelpOutline)
}
