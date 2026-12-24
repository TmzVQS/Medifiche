package app.medifiche.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Fmt
import app.medifiche.data.Follow
import app.medifiche.data.Guide
import app.medifiche.data.GuideStats
import app.medifiche.data.Measure
import app.medifiche.data.PrevDone
import app.medifiche.data.Prevention
import app.medifiche.data.Vaccine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

fun guideIcon(g: Guide) = when (g) {
    Guide.BP -> Icons.Default.MonitorHeart; Guide.MIGRAINE -> Icons.Default.Psychology; Guide.ASTHMA -> Icons.Default.Air
    Guide.DIABETES -> Icons.Default.WaterDrop; Guide.PAIN -> Icons.Default.Healing; Guide.CYCLE -> Icons.Default.Event
}

@Composable
fun GuidesScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, db.entries(me.id, System.currentTimeMillis() - 31L * 86_400_000)) }
    val (persons, me, entries) = data ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonChips(persons, me.id) { app.prefs.setPerson(it) }
        MvCard {
            Guide.entries.filter { it != Guide.CYCLE || me.sex != "H" }.forEach { g ->
                val n = GuideStats.mine(g, entries).size
                RowItem(g.label, g.sub + if (n > 0) "\n$n noté${if (n > 1) "s" else ""} en 30 jours" else "", guideIcon(g), onClick = { nav.push(Route.GuideView(g)) })
            }
        }
        Text("Quelques questions adaptées, et un résumé par mois à montrer au médecin. Tout s'ajoute au journal habituel.", style = MaterialTheme.typography.bodySmall, color = Palette.colors.textSecondary)
    }
}

@Composable
fun GuideScreen(g: Guide, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val personId by app.prefs.person.collectAsState()
    var month by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val data by load(personId, g) { val me = repo.current() ?: return@load null; Triple(me, db.entries(me.id), db.follows(me.id).filter { it.kind == g.key }) to (db.changes(me.id) to repo.neededDays(me.id)) }
    val (d, more) = data ?: return
    val (changes, needed) = more
    val (me, all, follows) = d
    val mine = remember(all) { GuideStats.mine(g, all) }
    val ym = YearMonth.parse(month)
    fun day(e: Entry) = Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault()).toLocalDate()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard(color = c.accent.copy(alpha = 0.10f)) { Text(g.tip, color = c.text, style = MaterialTheme.typography.bodyMedium) }
        if (g == Guide.BP) BpSection(me.id, all, follows)
        else PrimaryButton(when (g) { Guide.MIGRAINE -> "Noter une crise"; Guide.ASTHMA -> "Noter une gêne"; Guide.DIABETES -> "Noter une glycémie"; Guide.CYCLE -> "Noter un jour de règles"; else -> "Noter une douleur" },
            { nav.push(Route.GuideEntry(GuideDraft(g, me.id))) }, icon = Icons.Default.Add)

        if (g == Guide.CYCLE && mine.isNotEmpty()) {
            val cy = remember(mine) { GuideStats.cycles(all) }
            MvCard {
                Text("Mes cycles", style = MaterialTheme.typography.titleMedium, color = c.text)
                cy.average?.let { Text("Durée moyenne : ${Fmt.num(it, 0)} jours (de ${cy.lengths.min()} à ${cy.lengths.max()})", color = c.text) }
                cy.next?.let { Text("Prochaines règles : vers le ${Fmt.date(it)}, à quelques jours près", color = c.text) }
                if (cy.average == null) Text("La durée moyenne s'affichera après deux périodes de règles notées.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                cy.starts.reversed().take(6).forEach { Text("Début le ${Fmt.date(it)}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall) }
            }
        }

        MvCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ym.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE)).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                IconButton({ month = ym.minusMonths(1).toString() }) { Icon(Icons.Default.ChevronLeft, "Mois précédent", tint = c.textSecondary) }
                IconButton({ month = ym.plusMonths(1).toString() }, enabled = ym < YearMonth.now()) { Icon(Icons.Default.ChevronRight, "Mois suivant", tint = if (ym < YearMonth.now()) c.textSecondary else c.separator) }
            }
            val rows = GuideStats.month(g, all, ym, needed = needed)
            if (rows.isEmpty()) Text("Rien de noté ce mois-ci.", color = c.textSecondary)
            rows.forEach { (k, v) -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(k, color = c.textSecondary, modifier = Modifier.weight(1f)); Spacer(Modifier.width(8.dp)); Text(v, color = c.text, style = MaterialTheme.typography.titleSmall) } }
            val inMonth = mine.filter { YearMonth.from(day(it)) == ym }
            if (inMonth.isNotEmpty() && g != Guide.BP && g != Guide.DIABETES) {
                Spacer(Modifier.height(8.dp))
                DayBars(inMonth.groupBy { day(it) }.mapValues { (_, l) -> l.maxOf { it.intensity ?: 1 }.coerceAtLeast(1) }, ym.atDay(1), ym.atEndOfMonth())
            }
        }
        if ((g == Guide.BP || g == Guide.DIABETES) && mine.size > 1) MvCard {
            Text("Évolution", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            // Moyenne du jour, sur un an au plus
            val by = mine.filter { day(it).isAfter(nav.today.minusYears(1)) }.groupBy { day(it) }
            TimeChart(by.map { (dd, l) -> ChartPoint(dd, l.map { it.value!! }.average().let { Math.round(it * 100) / 100.0 }) }, g.label, if (g == Guide.BP) "mmHg" else "g/L",
                second = if (g == Guide.BP) by.mapNotNull { (dd, l) -> l.mapNotNull { it.value2 }.takeIf { it.isNotEmpty() }?.average()?.let { ChartPoint(dd, Math.round(it).toDouble()) } } else emptyList(), marks = marksOf(changes))
        }
        if (mine.isNotEmpty()) SecondaryButton("Résumé en PDF", {
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { app.pdf.guide(me, g, all, follows, needed) } }.onSuccess { openPdf(context, it) }.onFailure { nav.toast = "PDF impossible : ${it.message}" }
            }
        }, icon = Icons.Default.PictureAsPdf)
        if (mine.isNotEmpty()) MvCard {
            Text("Derniers notés", style = MaterialTheme.typography.titleMedium, color = c.text)
            mine.sortedByDescending { it.time }.take(12).forEach { e ->
                Text(Fmt.dayShort(day(e)), style = MaterialTheme.typography.labelSmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
                EntryRow(e) { nav.push(Route.EntryEdit(EntryDraft(e))) }
            }
        }
    }
}

