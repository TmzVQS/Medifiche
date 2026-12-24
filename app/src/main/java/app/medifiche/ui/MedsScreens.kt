package app.medifiche.ui

import androidx.compose.material.icons.filled.Close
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.medifiche.data.DayMode
import app.medifiche.data.Effect
import app.medifiche.data.Dose
import app.medifiche.data.Drug
import app.medifiche.data.Fmt
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Suggestions
import app.medifiche.data.Treatment
import app.medifiche.reminders.Reminders
import app.medifiche.rx.RxFill
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Ajouter un traitement : on cherche d'abord le médicament (scan ou nom), puis on règle la posologie. */
fun startAddTreatment(nav: Nav, personId: Long) {
    nav.push(Route.FindDrug(PickFor.TREATMENT) { pick -> nav.replace(Route.TreatmentEdit(TreatmentDraft(treatmentFrom(pick, personId)))) })
}

fun treatmentFrom(pick: DrugPick, personId: Long): Treatment {
    val d = pick.drug
    val units = d?.unitsPerBox
    return Treatment(
        personId = personId,
        name = d?.shortName ?: pick.name,
        cis = d?.cis.orEmpty(),
        cip13 = d?.cip13?.ifEmpty { null } ?: pick.code?.cip13.orEmpty(),
        substances = d?.substances?.joinToString(", ") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }.orEmpty(),
        form = d?.form.orEmpty(),
        unit = d?.let { Drug.unitFor(it.form) } ?: "comprimé",
        stock = units?.toDouble(),
        perBox = units ?: 0,
    )
}

@Composable
fun MedsScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) {
        val me = repo.current()
        Triple(db.persons(), me, me?.let { db.treatments(it.id) } ?: emptyList())
    }
    val (persons, me, list) = data ?: return
    if (me == null) return
    val today = LocalDate.now()
    val current = list.filter { !it.archived && !it.asNeeded && (it.end == null || !it.end.isBefore(today)) }
    val asNeeded = list.filter { !it.archived && it.asNeeded && (it.end == null || !it.end.isBefore(today)) }
    val past = list.filter { it.archived || (it.end != null && it.end.isBefore(today)) }
    var showPast by rememberSaveable { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Traitements", if (persons.size > 1) me.name else null) }
        item { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
        item { PrimaryButton("Ajouter un traitement", { startAddTreatment(nav, me.id) }, icon = Icons.Default.Add) }
        item {
            TileRow {
                tile("Lire une ordonnance", Icons.Default.DocumentScanner) { nav.push(Route.Rx(null)) }
                tile("Scanner une boîte", Icons.Default.QrCodeScanner) {
                    nav.push(Route.Scan { code ->
                        val drug = app.bdpm.byBox(code)
                        nav.replace(Route.TreatmentEdit(TreatmentDraft(treatmentFrom(DrugPick(drug, code, drug?.shortName.orEmpty()), me.id))))
                        if (drug == null) nav.toast = if (app.bdpm.installed) "Boîte inconnue : tapez le nom du médicament" else "Téléchargez la liste des médicaments pour reconnaître les boîtes"
                    })
                }
                tile("Armoire à pharmacie", Icons.Default.Inventory2) { nav.push(Route.Pharmacy) }
                tile("Préparer un voyage", Icons.Default.Luggage) { nav.push(Route.Travel) }
            }
        }
        if (list.isEmpty()) item {
            MvCard { EmptyHint("Aucun traitement", "Cherchez votre médicament par son nom, ou scannez le petit code carré imprimé sur la boîte. Vous choisissez ensuite les heures de prise.", Icons.Default.Medication) }
        }
        if (current.isNotEmpty()) {
            item { SectionTitle("En cours") }
            item { MvCard { current.forEach { TreatmentRow(it) } } }
        }
        if (asNeeded.isNotEmpty()) {
            item { SectionTitle("Si besoin") }
            item { MvCard { asNeeded.forEach { TreatmentRow(it) } } }
        }
        if (past.isNotEmpty()) {
            item { SectionTitle("Terminés (${past.size})", trailing = { TextButton({ showPast = !showPast }) { Text(if (showPast) "Masquer" else "Afficher", color = c.accent) } }) }
            if (showPast) item { MvCard { past.forEach { TreatmentRow(it) } } }
        }
    }
}

