package app.medifiche.ui

import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Sick
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.medifiche.data.Alert
import app.medifiche.data.DoseSlot
import app.medifiche.data.EntryKind
import app.medifiche.data.Fmt
import app.medifiche.data.Intake
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Person
import app.medifiche.data.Treatment
import app.medifiche.data.Visit
import app.medifiche.reminders.Reminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private data class HomeData(
    val persons: List<Person>,
    val slots: List<DoseSlot>,
    val asNeeded: List<Pair<Treatment, List<Intake>>>,
    val alerts: List<Alert>,
    val nextVisit: Visit?,
    /** A-t-on déjà un traitement en cours ? (sinon, l'écran aide à démarrer) */
    val treated: Boolean,
)

@Composable
fun HomeScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val today = nav.today
    // Suit « aujourd'hui » (même à minuit) tant qu'un autre jour n'est pas choisi
    var chosen by rememberSaveable(today) { mutableStateOf<LocalDate?>(null) }
    val day = chosen ?: today
    fun go(d: LocalDate) { chosen = d.takeIf { it != today } }
    val data by load(day, nav.now.hour) {
        val persons = db.persons()
        HomeData(
            persons, repo.slots(day, null),
            db.treatments(withArchived = false).filter { it.asNeeded && it.activeOn(day) }.let { list ->
                val taken = repo.asNeededTaken(day, null)
                list.map { t -> t to taken.filter { it.treatmentId == t.id } }
            },
            if (day == today) repo.alerts().filter { !it.key.startsWith("rdv:") } else emptyList(),
            db.visits().filter { !it.done && it.date != null && !it.date.isBefore(LocalDateTime.now().minusHours(2)) }.minByOrNull { it.date!! },
            db.treatments(withArchived = false).isNotEmpty(),
        )
    }
    var answered by remember { mutableIntStateOf(0) }
    val notifAsked = remember(nav.now, answered) { Reminders.canNotify(context) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        answered++
        // Refusée pour de bon : Android ne redemande plus, il faut passer par les réglages
        if (!ok && (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false) openAppSettings(context)
    }
    val lastNeeded = remember { HashMap<Long, Long>() }
    var slotMenu by remember { mutableStateOf<DoseSlot?>(null) }
    val d = data ?: return
    val many = d.persons.size > 1
    val me = app.repo.current()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ScreenTitle(if (day == today) "Aujourd'hui" else Fmt.dayLong(day), if (day == today) Fmt.dayLong(day) else Fmt.ago(day)) {
                IconButton({ go(day.minusDays(1)) }) { Icon(Icons.Default.ChevronLeft, "Jour précédent", tint = c.textSecondary) }
                IconButton({ go(day.plusDays(1)) }, enabled = day.isBefore(today.plusDays(7))) { Icon(Icons.Default.ChevronRight, "Jour suivant", tint = c.textSecondary) }
                IconButton({ nav.push(Route.Settings) }) { Icon(Icons.Default.Settings, "Réglages", tint = c.text) }
            }
        }

        // Demandé seulement quand il y a quelque chose à rappeler
        if (!notifAsked && Build.VERSION.SDK_INT >= 33 && (d.treated || d.nextVisit != null)) item {
            MvCard(color = c.accent.copy(alpha = 0.12f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NotificationsActive, null, tint = c.accent)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Autoriser les rappels", style = MaterialTheme.typography.titleMedium, color = c.text)
                        Text("Pour être prévenu à l'heure de chaque prise, quand une boîte se termine ou qu'un médicament se périme.",
                            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton("Autoriser", { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) })
            }
        }

        // ---- Actions rapides
        item {
            val pid = me?.id ?: 0L
            TileRow {
                tile("Noter un symptôme", Icons.Default.Sick) { nav.push(Route.EntryEdit(EntryDraft.new(pid, EntryKind.SYMPTOM))) }
                tile("Noter une mesure", Icons.Default.MonitorHeart) { nav.push(Route.EntryEdit(EntryDraft.new(pid, EntryKind.MEASURE))) }
                tile("Préparer un rendez-vous", Icons.Default.MedicalServices) {
                    nav.push(Route.VisitEdit(VisitDraft.new(pid, me?.doctorName.orEmpty())))
                }
                tile("Scanner une boîte", Icons.Default.QrCodeScanner) {
                    nav.push(Route.Scan { code -> nav.replace(Route.DrugInfo("", code)) })
                }
            }
        }

        // ---- Prises du jour
        item {
            SectionTitle("Prises prévues", trailing = {
                if (d.slots.isNotEmpty()) {
                    val done = d.slots.count { it.intake != null }
                    Text("$done / ${d.slots.size}", style = MaterialTheme.typography.labelMedium, color = if (done == d.slots.size) c.good else c.textSecondary)
                }
            })
        }
        if (d.slots.isEmpty()) item {
            MvCard {
                if (d.treated) EmptyHint(if (day == today) "Rien à prendre aujourd'hui" else "Rien à prendre ce jour-là", "Aucun de vos traitements ne prévoit de prise à heure fixe.", Icons.Default.TaskAlt)
                else {
                    EmptyHint("Aucun traitement pour l'instant", "Ajoutez vos médicaments : Médifiche vous rappelle chaque prise et vous prévient avant la fin de la boîte.", Icons.Default.Medication)
                    PrimaryButton("Ajouter un traitement", { nav.tab = Tab.MEDS; startAddTreatment(nav, me?.id ?: 0L) }, icon = Icons.Default.Add)
                }
            }
        } else {
            val groups = d.slots.groupBy { it.at.toLocalTime() }
            groups.forEach { (time, list) ->
                item {
                    MvCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Schedule, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(Fmt.time(time), style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                            if (list.size > 1 && list.any { it.intake == null }) TextButton({
                                val todo = list.filter { it.intake == null }
                                app.repo.write { todo.forEach { record(it.asIntake(IntakeStatus.TAKEN)) } }
                                todo.forEach { Reminders.dismiss(context, it.treatment.id, it.plannedMs) }
                            }) { Text("Tout pris", color = c.accent) }
                        }
                        list.forEach { s -> SlotRow(s, s.lateAt(nav.now), if (many) d.persons.firstOrNull { it.id == s.treatment.personId } else null, onMenu = { slotMenu = s }) {
                            if (s.intake == null) record(app, s, IntakeStatus.TAKEN, context) else slotMenu = s
                        } }
                    }
                }
            }
        }

        if (d.asNeeded.isNotEmpty()) {
            item { SectionTitle("Si besoin") }
            item {
                MvCard {
                    d.asNeeded.forEach { (t, taken) ->
                        val p = if (many) d.persons.firstOrNull { it.id == t.personId } else null
                        val count = taken.size
                        val over = t.maxPerDay > 0 && count >= t.maxPerDay
                        RowItem(
                            t.name + (p?.let { " · ${it.name}" } ?: ""),
                            buildString {
                                append(if (count == 0) (if (day == today) "Pas pris aujourd'hui" else "Rien de noté ce jour-là") else "Pris $count fois (dernière à ${Fmt.time(java.time.Instant.ofEpochMilli(taken.maxOf { it.time }).atZone(ZoneId.systemDefault()).toLocalTime())})")
                                if (t.maxPerDay > 0) append(" · maximum ${t.maxPerDay} par jour")
                            },
                            Icons.Default.Medication, if (over) c.bad else null,
                            trailing = {
                                TextButton({
                                    // Double appui : une seule prise
                                    val at = android.os.SystemClock.uptimeMillis()
                                    if (at - (lastNeeded.put(t.id, at) ?: 0L) < 1500) return@TextButton
                                    app.repo.write { record(Intake(treatmentId = t.id, personId = t.personId, planned = 0, time = nowOn(day), status = IntakeStatus.TAKEN, qty = t.doses.firstOrNull()?.qty ?: 1.0)) }
                                    nav.toast = "${t.name} : prise notée" + if (t.maxPerDay in 1..count) ". Attention : plus que le maximum indiqué (${t.maxPerDay} par jour)" else ""
                                }) { Text("J'en prends", color = c.accent) }
                            },
                            onClick = { nav.push(Route.TreatmentView(t.id)) },
                        )
                    }
                }
            }
        }

        // ---- Alertes
        if (d.alerts.isNotEmpty()) {
            item { SectionTitle("À surveiller") }
            item { MvCard { d.alerts.forEach { AlertRow(it) } } }
        }

        d.nextVisit?.let { v ->
            item {
                val p = d.persons.firstOrNull { it.id == v.personId }
                MvCard(onClick = { nav.push(Route.VisitView(v.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MedicalServices, null, tint = c.accent)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Prochain rendez-vous" + if (many && p != null) " · ${p.name}" else "", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                            Text(v.date?.let { Fmt.dateTime(it) } ?: "", style = MaterialTheme.typography.titleMedium, color = c.text)
                            Text(listOf(v.doctor, v.specialty).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { v.reason }, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                        Text("Fiche", color = c.accent, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        item { SectionTitle("Raccourcis") }
        item {
            TileRow {
                tile("Analyses de sang", Icons.Default.Bloodtype) { nav.push(Route.Labs) }
                tile("Armoire à pharmacie", Icons.Default.Inventory2) { nav.push(Route.Pharmacy) }
                tile("Fiche d'urgence", Icons.Default.WarningAmber, tint = c.bad) { nav.push(Route.Emergency) }
                tile("Vaccins", Icons.Default.Vaccines) { nav.push(Route.Vaccines) }
            }
        }
    }

    slotMenu?.let { s -> SlotDialog(s, day) { slotMenu = null } }
}

/** Heure de la prise notée : maintenant, ou midi si l'on note pour un autre jour. */
private fun nowOn(day: LocalDate): Long =
    if (day == LocalDate.now()) System.currentTimeMillis() else day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun DoseSlot.asIntake(status: IntakeStatus, time: Long = System.currentTimeMillis()) =
    Intake(treatmentId = treatment.id, personId = treatment.personId, planned = noteAs, time = time, status = status, qty = dose.qty)

fun record(app: app.medifiche.MedificheApp, s: DoseSlot, status: IntakeStatus, context: android.content.Context, time: Long = System.currentTimeMillis()) {
    app.repo.write { record(s.asIntake(status, time)) }
    Reminders.dismiss(context, s.treatment.id, s.plannedMs)
}

@Composable
private fun SlotRow(s: DoseSlot, late: Boolean, person: Person?, onMenu: () -> Unit, onCheck: () -> Unit) {
    val c = Palette.colors
    val taken = s.intake?.status == IntakeStatus.TAKEN
    val skipped = s.intake?.status == IntakeStatus.SKIPPED
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onMenu).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (person != null) { Avatar(person, 28); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f)) {
            Text(s.treatment.name, style = MaterialTheme.typography.bodyLarge, color = if (skipped) c.textSecondary else c.text,
                textDecoration = if (skipped) TextDecoration.LineThrough else null, fontWeight = FontWeight.Medium)
            val sub = when {
                taken -> "Pris à ${Fmt.time(java.time.Instant.ofEpochMilli(s.intake!!.time).atZone(ZoneId.systemDefault()).toLocalTime())}"
                skipped -> "Sauté"
                late -> "${Fmt.units(s.dose.qty, s.treatment.unit)} · pas encore noté"
                else -> Fmt.units(s.dose.qty, s.treatment.unit)
            }
            Text(if (taken || skipped) "${Fmt.units(s.dose.qty, s.treatment.unit)} · $sub" else sub, style = MaterialTheme.typography.bodySmall,
                color = if (late) c.warn else c.textSecondary)
        }
        if (skipped) Icon(Icons.Default.Block, "Sauté", tint = c.textSecondary, modifier = Modifier.padding(8.dp))
        else CheckCircle(taken, c.good, onCheck)
    }
}

@Composable
private fun SlotDialog(s: DoseSlot, day: LocalDate, onClose: () -> Unit) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val context = LocalContext.current
    var pickTime by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(s.at.toLocalTime()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.treatment.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${Fmt.units(s.dose.qty, s.treatment.unit)} prévu à ${Fmt.time(s.at.toLocalTime())}")
                if (pickTime) TimeField("Pris à", time, { time = it })
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (s.intake != null) TextButton({
                    app.repo.write { undoIntake(s.intake.id) }; onClose()
                }) { Icon(Icons.AutoMirrored.Filled.Undo, null); Spacer(Modifier.width(6.dp)); Text("Annuler ce qui est noté") }
                if (s.intake?.status != IntakeStatus.TAKEN) {
                    if (!pickTime) TextButton({ record(app, s, IntakeStatus.TAKEN, context); onClose() }) { Text("Pris maintenant") }
                    TextButton({
                        if (!pickTime) pickTime = true
                        else { record(app, s, IntakeStatus.TAKEN, context, day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()); onClose() }
                    }) { Text(if (pickTime) "Enregistrer l'heure" else "Pris à une autre heure") }
                }
                if (s.intake == null) TextButton({ record(app, s, IntakeStatus.SKIPPED, context); onClose() }) { Text("Sauter cette prise") }
                TextButton({ onClose(); nav.push(Route.TreatmentView(s.treatment.id)) }) { Text("Voir le traitement") }
            }
        },
        dismissButton = { TextButton(onClose) { Text("Fermer") } },
    )
}

@Composable
fun AlertRow(a: Alert) {
    val c = Palette.colors
    val nav = LocalNav.current
    val app = LocalApp.current
    val tint = when (a.level) { Alert.Level.URGENT -> c.bad; Alert.Level.WARN -> c.warn; Alert.Level.INFO -> c.accent }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
            when (val t = a.target) {
                is Alert.Target.Treatment -> nav.push(Route.TreatmentView(t.id))
                Alert.Target.Pharmacy -> nav.push(Route.Pharmacy)
                is Alert.Target.Vaccines -> { app.prefs.setPerson(t.personId); nav.push(Route.Vaccines) }
                is Alert.Target.Prevention -> { app.prefs.setPerson(t.personId); nav.push(Route.PreventionView) }
                is Alert.Target.Visit -> nav.push(Route.VisitView(t.id))
            }
        }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.title, style = MaterialTheme.typography.bodyLarge, color = c.text, fontWeight = FontWeight.Medium)
            Text(a.text, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }
}
