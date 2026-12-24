package app.medifiche.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.medifiche.data.DayMode
import app.medifiche.data.Document
import app.medifiche.data.Documents
import app.medifiche.data.Dose
import app.medifiche.data.Fmt
import app.medifiche.labs.LabException
import app.medifiche.rx.Posology
import app.medifiche.rx.RxDrugs
import app.medifiche.rx.RxEntry
import app.medifiche.rx.RxFill
import app.medifiche.rx.RxParser
import app.medifiche.rx.RxReader
import app.medifiche.rx.RxSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.LocalTime
import java.util.UUID

/** Lire une ordonnance : photo ou PDF, puis vérification médicament par médicament. Rien n'est ajouté sans validation. */
@Composable
fun RxScreen(r: Route.Rx, padding: PaddingValues) {
    val s = r.session
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when { s == null -> RxStart(); s.read == null -> RxReading(r, s); else -> RxList(s, s.read!!) }
    }
}

@Composable
private fun RxStart() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val base by app.bdpm.state.collectAsState()
    val ready = base.let { app.bdpm.installed }
    fun open(l: List<Uri>) { if (l.isNotEmpty()) nav.replace(Route.Rx(RxSession(l))) }
    val camera = rememberCamera { open(listOf(it)) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(RxReader.MAX_PAGES)) { open(it) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) open(listOf(u)) }
    MvCard {
        Text("Pour une ordonnance imprimée", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(4.dp))
        Text("Médifiche lit les médicaments et les doses, puis vous les montre un par un à côté de la photo. Vous vérifiez, vous corrigez, vous validez : rien n'est ajouté sans vous.", style = MaterialTheme.typography.bodyMedium, color = c.text)
        Spacer(Modifier.height(6.dp))
        Text("L'écriture à la main n'est pas lue. Tout se passe sur ce téléphone, sans Internet.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
    if (!ready) {
        Text("Il faut d'abord la liste officielle des médicaments, pour vérifier chaque nom et chaque dosage :", style = MaterialTheme.typography.bodyMedium, color = c.text)
        DrugBaseCard()
        return
    }
    PrimaryButton("Photographier l'ordonnance", camera, icon = Icons.Default.PhotoCamera)
    SecondaryButton("Choisir des photos", { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, icon = Icons.Default.PhotoLibrary)
    SecondaryButton("Ouvrir un PDF", { file.launch(arrayOf("application/pdf", "image/*")) }, icon = Icons.Default.PictureAsPdf)
    Text("Feuille bien à plat, en entier dans la photo, sans ombre ni reflet.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
}

@Composable
private fun RxReading(r: Route.Rx, s: RxSession) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<LabException?>(null) }
    var needBase by remember { mutableStateOf(false) }
    val base by app.bdpm.state.collectAsState()
    LaunchedEffect(attempt, base.running) {
        error = null
        needBase = !app.bdpm.installed
        if (needBase || base.running) return@LaunchedEffect
        try {
            val drugs = withContext(Dispatchers.Default) { RxDrugs(app.bdpm.everything()) }
            val read = RxReader.read(context, s.uris, drugs, password)
            val people = withContext(Dispatchers.IO) { app.repo.persons() }
            // La date de naissance écrite désigne une seule personne suivie : c'est pour elle
            val who = read.result.birth?.let { b -> people.filter { it.birth == b }.singleOrNull() }
            s.personId = who?.id ?: withContext(Dispatchers.IO) { app.repo.current()?.id } ?: 0L
            if (nav.stack.any { it === r }) s.read = read
        } catch (e: CancellationException) { throw e } catch (e: LabException) { error = e }
        catch (e: OutOfMemoryError) { error = LabException("Cette photo est trop lourde pour ce téléphone.") } catch (e: Exception) { android.util.Log.w("Medifiche", "ordonnance : ${e.javaClass.simpleName}"); error = LabException("Cette ordonnance n'a pas pu être lue.") }
    }
    val e = error
    when {
        needBase -> { Text("Il faut d'abord la liste officielle des médicaments, pour vérifier chaque nom et chaque dosage :", style = MaterialTheme.typography.bodyMedium, color = c.text); DrugBaseCard() }
        e != null -> {
            EmptyHint("Lecture impossible", e.message.orEmpty(), Icons.Default.PictureAsPdf)
            if (e.needsPassword) { Field(typed, { typed = it }, "Mot de passe du PDF"); PrimaryButton("Ouvrir", { password = typed.trim(); attempt++ }, enabled = typed.isNotBlank()) }
        }
        else -> MvCard {
            Text("Lecture de l'ordonnance…", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Chaque ligne est lue deux fois, sur ce téléphone.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
        }
    }
}

@Composable
private fun Warn(text: String, strong: Boolean = false) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Icon(Icons.Default.Warning, null, tint = if (strong) c.bad else c.warn, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.text, fontWeight = if (strong) FontWeight.SemiBold else null)
    }
}

@Composable
private fun Piece(b: Bitmap?) {
    if (b != null) Image(remember(b) { b.asImageBitmap() }, "Ce qui est écrit sur l'ordonnance", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.FillWidth)
}