/** Repère utilisé en France pour la moyenne d'une automesure à la maison (HAS). */
const val BP_HOME_SYS = 135
const val BP_HOME_DIA = 85

@Composable
private fun BpSection(personId: Long, all: List<Entry>, follows: List<Follow>) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val today = nav.today
    val active = follows.firstOrNull { it.end == null && !it.start.plusDays(GuideStats.BP_DAYS - 1L).isBefore(today) }
    var confirm by remember { mutableStateOf<Follow?>(null) }
    fun start(d: LocalDate) { app.repo.write { save(Follow(personId = personId, kind = Guide.BP.key, start = d)) }; nav.toast = if (app.prefs.followAlerts) "Relevé prêt : un rappel matin et soir" else "Relevé prêt" }
    if (active != null) {
        val r = GuideStats.bp(all, active.start)
        MvCard {
            Text("Relevé en cours : ${r.done} mesure${if (r.done > 1) "s" else ""} sur 18", style = MaterialTheme.typography.titleMedium, color = c.text)
            r.slots.forEach { s ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (s.readings.size >= 3) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null, tint = if (s.readings.size >= 3) c.good else c.textSecondary)
                    Spacer(Modifier.width(10.dp))
                    Text("${Fmt.dayShort(s.day)}, ${if (s.evening) "soir" else "matin"}", color = c.text, modifier = Modifier.weight(1f))
                    Text(s.readings.joinToString("  ") { "${Fmt.num(it.value!!, 0)}/${Fmt.num(it.value2!!, 0)}" }.ifEmpty { "–" }, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (r.sys != null && r.dia != null) BpAverage(r)
            Spacer(Modifier.height(8.dp))
            if (active.start.isAfter(today)) Text("Commence ${Fmt.ago(active.start, today)}.", color = c.textSecondary)
            else PrimaryButton("Noter mes 3 mesures", { nav.push(Route.GuideEntry(GuideDraft(Guide.BP, personId))) }, icon = Icons.Default.Add)
            TextButton({ confirm = active }) { Text("Abandonner ce relevé", color = c.textSecondary) }
        }
    } else {
        MvCard {
            Text("Relevé sur 3 jours", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("C'est la méthode demandée par les médecins : 18 mesures en tout, dont on fait la moyenne.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            PrimaryButton(if (nav.now.hour < 11) "Commencer ce matin" else "Commencer demain matin", { start(if (nav.now.hour < 11) today else today.plusDays(1)) })
            TextButton({ nav.push(Route.GuideEntry(GuideDraft(Guide.BP, personId))) }) { Text("Noter des mesures sans relevé", color = c.accent) }
        }
        val past = follows.map { it to GuideStats.bp(all, it.start) }.filter { it.second.done > 0 && it.first.start.plusDays(2).isBefore(today) }
        if (past.isNotEmpty()) MvCard {
            Text("Relevés terminés", style = MaterialTheme.typography.titleMedium, color = c.text)
            past.take(6).forEach { (f, r) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text("Du ${Fmt.date(f.start)} (${r.done} mesure${if (r.done > 1) "s" else ""} sur 18)", color = c.textSecondary, style = MaterialTheme.typography.labelLarge)
                        BpAverage(r)
                    }
                    IconButton({ confirm = f }) { Icon(Icons.Default.Schedule, "Retirer de la liste", tint = c.separator) }
                }
            }
        }
    }
    confirm?.let { f -> Confirm("Retirer ce relevé ?", "Les mesures restent dans le journal.", "Retirer") { ok -> confirm = null; if (ok) app.repo.write { deleteFollow(f.id) } } }
}

