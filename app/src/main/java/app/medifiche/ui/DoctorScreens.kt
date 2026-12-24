package app.medifiche.ui

import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PresentToAll
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Pli
import app.medifiche.carnet.Carnet
import app.medifiche.carnet.CarnetSend
import app.medifiche.carnet.AppInfo as CarnetApp
import app.medifiche.MainActivity
import app.medifiche.data.ConsultSummary
import app.medifiche.data.Fmt
import app.medifiche.labs.LabCompare
import app.medifiche.data.Suggestions
import app.medifiche.data.Visit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun DoctorScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) {
        val me = repo.current() ?: return@load null
        Triple(db.persons(), me, db.visits(me.id))
    }
    val (persons, me, visits) = data ?: return
    val upcoming = visits.filter { !it.done }.sortedBy { it.date ?: LocalDateTime.MAX }
    val past = visits.filter { it.done }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Médecin", if (persons.size > 1) me.name else "Préparer, envoyer, montrer") }
        item { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
        item {
            MvCard {
                Text("Un rendez-vous approche ?", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text("Notez le motif et vos questions : Médifiche y ajoute vos symptômes, mesures et traitements des dernières semaines. " +
                    "Vous pouvez envoyer la fiche au médecin avant, ou la lui montrer sur le téléphone pendant la consultation.",
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Préparer un rendez-vous", { nav.push(Route.VisitEdit(VisitDraft.new(me.id, me.doctorName))) }, icon = Icons.Default.Add)
            }
        }
        item {
            MvCard {
                RowItem("Voir ma fiche maintenant", "Sans rendez-vous : le résumé des derniers jours, à montrer ou à envoyer.", Icons.Default.PresentToAll) { nav.push(Route.QuickSheet(me.id, 30)) }
            }
        }
        if (upcoming.isNotEmpty()) {
            item { SectionTitle("À venir") }
            item { MvCard { upcoming.forEach { VisitRow(it) } } }
        }
        if (past.isNotEmpty()) {
            item { SectionTitle("Rendez-vous passés") }
            item { MvCard { past.forEach { VisitRow(it) } } }
        }
    }
}

@Composable
private fun VisitRow(v: Visit) {
    val nav = LocalNav.current
    RowItem(
        v.date?.let { Fmt.dateTime(it) } ?: "Date non fixée",
        listOf(v.doctor, v.specialty, v.reason).filter { it.isNotBlank() }.joinToString(" · "),
        if (v.done) Icons.Default.TaskAlt else Icons.Default.MedicalServices,
        onClick = { nav.push(Route.VisitView(v.id)) },
    )
}

// ====================================================================== Formulaire

@Composable
fun VisitEditScreen(d: VisitDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val persons by load { db.persons() }
    var newQ by remember { mutableStateOf("") }

    FormPage({
        PrimaryButton(if (d.id == 0L) "Préparer la fiche" else "Enregistrer", {
            if (newQ.isNotBlank()) { d.questions.add(newQ.trim()); newQ = "" }
            val id = app.repo.write { save(d.build()) }
            nav.replace(Route.VisitView(id))
        })
    }) {
        persons?.let { ps -> if (ps.size > 1) PersonChips(ps, d.personId) { d.personId = it } }
        MvCard {
            Text("Pourquoi consultez-vous ?", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("En une ou deux phrases : c'est la première chose que lira le médecin.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            Field(d.reason, { d.reason = it }, "Motif", placeholder = "Maux de tête plus fréquents depuis 3 semaines", singleLine = false, minLines = 2)
        }
        MvCard {
            Text("Mes questions", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Pour ne rien oublier une fois dans le cabinet.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            d.questions.forEachIndexed { i, q ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("${i + 1}.", color = c.textSecondary, modifier = Modifier.width(24.dp))
                    Text(q, color = c.text, modifier = Modifier.weight(1f))
                    IconButton({ d.questions.removeAt(i) }) { Icon(Icons.Default.Close, "Retirer", tint = c.textSecondary) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Field(newQ, { newQ = it }, "Ajouter une question", placeholder = "Est-ce que je peux continuer le sport ?", trailing = {
                IconButton({ if (newQ.isNotBlank()) { d.questions.add(newQ.trim()); newQ = "" } }) { Icon(Icons.Default.Add, "Ajouter", tint = c.accent) }
            })
            Text("Idées, à toucher pour les ajouter", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
            ChipFlow {
                listOf("Faut-il faire des examens ?", "Combien de temps dure le traitement ?", "Quels effets indésirables surveiller ?", "Quand revenir vous voir ?")
                    .filter { it !in d.questions }.forEach { q -> Chip(q, false, { d.questions.add(q) }) }
            }
        }
        MvCard {
            Text("Rendez-vous", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            val dt = d.date ?: LocalDateTime.now().plusDays(1).withHour(9).withMinute(0)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Jour", d.date?.toLocalDate(), { it?.let { v -> d.date = v.atTime(dt.toLocalTime()) } }, Modifier.weight(1f))
                TimeField("Heure", dt.toLocalTime(), { d.date = (d.date ?: dt).toLocalDate().atTime(it) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Field(d.doctor, { d.doctor = it }, "Médecin", placeholder = "Dr Martin")
            Text("Spécialité (facultatif)", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
            ChipFlow { Suggestions.specialties.take(8).forEach { s -> Chip(s, d.specialty == s, { d.specialty = if (d.specialty == s) "" else s }) } }
        }
        MvCard {
            Text("Période à résumer", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Les symptômes, mesures et prises notés depuis cette date.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            val today = LocalDate.now()
            ChipFlow {
                listOf(7 to "1 semaine", 14 to "2 semaines", 30 to "1 mois", 90 to "3 mois", 180 to "6 mois").forEach { (n, l) ->
                    Chip(l, d.since == today.minusDays(n - 1L), { d.since = today.minusDays(n - 1L) })
                }
            }
            Spacer(Modifier.height(8.dp))
            DateField("Depuis le", d.since, { it?.let { v -> d.since = v } }, Modifier.fillMaxWidth())
        }
    }
}

// ====================================================================== Fiche

@Composable
fun VisitScreen(id: Long, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val data by load(id) {
        val v = db.visit(id) ?: return@load null
        val p = repo.person(v.personId) ?: return@load null
        repo.summary(p, v, v.since, minOf(LocalDate.now(), v.date?.toLocalDate() ?: LocalDate.now()).let { if (it.isBefore(v.since)) v.since else it })
    }
    val s = data ?: return
    val v = s.visit!!
    var outcome by remember(v.id) { mutableStateOf(v.outcome) }
    // Compte rendu commencé puis écran quitté (ajout du traitement prescrit, retour…) : on le garde
    DisposableEffect(v.id) {
        onDispose {
            val now = app.db.visit(v.id)
            if (now != null && now.outcome != outcome.trim()) app.repo.write { save(now.copy(outcome = outcome)) }
        }
    }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text(v.date?.let { Fmt.dateTime(it) } ?: "Date non fixée", style = MaterialTheme.typography.titleLarge, color = c.text)
            Text(listOf(v.doctor, v.specialty).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Médecin non précisé" }, color = c.textSecondary)
            Text("Pour ${s.person.name}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        SheetActions(s)
        ConsultContent(s, big = false)

        MvCard {
            Text(if (v.done) "Ce qu'a dit le médecin" else "Pendant ou après la consultation", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Notez le diagnostic, les examens demandés, ce qu'il faut surveiller…", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(6.dp))
            Field(outcome, { outcome = it }, "Compte rendu", singleLine = false, minLines = 3)
            Spacer(Modifier.height(8.dp))
            PrimaryButton(if (v.done) "Enregistrer" else "Enregistrer et marquer comme fait", {
                app.repo.write { save(v.copy(outcome = outcome, done = true)) }
                nav.toast = "Rendez-vous enregistré"
            }, icon = Icons.Default.TaskAlt)
            Spacer(Modifier.height(6.dp))
            SecondaryButton("Ajouter un traitement prescrit", { startAddTreatment(nav, v.personId) }, icon = Icons.Default.Medication)
        }
        SecondaryButton("Modifier le motif, les questions…", { nav.push(Route.VisitEdit(VisitDraft(v))) }, icon = Icons.Default.Edit)
        SecondaryButton("Supprimer ce rendez-vous", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
    }
    if (confirmDelete) Confirm("Supprimer ce rendez-vous ?", "Le journal et les traitements ne sont pas touchés.", "Supprimer") { ok ->
        confirmDelete = false
        if (ok) { app.repo.write { deleteVisit(v.id) }; nav.pop() }
    }
}

@Composable
fun QuickSheetScreen(personId: Long, days: Int, padding: PaddingValues) {
    var period by rememberSaveable { mutableStateOf(days) }
    val data by load(personId, period) {
        val p = repo.person(personId) ?: return@load null
        repo.summary(p, null, LocalDate.now().minusDays(period - 1L), LocalDate.now())
    }
    val s = data ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7 to "7 jours", 14 to "14 jours", 30 to "30 jours", 90 to "3 mois").forEach { (n, l) -> Chip(l, period == n, { period = n }) }
        }
        SheetActions(s)
        ConsultContent(s, big = false)
    }
}

/** Montrer, envoyer, imprimer : les trois façons de donner la fiche au médecin. */
@Composable
private fun SheetActions(s: ConsultSummary) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var sealed by remember { mutableStateOf<Pair<android.net.Uri, String>?>(null) }
    sealed?.let { (file, link) -> SealedDialog(file, link, "Fiche de consultation – ${s.person.name}") { sealed = null } }
    fun withPdf(block: (java.io.File) -> Unit) {
        scope.launch {
            busy = true
            val f = runCatching { withContext(Dispatchers.IO) { app.pdf.consultation(s) } }
            busy = false
            f.onSuccess(block).onFailure { nav.toast = "PDF impossible : ${it.message}" }
        }
    }
    MvCard {
        PrimaryButton("Montrer au médecin", {
            nav.push(Route.ConsultMode(s.visit?.id, s.person.id, s.days))
        }, icon = Icons.Default.PresentToAll)
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Envoyer", {
            withPdf { f ->
                share(context, f, "application/pdf", s.text(), "Fiche de consultation – ${s.person.name}", s.person.doctorEmail)
            }
        }, Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Filled.Send)
        Text("« Envoyer » joint le PDF et un résumé : choisissez l'e-mail, Doctolib, la messagerie du cabinet…",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = c.accent)
    }
    FoldCard("Autres façons de la donner", "Ouvrir le PDF, copier le texte, envoi chiffré.") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Ouvrir le PDF", { withPdf { openPdf(context, it) } }, Modifier.weight(1f), icon = Icons.Default.PictureAsPdf)
            SecondaryButton("Copier le texte", { copy(context, "Fiche", s.text()); nav.toast = "Texte copié : collez-le dans un message" },
                Modifier.weight(1f), icon = Icons.Default.ContentCopy)
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Envoi chiffré (lien ou QR code)", {
            scope.launch {
                busy = true
                val r = runCatching {
                    withContext(Dispatchers.IO) {
                        val pdf = app.pdf.consultation(s)
                        val p = Pli.seal(pdf.name, pdf.readBytes())
                        val out = java.io.File(pdf.parentFile, pdf.nameWithoutExtension + ".pli").apply { writeBytes(p.bytes) }
                        uriFor(context, out) to p.link
                    }
                }
                busy = false
                r.onSuccess { sealed = it }.onFailure { nav.toast = "Chiffrement impossible : ${it.message}" }
            }
        }, icon = Icons.Default.Lock)
        CarnetSend({
            val pdf = app.pdf.consultation(s)
            Carnet.Outgoing(CarnetApp.NAME, "Fiche de consultation ${Carnet.period(s.from, s.to)}",
                s.from, s.to, pdf.name, pdf.readBytes(), Carnet.dataJson(CarnetApp.series(s)))
        }, java.io.File(context.cacheDir, "exports/carnet"), Modifier.padding(top = 8.dp))
        Text("« Envoi chiffré » : seul le médecin peut lire la fiche, avec le lien ou le QR code que vous lui donnez à part.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
    }
}

// ====================================================================== Contenu de la fiche (écran)

/** La fiche elle-même, à l'écran. [big] : gros caractères pour le mode consultation. */
@Composable
fun ConsultContent(s: ConsultSummary, big: Boolean) {
    val c = Palette.colors
    val p = s.person
    val t: TextUnit = if (big) 19.sp else 15.sp
    val small: TextUnit = if (big) 16.sp else 13.sp
    val head: TextUnit = if (big) 22.sp else 17.sp

    @Composable
    fun Block(title: String, color: Color? = null, content: @Composable () -> Unit) {
        MvCard(color = color) {
            Text(title, fontSize = head, fontWeight = FontWeight.SemiBold, color = c.text)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
    @Composable
    fun Line(text: String, color: Color = c.text, bold: Boolean = false) =
        Text(text, fontSize = t, color = color, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(vertical = 2.dp))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Block("${p.name}" + (p.age?.let { ", $it ans" } ?: "")) {
            val id = listOfNotNull(
                when (p.sex) { "F" -> "Femme"; "H" -> "Homme"; else -> null },
                p.weightKg?.let { "${Fmt.num(it, 1)} kg" }, p.heightCm?.let { "${Fmt.num(it, 0)} cm" },
                p.bloodGroup.ifBlank { null }?.let { "groupe $it" },
            )
            if (id.isNotEmpty()) Line(id.joinToString(" · "), c.textSecondary)
            Line("Du ${Fmt.date(s.from)} au ${Fmt.date(s.to)} (${s.days} jours)", c.textSecondary)
        }
        Block("Allergies", if (p.allergyList.isNotEmpty()) c.bad.copy(alpha = 0.12f) else null) {
            Line(p.allergyList.joinToString(", ").ifEmpty { "Aucune allergie notée" }, if (p.allergyList.isNotEmpty()) c.bad else c.textSecondary, bold = p.allergyList.isNotEmpty())
        }
        s.visit?.reason?.takeIf { it.isNotBlank() }?.let { r -> Block("Motif") { Line(r) } }
        val h = s.highlights()
        Block("En bref") {
            if (h.isEmpty()) Line("Rien de noté sur cette période.", c.textSecondary)
            h.forEach { Line("• $it") }
        }
        if (s.symptoms.isNotEmpty()) Block("Symptômes") {
            s.symptoms.forEach { st ->
                Text(st.name, fontSize = t, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.padding(top = 6.dp))
                Text(buildString {
                    append("${st.days} jour${if (st.days > 1) "s" else ""}, ${st.count} fois")
                    st.avg?.let { append(" · moyenne ${Fmt.num(it, 1)}/10, max ${st.max}/10") }
                    st.trend?.let { tr -> append(when { tr >= 1 -> " · en hausse"; tr <= -1 -> " · en baisse"; else -> " · stable" }) }
                }, fontSize = small, color = c.textSecondary)
                if (st.areas.isNotEmpty() || st.triggers.isNotEmpty())
                    Text((st.areas + st.triggers).joinToString(", "), fontSize = small, color = c.textSecondary)
                Spacer(Modifier.height(4.dp))
                DayBars(st.perDay, s.from, s.to, if (big) 40 else 28)
            }
        }
        if (s.measures.isNotEmpty()) Block("Mesures") {
            s.measures.forEach { m ->
                Line("${m.measure.label} : ${m.measure.format(m.last.value!!, m.last.value2)}" +
                    if (m.count > 1) " (de ${Fmt.num(m.min, m.measure.decimals)} à ${Fmt.num(m.max, m.measure.decimals)}, ${m.count} mesures)" else "")
            }
        }
        val current = s.treatments.filter { !it.treatment.archived }
        Block("Traitements en cours") {
            if (current.isEmpty()) Line("Aucun traitement noté.", c.textSecondary)
            current.forEach { a ->
                Text(a.treatment.name, fontSize = t, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.padding(top = 4.dp))
                Text(buildString {
                    append(a.treatment.scheduleText())
                    a.percent?.let { append(" · $it % des prises") }
                    if (a.asNeededCount > 0) append(" · pris ${a.asNeededCount} fois")
                }, fontSize = small, color = c.textSecondary)
            }
        }
        if (s.showLab) s.lastLab?.let { l ->
            Block("Prise de sang du ${Fmt.date(l.date)}") {
                val out = s.outOfRange()
                if (out.isEmpty()) Line("Les ${l.values.size} résultats notés sont dans les valeurs du laboratoire, ou sans valeur de référence.", c.textSecondary)
                out.forEach { v -> Line("${v.label} : ${v.text()} (réf. ${v.rangeText()})", c.warn, bold = true) }
                s.labBefore?.let { b ->
                    val r = LabCompare.compare(b, l)
                    Text("Par rapport au ${Fmt.date(b.date)} : ${headline(r)}", fontSize = small, color = c.textSecondary)
                    (r.worse + r.better).take(8).forEach { x -> Text("${x.label} : ${x.before.text()} → ${x.after.text()}", fontSize = small, color = c.text) }
                }
            }
        }
        if (p.conditionList.isNotEmpty()) Block("Antécédents") { p.conditionList.forEach { Line("• $it") } }
        s.visit?.questionList?.takeIf { it.isNotEmpty() }?.let { q -> Block("Mes questions") { q.forEachIndexed { i, it -> Line("${i + 1}. $it") } } }
        if (s.notes.isNotEmpty()) Block("Évènements notés") {
            s.notes.take(10).forEach { n ->
                val d = java.time.Instant.ofEpochMilli(n.time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                Line("${Fmt.dayShort(d)} : ${n.name}" + if (n.note.isNotBlank()) " – ${n.note}" else "")
            }
        }
        Text("Données saisies par le patient, sans valeur de diagnostic.", fontSize = 12.sp, color = c.textSecondary, modifier = Modifier.padding(4.dp))
    }
}

// ====================================================================== Mode consultation

@Composable
fun ConsultModeScreen(r: Route.ConsultMode) {
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val data by load(r) {
        val v = r.visitId?.let { db.visit(it) }
        val p = repo.person(r.personId) ?: return@load null
        if (v != null) repo.summary(p, v, v.since, maxOf(v.since, minOf(LocalDate.now(), v.date?.toLocalDate() ?: LocalDate.now())))
        else repo.summary(p, null, LocalDate.now().minusDays(r.days - 1L), LocalDate.now())
    }
    DisposableEffect(Unit) {
        (context as? MainActivity)?.keepScreenOn(true)
        onDispose { (context as? MainActivity)?.keepScreenOn(false) }
    }
    val s = data ?: return
    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Fiche de consultation", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = c.text)
                    Text("Préparée par le patient avec Médifiche", fontSize = 14.sp, color = c.textSecondary)
                }
                IconButton({ nav.pop() }, Modifier.clip(RoundedCornerShape(50)).background(c.field).size(44.dp)) { Icon(Icons.Default.Close, "Fermer", tint = c.text) }
            }
            Spacer(Modifier.height(12.dp))
            ConsultContent(s, big = true)
            Spacer(Modifier.height(16.dp))
            TextButton({ nav.pop() }, Modifier.fillMaxWidth()) { Text("Fermer", color = c.accent, fontSize = 18.sp) }
        }
    }
}