@Composable
private fun RxList(s: RxSession, read: RxReader.Read) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = read.result
    val persons by load { db.persons() }
    val people = persons ?: return
    val me = people.firstOrNull { it.id == s.personId } ?: return

    if (people.size > 1) { Text("Pour qui est cette ordonnance ?", style = MaterialTheme.typography.titleMedium, color = c.text); PersonChips(people, s.personId) { if (s.added.isEmpty()) s.personId = it else nav.toast = "Des médicaments sont déjà ajoutés pour ${me.name}" } }
    if (r.birth != null && me.birth != null && r.birth != me.birth) MvCard { Warn("La date de naissance écrite (${Fmt.date(r.birth)}) n'est pas celle de ${me.name}. Est-ce la bonne personne ?", strong = true) }
    if (r.date != null && r.date.isBefore(nav.today.minusMonths(3))) MvCard { Warn("Cette ordonnance date du ${Fmt.date(r.date)}. Est-elle toujours valable ?") }

    if (r.items.isEmpty()) EmptyHint("Aucun médicament reconnu", "La photo n'est peut-être pas assez nette, ou l'ordonnance est écrite à la main. Vous pouvez reprendre la photo ou ajouter le traitement vous-même.", Icons.Default.DocumentScanner)
    else MvCard {
        Text(if (r.items.size == 1) "1 médicament trouvé" else "${r.items.size} médicaments trouvés", style = MaterialTheme.typography.titleLarge, color = c.text)
        Text("Comptez-les sur l'ordonnance : une ligne peut avoir été oubliée. Ouvrez ensuite chacun d'eux pour le vérifier.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
    }

    r.items.forEachIndexed { i, item ->
        val e = remember(item) { RxEntry(s, i) }
        val image = remember(item) { e.image() }
        val done = i in s.added; val skip = i in s.ignored
        MvCard {
            Piece(image)
            if (image == null) Text(item.text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            Text(if (item.match.sure) item.match.picks[0].name else "Médicament à choisir", style = MaterialTheme.typography.titleMedium, color = if (item.match.sure) c.text else c.warn)
            val p = item.posology
            val sum = if (item.match.sure && p.understood && RxFill.unit(p.unit, item.match.picks[0].unit).second) plain(RxFill.draft(s, i, nav.today).build()) else null
            // Une fois ajouté, la dose a pu être corrigée : celle qui a été lue n'est plus montrée
            if (!done) Text(sum ?: "Dose à vérifier", style = MaterialTheme.typography.bodyMedium, color = if (sum != null) c.text else c.warn)
            if (item.extraDoubts.isNotEmpty()) item.extraDoubts.forEach { Warn(it, strong = true) }
            Spacer(Modifier.height(8.dp))
            when {
                done -> Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.CheckCircle, null, tint = c.good); Spacer(Modifier.width(8.dp)); Text("Ajouté aux traitements", color = c.good, style = MaterialTheme.typography.labelLarge) }
                skip -> { Text("Laissé de côté", color = c.textSecondary, style = MaterialTheme.typography.labelLarge); LinkButton("Le reprendre") { s.ignored -= i } }
                else -> { PrimaryButton("Vérifier", { nav.push(Route.TreatmentEdit(RxFill.draft(s, i, nav.today))) }); LinkButton("Ne pas l'ajouter") { s.ignored += i } }
            }
        }
    }

    if (r.leftover.isNotEmpty()) MvCard {
        Text("Lignes pas comprises", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Un médicament ou une consigne peut s'y trouver.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        r.leftover.forEach { Text("• " + it.text.replace('\t', ' '), style = MaterialTheme.typography.bodyMedium, color = c.text) }
    }
    SecondaryButton("Ajouter un médicament oublié", { startAddTreatment(nav, s.personId) })

    if (read.pages.isNotEmpty()) FoldCard("Voir l'ordonnance entière", "Pour comparer") { read.pages.forEach { Piece(it); Spacer(Modifier.height(8.dp)) } }
    if (read.pages.isNotEmpty() && !s.photoKept) SecondaryButton("Garder l'ordonnance dans le dossier", {
        s.photoKept = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching {
                read.pages.forEachIndexed { n, b ->
                    val name = UUID.randomUUID().toString() + ".jpg"
                    Documents.write(context, name, ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray())
                    app.repo.write { save(Document(personId = s.personId, name = "Ordonnance" + if (read.pages.size > 1) " (${n + 1})" else "", date = r.date ?: nav.today, file = name)) }
                }
            }.isSuccess }
            if (!ok) s.photoKept = false
            nav.toast = if (ok) "Ordonnance gardée dans le dossier" else "L'ordonnance n'a pas pu être gardée"
        }
    })
    if (r.items.isNotEmpty() && s.left == 0) PrimaryButton("Terminé", { nav.pop() })
}