fun bpComment(r: GuideStats.BpResult): String {
    val sys = r.sys!!.roundToInt(); val dia = r.dia!!.roundToInt()
    val partial = if (r.complete) "" else " Relevé incomplet : à lire avec prudence."
    return (if (sys >= BP_HOME_SYS || dia >= BP_HOME_DIA) "Au niveau ou au-dessus du repère utilisé à la maison (135/85) : à montrer à votre médecin."
        else "Sous le repère utilisé à la maison (135/85). Votre médecin peut vous fixer un autre objectif.") + partial
}

@Composable
private fun BpAverage(r: GuideStats.BpResult) {
    val c = Palette.colors
    Text("Moyenne : ${Fmt.num(r.sys!!, 0)}/${Fmt.num(r.dia!!, 0)} mmHg", style = MaterialTheme.typography.titleMedium, color = c.text)
    Text(bpComment(r), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
}

// ====================================================================== Saisie

class GuideDraft(val guide: Guide, val personId: Long) : Draft {
    var time by mutableStateOf<LocalDateTime?>(null)
    var intensity by mutableStateOf(if (guide == Guide.CYCLE) 0 else 5)
    var duration by mutableStateOf<Int?>(null)
    val tags = mutableStateListOf<String>()
    var value by mutableStateOf("")
    val sys = mutableStateListOf("", "", "")
    val dia = mutableStateListOf("", "", "")
    var note by mutableStateOf("")
    override val changed get() = tags.isNotEmpty() || value.isNotBlank() || note.isNotBlank() || duration != null || (sys + dia).any { it.isNotBlank() }

    fun problem(): String? {
        if ((time ?: LocalDateTime.now()).isAfter(LocalDateTime.now().plusMinutes(5))) return "Cette date est dans le futur."
        if (guide == Guide.DIABETES) {
            val v = parseNum(value) ?: return "Indiquez la glycémie."
            // 90 mg/dL ou 5,5 mmol/L tapés comme des g/L
            if (v !in 0.1..8.0) return "En g/L, une glycémie est entre 0,2 et 6 environ (90 mg/dL = 0,90 g/L)."
        }
        if (guide == Guide.BP) {
            var n = 0
            for (i in 0..2) {
                if (sys[i].isBlank() && dia[i].isBlank()) continue
                val s = parseNum(sys[i]); val d = parseNum(dia[i])
                if (s == null || d == null) return "Mesure ${i + 1} : il manque une des deux valeurs."
                if (s !in 60.0..280.0 || d !in 30.0..180.0) return "Mesure ${i + 1} : écrivez les valeurs en mmHg, comme sur l'appareil (135 et 85)."
                if (d >= s) return "Mesure ${i + 1} : la première valeur (haute) doit être la plus grande."
                n++
            }
            if (n == 0) return "Indiquez au moins une mesure."
        }
        return null
    }

    fun build(now: LocalDateTime = LocalDateTime.now()): List<Entry> {
        val at = time ?: now
        fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val first = guide.chips.firstOrNull()?.second.orEmpty()
        return when (guide) {
            Guide.BP -> (0..2).filter { sys[it].isNotBlank() }.map { i -> Entry(personId = personId, time = ms(at.minusMinutes(2L - i)), kind = EntryKind.MEASURE, name = Measure.BP.key, value = parseNum(sys[i]), value2 = parseNum(dia[i]), note = note.trim()) }
            Guide.DIABETES -> listOf(Entry(personId = personId, time = ms(at), kind = EntryKind.MEASURE, name = Measure.GLUCOSE.key, value = parseNum(value), triggers = tags.joinToString(", "), note = note.trim()))
            else -> listOf(Entry(personId = personId, time = ms(at), kind = EntryKind.SYMPTOM, name = guide.symptom, intensity = intensity, durationMin = duration,
                areas = if (guide == Guide.PAIN) tags.filter { it in first }.joinToString(", ") else "", triggers = tags.filter { guide != Guide.PAIN || it !in first }.joinToString(", "), note = note.trim()))
        }
    }
}

@Composable
fun GuideEntryScreen(d: GuideDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var error by remember { mutableStateOf<String?>(null) }
    val g = d.guide
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (g == Guide.BP) MvCard {
            Text(g.tip, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
            for (i in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Field(d.sys[i], { d.sys[i] = it }, "Mesure ${i + 1} : haute", Modifier.weight(1f), placeholder = "128", number = true)
                Field(d.dia[i], { d.dia[i] = it }, "basse", Modifier.weight(1f), placeholder = "79", number = true)
            }
        } else if (g == Guide.DIABETES) MvCard { Field(d.value, { d.value = it }, "Glycémie", placeholder = "1,05", number = true, suffix = "g/L") }
        else MvCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (g == Guide.ASTHMA) "Gêne" else if (g == Guide.CYCLE) "Douleur" else "Intensité", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                Text("${d.intensity}/10", style = MaterialTheme.typography.headlineSmall, color = c.text)
            }
            Text(intensityWord(d.intensity).replaceFirstChar { it.uppercase() }, color = c.textSecondary)
            Slider(d.intensity.toFloat(), { d.intensity = it.roundToInt() }, valueRange = 0f..10f, steps = 9,
                colors = SliderDefaults.colors(thumbColor = intensityColor(d.intensity.coerceAtLeast(2)), activeTrackColor = intensityColor(d.intensity.coerceAtLeast(2))))
        }
        g.chips.forEach { (title, list) ->
            MvCard {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Spacer(Modifier.height(8.dp))
                val one = title == "Flux" || title == "Moment"
                ChipFlow { list.forEach { o -> Chip(o, o in d.tags, { if (o in d.tags) d.tags.remove(o) else { if (one) d.tags.removeAll(list); d.tags.add(o) } }) } }
            }
        }
        if (g == Guide.MIGRAINE) MvCard {
            Text("Combien de temps ?", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            ChipFlow { Chip("Je ne sais pas", d.duration == null, { d.duration = null }); listOf(60, 120, 240, 480, 720, 1440, 2880).forEach { m -> Chip(if (m == 1440) "Toute la journée" else Fmt.duration(m), d.duration == m, { d.duration = m }) } }
        }
        MvCard {
            val t = d.time ?: nav.now
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Jour", t.toLocalDate(), { it?.let { v -> d.time = v.atTime(t.toLocalTime()) } }, Modifier.weight(1f))
                TimeField("Heure", t.toLocalTime(), { d.time = t.toLocalDate().atTime(it) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Field(d.note, { d.note = it }, "Détails (facultatif)", singleLine = false)
        }
        error?.let { Text(it, color = c.bad) }
        PrimaryButton("Enregistrer", {
            error = d.problem()
            if (error != null) return@PrimaryButton
            app.repo.write { bulk { d.build().forEach { save(it) } } }
            nav.toast = "Noté dans le journal"
            nav.pop()
        })
    }
}

// ====================================================================== Prévention

@Composable
fun PreventionScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, Prevention.items(me, db.vaccines(me.id), db.prevention(me.id), LocalDate.now())) }
    var dating by remember { mutableStateOf<Prevention.Item?>(null) }
    val (persons, me, items) = data ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonChips(persons, me.id) { app.prefs.setPerson(it) }
        if (me.birth == null) {
            MvCard { EmptyHint("Date de naissance inconnue", "Le calendrier de prévention dépend de l'âge (et du sexe pour certains dépistages).", Icons.Default.Event); PrimaryButton("Compléter la fiche", { nav.push(Route.PersonEdit(PersonDraft(me))) }) }
            return@Column
        }
        if (me.sex.isEmpty()) Text("Sexe non précisé : tous les dépistages sont affichés.", color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        Prevention.Status.entries.sortedBy { listOf(Prevention.Status.DUE, Prevention.Status.TODO, Prevention.Status.OK, Prevention.Status.LATER).indexOf(it) }.forEach { st ->
            val list = items.filter { it.status == st }
            if (list.isEmpty()) return@forEach
            SectionTitle(st.label)
            list.forEach { i ->
                MvCard {
                    Text(i.title, style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(i.text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    val dates = listOfNotNull(i.last?.let { "Dernière fois : ${Fmt.date(it)}" }, i.next?.takeIf { st != Prevention.Status.LATER }?.let { "prochaine échéance : ${Fmt.date(it)}" })
                    if (dates.isNotEmpty()) Text(dates.joinToString(", ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = if (st == Prevention.Status.DUE) c.warn else c.text, modifier = Modifier.padding(top = 4.dp))
                    Spacer(Modifier.height(6.dp))
                    if (st != Prevention.Status.LATER) ChipFlow {
                        if (i.key != "vax-bebe") Chip(if (i.last == null) "C'est fait" else "Refait", false, {
                            if (i.vaccine != null) nav.push(Route.VaccineEdit(VaccineDraft(Vaccine(personId = me.id, name = i.vaccine, date = LocalDate.now())))) else dating = i
                        })
                        if (i.url.isNotEmpty()) Chip("En savoir plus", false, { openUrl(context, i.url) }, icon = Icons.AutoMirrored.Filled.OpenInNew)
                        if (i.last != null && i.vaccine == null) Chip("Effacer", false, { app.repo.write { deletePrevention(me.id, i.key) } })
                    }
                }
            }
        }
        Text("Cas général, d'après le calendrier des vaccinations 2026 et les programmes de dépistage de l'Assurance maladie. Une maladie chronique, une grossesse, un antécédent familial ou un métier exposé changent le calendrier : voyez avec votre médecin ou votre pharmacien.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        AskButton(me.id, "Suis-je à jour de mes vaccins et de mes dépistages ?")
    }
    dating?.let { i ->
        var date by remember(i) { mutableStateOf(nav.today) }
        androidx.compose.material3.AlertDialog(onDismissRequest = { dating = null }, title = { Text(i.title) }, text = { DateField("Fait le", date, { it?.let { v -> date = v } }, Modifier.fillMaxWidth()) },
            confirmButton = { TextButton({ app.repo.write { save(PrevDone(personId = me.id, item = i.key, date = date)) }; dating = null }, enabled = !date.isAfter(nav.today)) { Text("Enregistrer") } },
            dismissButton = { TextButton({ dating = null }) { Text("Annuler") } })
    }
}