@Composable
private fun TreatmentRow(t: Treatment) {
    val c = Palette.colors
    val nav = LocalNav.current
    val left = t.daysLeft
    RowItem(
        t.name,
        buildString {
            append(t.scheduleText())
            if (left != null) append("\nStock : ${Fmt.units(t.stock!!, t.unit)}, environ $left jour${if (left > 1) "s" else ""}")
            else if (t.stock != null) append("\nStock : ${Fmt.units(t.stock, t.unit)}")
        },
        Icons.Default.Medication,
        iconTint = when { left != null && left <= 2 -> c.bad; left != null && left <= t.alertDays -> c.warn; t.archived -> c.textSecondary; else -> null },
        onClick = { nav.push(Route.TreatmentView(t.id)) },
    )
}

// ====================================================================== Détail

@Composable
fun TreatmentScreen(id: Long, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val data by load(id) {
        val t = db.treatment(id) ?: return@load null
        val zone = ZoneId.systemDefault()
        val from = LocalDate.now().minusDays(29)
        val s = repo.summary(repo.person(t.personId) ?: return@load null, null, from, LocalDate.now())
        val hist = db.intakesOf(id, from.atStartOfDay(zone).toInstant().toEpochMilli(), System.currentTimeMillis() + 86_400_000)
        Triple(t, s.treatments.firstOrNull { it.treatment.id == id }, hist)
    }
    val (t, adh, hist) = data ?: return
    var stockPrompt by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Long?>(null) }
    var stopping by remember { mutableStateOf(false) }
    val drug by load(t.cis) { if (t.cis.isNotEmpty()) bdpm.byCis(t.cis) else null }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text(t.name, style = MaterialTheme.typography.headlineSmall, color = c.text)
            if (t.substances.isNotBlank()) Text(t.substances, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            if (t.form.isNotBlank()) Text(t.form, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            Text(t.scheduleText(), style = MaterialTheme.typography.bodyLarge, color = c.text)
            Text("Depuis le ${Fmt.date(t.start)}" + (t.end?.let { " jusqu'au ${Fmt.date(it)}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            if (t.reason.isNotBlank()) Text("Pour : ${t.reason}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            if (t.prescriber.isNotBlank()) Text("Prescrit par ${t.prescriber}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            t.prescriptionEnd?.let { Text("Ordonnance valable jusqu'au ${Fmt.date(it)}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
            if (t.notes.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(t.notes, style = MaterialTheme.typography.bodyMedium, color = c.text) }
            if (t.archived) Text("Traitement arrêté", color = c.warn, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Modifier", { nav.push(Route.TreatmentEdit(TreatmentDraft(t))) }, icon = Icons.Default.Edit)
        }

        FollowCards(t)
        OfficialCards(t.cis, t.cip13, t.name, t.personId)

        // ---- Stock
        MvCard {
            Text("Stock", style = MaterialTheme.typography.titleMedium, color = c.text)
            if (t.stock == null) {
                Text("Non suivi. Indiquez combien il en reste pour être prévenu avant la fin de la boîte.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                LinkButton("Indiquer le stock") { stockPrompt = true }
            } else {
                val left = t.daysLeft
                Text(Fmt.units(t.stock, t.unit) + (left?.let { " · environ $it jour${if (it > 1) "s" else ""}" } ?: ""),
                    style = MaterialTheme.typography.bodyLarge, color = if (left != null && left <= t.alertDays) c.warn else c.text)
                if (left != null) Text("Fin estimée : ${Fmt.date(LocalDate.now().plusDays(left.toLong()))}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    if (t.perBox > 0) Chip("1 boîte (${t.perBox})", false, {
                        app.repo.write { setStock(t.id, (t.stock) + t.perBox) }; nav.toast = "Boîte ajoutée au stock"
                    }, icon = Icons.Default.Add)
                    Chip("Corriger", false, { stockPrompt = true }, icon = Icons.Default.Edit)
                }
            }
        }

        // ---- Suivi des prises
        if (adh != null && (adh.planned > 0 || adh.asNeededCount > 0)) MvCard {
            Text("30 derniers jours", style = MaterialTheme.typography.titleMedium, color = c.text)
            if (t.asNeeded || adh.asNeededCount > 0) Text("Pris ${adh.asNeededCount} fois, ${adh.asNeededDays} jour${if (adh.asNeededDays > 1) "s" else ""} sur 30" +
                if (adh.asNeededUnits > 0) " (${Fmt.units(adh.asNeededUnits, t.unit)})" else "", color = c.text)
            adh.percent?.let { pct ->
                Text("$pct % des prises prévues ont été prises", color = if (pct >= 90) c.good else if (pct >= 70) c.warn else c.bad)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator({ pct / 100f }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = c.good, trackColor = c.field)
                Text("${adh.taken} prises · ${adh.skipped} sautées · ${adh.missed} non notées", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }

        // ---- Historique
        if (hist.isNotEmpty()) MvCard {
            Text("Dernières prises notées", style = MaterialTheme.typography.titleMedium, color = c.text)
            hist.sortedByDescending { it.time }.take(15).forEach { i ->
                val at = Instant.ofEpochMilli(i.time).atZone(ZoneId.systemDefault()).toLocalDateTime()
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (i.status == IntakeStatus.TAKEN) c.good else c.textSecondary))
                    Spacer(Modifier.width(10.dp))
                    Text(Fmt.dateTime(at), style = MaterialTheme.typography.bodyMedium, color = c.text, modifier = Modifier.weight(1f))
                    Text(if (i.status == IntakeStatus.TAKEN) Fmt.units(i.qty, t.unit) else "sautée", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    IconButton({ removing = i.id }) { Icon(Icons.Default.Close, "Retirer cette prise", tint = c.textSecondary, modifier = Modifier.size(18.dp)) }
                }
            }
        }

        DocumentsCard(t.personId, t.id)

        // ---- Notice
        if (t.cis.isNotEmpty()) MvCard(onClick = { openUrl(context, Drug.notice(t.cis)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notice et informations officielles", style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text("Base de données publique des médicaments (ANSM)" + (drug?.holder?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = c.accent)
            }
        }

        SecondaryButton(if (t.archived) "Reprendre ce traitement" else "Arrêter ce traitement", {
            if (t.archived) { app.repo.write { saveTracked(t.copy(archived = false, end = null)) }; nav.toast = "Traitement repris" } else stopping = true
        }, icon = if (t.archived) Icons.Default.Unarchive else Icons.Default.Archive)
        SecondaryButton("Supprimer", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
    }

    removing?.let { gone ->
        Confirm("Retirer cette prise ?", "Elle sera effacée de l'historique et le stock sera corrigé.", "Retirer") { ok -> removing = null; if (ok) app.repo.write { undoIntake(gone) } }
    }
    if (stopping) TextPrompt("Arrêter ${t.name} ?", "", hint = "Pourquoi ? (facultatif) Certains traitements ne s'arrêtent pas d'un coup : demandez à votre médecin.") { why ->
        stopping = false
        if (why != null) {
            app.repo.write { saveTracked(t.copy(archived = true, end = minOf(t.end ?: nav.today, nav.today)), why.trim()) }
            nav.toast = "Traitement arrêté : il reste dans l'historique"
        }
    }
    if (stockPrompt) TextPrompt("Combien en reste-t-il ?", t.stock?.let { Fmt.num(it, 2) } ?: "", number = true,
        hint = "En ${if (t.unit.length <= 2) t.unit else t.unit + "s"} (par exemple 28).") { v ->
        stockPrompt = false
        if (v != null) app.repo.write { setStock(t.id, parseNum(v)) }
    }
    if (confirmDelete) Confirm("Supprimer ${t.name} ?", "Le traitement et l'historique de ses prises seront effacés. Pour garder l'historique (utile au médecin), choisissez plutôt « Arrêter ».",
        "Supprimer") { ok ->
        confirmDelete = false
        if (ok) { app.repo.write { deleteTreatment(t.id) }; nav.pop() }
    }
}

// ====================================================================== Formulaire

@Composable
fun TreatmentEditScreen(d: TreatmentDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    var advanced by rememberSaveable { mutableStateOf(d.id != 0L && (d.prescriber.isNotBlank() || d.prescriptionEnd != null || d.reason.isNotBlank())) }
    var units by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    if (error != null) error = d.problem()

    FormPage({
        error?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodyMedium) }
        PrimaryButton(if (d.id == 0L) "Ajouter le traitement" else "Enregistrer", {
            error = d.problem()
            if (error != null) return@PrimaryButton
            val t = d.build()
            val id = app.repo.write { saveTracked(t, d.changeNote.trim()) }
            d.rx?.let { rx -> if (rx.index !in rx.session.added) rx.session.added += rx.index; nav.toast = "${t.name} ajouté"; nav.pop(); return@PrimaryButton }
            nav.toast = if (d.id == 0L) "${t.name} ajouté" else "Enregistré"
            nav.replace(Route.TreatmentView(id))
        })
    }) {
        d.rx?.let { RxHeader(d, it) }
        MvCard {
            Field(d.name, { d.name = it }, "Nom du médicament", error = error != null && d.name.isBlank(), trailing = {
                IconButton({ nav.push(Route.FindDrug(PickFor.TREATMENT) { pick ->
                    nav.pop()
                    val t = treatmentFrom(pick, d.personId)
                    if (d.rx != null) { RxFill.fill(d, t.name, t.cis, t.substances, t.form, if (pick.drug == null) "unité" else t.unit); d.cip13 = t.cip13 } else {
                    d.name = t.name; d.cis = t.cis; d.cip13 = t.cip13; d.substances = t.substances; d.form = t.form; d.unit = t.unit
                    if (t.perBox > 0) { d.perBox = t.perBox.toString(); if (d.stock.isBlank()) d.stock = t.perBox.toString() }
                    }
                }) }) { Icon(Icons.Default.Search, "Chercher dans la base", tint = c.accent) }
            })
            if (d.substances.isNotBlank()) Text(d.substances, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
        }

        MvCard {
            Text("Quand ?", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            ChipFlow {
                Chip("À heures fixes", !d.asNeeded, { d.asNeeded = false })
                Chip("Si besoin", d.asNeeded, { d.asNeeded = true })
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Compté en : ${d.unit}", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.weight(1f))
                TextButton({ units = !units }) { Text(if (units) "Fermer" else "Changer", color = c.accent) }
            }
            if (units) ChipFlow { (listOf(d.unit).filter { it !in Suggestions.units && it.isNotBlank() } + Suggestions.units).forEach { u -> Chip(u, d.unit == u, { d.unit = u; units = false }) } }
            Spacer(Modifier.height(8.dp))
            if (d.rx != null && d.doses.isEmpty()) RxAskDose(d)
            else if (!d.asNeeded) {
                d.doses.forEachIndexed { i, dose ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        TimeField("Prise ${i + 1}", dose.time, { d.doses[i] = dose.copy(time = it) }, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        QtyStepper(dose.qty) { d.doses[i] = dose.copy(qty = it) }
                        IconButton({ if (d.doses.size > 1) d.doses.removeAt(i) }, enabled = d.doses.size > 1) {
                            Icon(Icons.Default.Delete, "Retirer", tint = if (d.doses.size > 1) c.textSecondary else c.separator)
                        }
                    }
                }
                TextButton({
                    d.doses.add(Dose(d.freeTime(), d.doses.lastOrNull()?.qty ?: 1.0))
                }) { Icon(Icons.Default.Add, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text("Ajouter une prise dans la journée", color = c.accent) }
                Spacer(Modifier.height(8.dp))
                Text("Quels jours ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                Spacer(Modifier.height(6.dp))
                ChipFlow {
                    Chip("Tous les jours", d.dayMode == DayMode.DAILY, { d.dayMode = DayMode.DAILY })
                    Chip("Certains jours", d.dayMode == DayMode.WEEKDAYS, { d.dayMode = DayMode.WEEKDAYS })
                    Chip("Un jour sur 2, 3…", d.dayMode == DayMode.EVERY_N, { d.dayMode = DayMode.EVERY_N })
                }
                if (d.dayMode == DayMode.WEEKDAYS) {
                    Spacer(Modifier.height(8.dp))
                    ChipFlow {
                        listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim").forEachIndexed { i, n ->
                            val on = d.weekdays and (1 shl i) != 0
                            Chip(n, on, { d.weekdays = d.weekdays xor (1 shl i) })
                        }
                    }
                }
                if (d.dayMode == DayMode.EVERY_N) Field(d.everyN, { d.everyN = it.filter(Char::isDigit) }, "Tous les", number = true, suffix = "jours", modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(4.dp))
                SwitchRow("Me le rappeler", "Une notification à chaque prise", d.remind) { d.remind = it }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quantité par prise", style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
                    QtyStepper(d.doses.firstOrNull()?.qty ?: 1.0) { q -> if (d.doses.isEmpty()) d.doses.add(Dose(LocalTime.of(8, 0), q)) else d.doses[0] = d.doses[0].copy(qty = q) }
                }
                Field(d.maxPerDay, { d.maxPerDay = it.filter(Char::isDigit) }, "Maximum par jour (si le médecin l'a indiqué)", number = true, modifier = Modifier.padding(top = 8.dp))
            }
        }

        MvCard {
            Text("Durée", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Début", d.start, { it?.let { v ->
                    // Durée lue sur l'ordonnance : commencer plus tard décale aussi la fin
                    val p = d.rx?.item?.posology
                    fun endFrom(s: LocalDate) = p?.days?.let { n -> s.plusDays(n - 1L) } ?: p?.months?.let { n -> s.plusMonths(n.toLong()).minusDays(1) }
                    if (d.end != null && d.end == endFrom(d.start)) d.end = endFrom(v)
                    d.start = v
                } }, Modifier.weight(1f))
                DateField("Fin", d.end, { d.end = it }, Modifier.weight(1f), clearable = true, placeholder = "Sans fin")
            }
            Spacer(Modifier.height(6.dp))
            ChipFlow {
                listOf(5, 7, 10, 14, 30).forEach { n -> Chip("$n jours", d.end == d.start.plusDays(n - 1L), { d.end = d.start.plusDays(n - 1L) }) }
            }
        }

        MvCard {
            Text("Stock", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Facultatif : pour être prévenu avant la fin de la boîte.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(d.stock, { d.stock = it }, "Il en reste", number = true, modifier = Modifier.weight(1f))
                Field(d.perBox, { d.perBox = it.filter(Char::isDigit) }, "Par boîte", number = true, modifier = Modifier.weight(1f))
            }
            if (!d.asNeeded) Field(d.alertDays, { d.alertDays = it.filter(Char::isDigit) }, "Prévenir quand il reste moins de", number = true, suffix = "jours",
                modifier = Modifier.padding(top = 6.dp))
        }

        MvCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ordonnance et notes", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                TextButton({ advanced = !advanced }) { Text(if (advanced) "Masquer" else "Afficher", color = c.accent) }
            }
            if (advanced) {
                Field(d.reason, { d.reason = it }, "Pour quoi ?", placeholder = "Par exemple : tension, migraine…")
                Field(d.prescriber, { d.prescriber = it }, "Prescrit par", modifier = Modifier.padding(top = 6.dp))
                DateField("Ordonnance valable jusqu'au", d.prescriptionEnd, { d.prescriptionEnd = it }, Modifier.fillMaxWidth().padding(top = 6.dp), clearable = true,
                    placeholder = "Pour un rappel de renouvellement")
                Field(d.notes, { d.notes = it }, "Notes", placeholder = "Pendant le repas, à jeun, éviter le soleil…", singleLine = false, minLines = 2, modifier = Modifier.padding(top = 6.dp))
            }
        }

        if (d.id != 0L && Effect.diff(d.original, d.build(), nav.today) != null) MvCard(color = c.accent.copy(alpha = 0.10f)) {
            Text("La posologie change", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Ce changement sera daté dans l'historique, pour comparer avant et après.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Field(d.changeNote, { d.changeNote = it }, "Pourquoi ? (facultatif)", placeholder = "Décision du médecin, effet insuffisant…", modifier = Modifier.padding(top = 6.dp))
        }
        d.rx?.let { RxCompare(d, it) }
    }
    LaunchedEffect(Unit) { if (d.doses.isEmpty() && d.rx == null) d.doses.add(Dose(LocalTime.of(8, 0))) }
}

/** − 1 + (pas d'un demi). */
@Composable
fun QtyStepper(value: Double, onChange: (Double) -> Unit) {
    val c = Palette.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(c.field)) {
        IconButton({ onChange((value - if (value <= 1.0) 0.25 else 0.5).coerceAtLeast(0.25)) }) { Icon(Icons.Default.Remove, "Moins", tint = c.text) }
        Text(Fmt.qty(value), style = MaterialTheme.typography.titleMedium, color = c.text, fontWeight = FontWeight.SemiBold)
        IconButton({ onChange(if (value < 1.0) value + 0.25 else value + 0.5) }) { Icon(Icons.Default.Add, "Plus", tint = c.text) }
    }
}