/** En tête du formulaire : la photo, ce qui a été lu, ce qui est douteux, le choix du médicament et la case à cocher. */
@Composable
fun RxHeader(d: TreatmentDraft, e: RxEntry) {
    val nav = LocalNav.current
    val c = Palette.colors
    val i = e.item
    val image = remember(e) { e.image() }
    val mine by load(d.personId) { db.treatments(d.personId) }
    MvCard {
        Text("Sur l'ordonnance", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(6.dp))
        Piece(image)
        Spacer(Modifier.height(6.dp))
        Text("Lu : ${i.text.replace("\n", " · ")}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        i.extraDoubts.forEach { Warn(it, strong = true) }
        // Un choix fait par la personne règle les doutes sur le nom
        (if (d.name.isBlank() || i.match.sure) i.match.doubts else emptyList()).forEach { Warn(it) }
        i.posology.doubts.forEach { Warn(it) }
        e.warning?.let { Warn(it, strong = true) }
        if (d.name.isNotBlank()) mine?.let { l -> RxFill.already(l, d.cis, d.name, d.substances, nav.today) }?.forEach { t ->
            Warn("Déjà dans les traitements en cours : ${t.name} (${t.scheduleText()}). Ne le prenez pas en double : modifiez plutôt l'ancien.", strong = true)
        }
    }
    if (!i.match.sure && i.match.picks.isNotEmpty()) MvCard {
        Text("Lequel est écrit ?", style = MaterialTheme.typography.titleMedium, color = c.text)
        i.match.picks.forEach { k ->
            val on = d.name == k.name && d.cis == k.drug?.cis.orEmpty()
            RowItem(k.name, k.detail, if (on) Icons.Default.CheckCircle else null, onClick = { RxFill.apply(d, k) })
        }
        Text("S'il n'y est pas, cherchez-le avec la loupe ci-dessous.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

private fun plain(t: app.medifiche.data.Treatment) = (if (t.asNeeded) "${Fmt.units(t.doses[0].qty, t.unit)} par prise. " else "") + t.scheduleText() + (t.end?.let { ", jusqu'au ${Fmt.date(it)}" } ?: ", sans date de fin")

/** Tout en bas du formulaire, une fois tout rempli : ce qui sera enregistré, face à la photo. */
@Composable
fun RxCompare(d: TreatmentDraft, e: RxEntry) {
    val c = Palette.colors
    val image = remember(e) { e.image() }
    if (d.name.isBlank() || d.doses.isEmpty()) return
    val t = d.build()
    MvCard(color = c.accent.copy(alpha = 0.10f)) {
        Text("Comparez une dernière fois", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(6.dp))
        if (image != null) Piece(image) else Text(e.item.text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        Text(t.name, style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(plain(t), style = MaterialTheme.typography.bodyMedium, color = c.text)
        if (t.dayMode == DayMode.DAILY && !t.asNeeded && RxParser.weekly(t.name + " " + t.substances)) Warn("Attention, « tous les jours » : " + RxParser.WEEKLY_WARNING, strong = true)
        SwitchRow("C'est bien ce qui est écrit", "Nom, dosage, quantité, moments, durée", e.compared == t) { on -> e.compared = if (on) t else null }
    }
}

/** Dose pas lue avec certitude : quantité et nombre de prises sont demandés, sans valeur proposée. */
@Composable
fun RxAskDose(d: TreatmentDraft) {
    val c = Palette.colors
    var qty by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var days by remember { mutableIntStateOf(-1) }
    val v = when (qty.trim()) { "1/2", "½" -> 0.5; "1/4", "¼" -> 0.25; "3/4", "¾" -> 0.75; else -> parseNum(qty) }?.takeIf { it > 0 && it <= 1000 }
    Text("La dose n'a pas été lue avec certitude. Recopiez-la depuis l'ordonnance.", style = MaterialTheme.typography.bodyMedium, color = c.warn)
    Field(qty, { qty = it; error = false }, "Quantité par prise", placeholder = "1, 2, 1/2…", error = error, modifier = Modifier.padding(vertical = 8.dp))
    if (d.asNeeded) SecondaryButton("Valider cette quantité", { if (v == null) error = true else d.doses += Dose(LocalTime.of(8, 0), v) })
    else {
        // Aucun rythme supposé : « tous les jours » par défaut serait dangereux pour un médicament hebdomadaire
        Text("Quels jours ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        ChipFlow { listOf("Tous les jours", "Une fois par semaine", "Autre rythme").forEachIndexed { i, l -> Chip(l, days == i, { days = i; error = false }) } }
        Spacer(Modifier.height(10.dp))
        Text(if (days == 1) "Combien de prises ce jour-là ?" else "Combien de fois par jour ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        ChipFlow { (1..4).forEach { n -> Chip("$n fois", false, {
            if (v == null || days < 0) error = true else {
                when (days) { 0 -> d.dayMode = DayMode.DAILY; 1 -> { d.dayMode = DayMode.EVERY_N; d.everyN = "7" }; else -> { d.dayMode = DayMode.WEEKDAYS; d.weekdays = 0 } }
                d.doses.addAll(Posology.times(n).map { Dose(it, v) })
            }
        }) } }
        Text("Vous réglerez ensuite les heures, et les jours si besoin.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
    }
    if (error) Text(if (v == null) "Indiquez d'abord la quantité (un nombre, ou 1/2)." else "Choisissez d'abord les jours.", style = MaterialTheme.typography.bodySmall, color = c.bad)
}
