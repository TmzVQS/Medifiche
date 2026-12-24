package app.medifiche.ui

import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import kotlin.math.roundToInt
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Sick
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Fmt
import app.medifiche.data.Measure
import app.medifiche.data.SymptomStat
import app.medifiche.data.Suggestions
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

fun intensityColor(v: Int): Color {
    val t = v.coerceIn(0, 10) / 10f
    return Color(red = 1f + (0.72f - 1f) * t, green = 0.89f + (0.11f - 0.89f) * t, blue = 0.61f + (0.11f - 0.61f) * t)
}

fun intensityWord(v: Int) = when (v) {
    0 -> "aucune gêne"; in 1..2 -> "légère"; in 3..4 -> "modérée"; in 5..6 -> "gênante"; in 7..8 -> "forte"; else -> "insupportable"
}

@Composable
fun JournalScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val personId by app.prefs.person.collectAsState()
    var days by rememberSaveable { mutableStateOf(30) }
    val data by load(personId, days) {
        val me = repo.current() ?: return@load null
        val to = LocalDate.now()
        val s = repo.summary(me, null, to.minusDays(days - 1L), to)
        Triple(db.persons(), me, s) to (s.entries.isNotEmpty() || db.entries(me.id).isNotEmpty())
    }
    val (loaded, started) = data ?: return
    val (persons, me, s) = loaded
    val zone = ZoneId.systemDefault()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Journal", if (persons.size > 1) me.name else "Ce que vous ressentez et mesurez, jour après jour") }
        item { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
        item {
            TileRow {
                tile("Noter un symptôme", Icons.Default.Sick) { nav.push(Route.EntryEdit(EntryDraft.new(me.id, EntryKind.SYMPTOM))) }
                tile("Noter une mesure", Icons.Default.MonitorHeart) { nav.push(Route.EntryEdit(EntryDraft.new(me.id, EntryKind.MEASURE))) }
                tile("Autre évènement", Icons.AutoMirrored.Filled.Notes) { nav.push(Route.EntryEdit(EntryDraft.new(me.id, EntryKind.NOTE))) }
            }
        }
        item {
            MvCard {
                RowItem("Suivis guidés", "Tension, migraine, sommeil… Médifiche vous dit quoi noter et quand.", Icons.Default.Checklist) { nav.push(Route.Guides) }
                RowItem("Analyses de sang", "Lire un compte rendu et comparer d'une année à l'autre.", Icons.Default.Bloodtype) { nav.push(Route.Labs) }
            }
        }
        if (started) item {
            ChipFlow { listOf(7 to "7 jours", 30 to "30 jours", 90 to "3 mois", 365 to "1 an").forEach { (n, l) -> Chip(l, days == n, { days = n }) } }
        }
        if (s.entries.isEmpty()) item {
            MvCard { if (started) EmptyHint("Rien sur cette période", "Choisissez une période plus longue ci-dessus.", Icons.AutoMirrored.Filled.EventNote)
                else EmptyHint("Votre journal est vide", "Notez vos symptômes au moment où ils arrivent : le jour du rendez-vous, le médecin aura un résumé clair au lieu de souvenirs flous.",
                Icons.AutoMirrored.Filled.EventNote) }
        }
        if (s.symptoms.isNotEmpty()) {
            item { SectionTitle("Symptômes") }
            items(s.symptoms.size) { i -> SymptomCard(s.symptoms[i], s.from, s.to) { nav.push(Route.SymptomView(me.id, s.symptoms[i].name)) } }
        }
        if (s.measures.isNotEmpty()) {
            item { SectionTitle("Mesures") }
            item {
                MvCard {
                    s.measures.forEach { m ->
                        RowItem(m.measure.label, if (m.count == 1) m.measure.format(m.last.value!!, m.last.value2)
                            else "Dernière : ${m.measure.format(m.last.value!!, m.last.value2)} · de ${Fmt.num(m.min, m.measure.decimals)} à ${Fmt.num(m.max, m.measure.decimals)} (${m.count} mesures)",
                            Icons.Default.MonitorHeart)
                    }
                }
            }
        }
        if (s.entries.isNotEmpty()) {
            item { SectionTitle("Tout le journal") }
            val byDay = s.entries.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
            byDay.forEach { (day, list) ->
                item {
                    MvCard {
                        Text(Fmt.dayLong(day), style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                        list.forEach { e -> EntryRow(e) { nav.push(Route.EntryEdit(EntryDraft(e))) } }
                    }
                }
            }
        }
    }
}

@Composable
fun EntryRow(e: Entry, onClick: () -> Unit) {
    val t = Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault()).toLocalTime()
    val value = when (e.kind) {
        EntryKind.SYMPTOM -> e.intensity?.let { "$it/10 · ${intensityWord(it)}" }
        EntryKind.MEASURE -> e.measure?.let { m -> e.value?.let { m.format(it, e.value2) } }
        EntryKind.NOTE -> null
    }
    val details = listOfNotNull(value, e.durationMin?.let { Fmt.duration(it) }, e.areas.ifBlank { null }, e.triggers.ifBlank { null }, e.note.ifBlank { null })
        .joinToString(" · ")
    RowItem(
        "${Fmt.time(t)}  ${e.title}", details,
        when (e.kind) { EntryKind.SYMPTOM -> Icons.Default.Sick; EntryKind.MEASURE -> Icons.Default.MonitorHeart; EntryKind.NOTE -> Icons.AutoMirrored.Filled.Notes },
        iconTint = if (e.kind == EntryKind.SYMPTOM && e.intensity != null) intensityColor(e.intensity.coerceAtLeast(3)) else null,
        onClick = onClick,
    )
}

@Composable
private fun SymptomCard(s: SymptomStat, from: LocalDate, to: LocalDate, onClick: () -> Unit) {
    val c = Palette.colors
    MvCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.name, style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
            s.avg?.let { Text("moy. ${Fmt.num(it, 1)}/10", style = MaterialTheme.typography.labelMedium, color = c.textSecondary) }
        }
        Text("${s.days} jour${if (s.days > 1) "s" else ""} · ${s.count} fois" + (s.trend?.let { t -> when { t >= 1 -> " · en hausse"; t <= -1 -> " · en baisse"; else -> " · stable" } } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        DayBars(s.perDay, from, to)
    }
}

/** Une barre par jour, hauteur et couleur selon l'intensité maximale. */
@Composable
fun DayBars(perDay: Map<LocalDate, Int>, from: LocalDate, to: LocalDate, height: Int = 44) {
    val c = Palette.colors
    val days = ChronoUnit.DAYS.between(from, to).toInt() + 1
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val w = size.width / days
        val gap = (w * 0.2f).coerceAtMost(3f)
        for (i in 0 until days) {
            val d = from.plusDays(i.toLong())
            val v = perDay[d]
            val x = i * w
            if (v == null) {
                drawRoundRect(c.field, Offset(x + gap / 2, size.height - 3f), Size((w - gap).coerceAtLeast(1f), 3f), CornerRadius(1.5f))
            } else {
                val h = (size.height * (v.coerceAtLeast(1) / 10f)).coerceAtLeast(4f)
                drawRoundRect(intensityColor(v), Offset(x + gap / 2, size.height - h), Size((w - gap).coerceAtLeast(1f), h), CornerRadius(2f))
            }
        }
    }
}

// ====================================================================== Détail d'un symptôme

@Composable
fun SymptomScreen(personId: Long, name: String, padding: PaddingValues) {
    val nav = LocalNav.current
    val c = Palette.colors
    var days by rememberSaveable { mutableStateOf(90) }
    val data by load(personId, name, days) {
        val p = repo.person(personId) ?: return@load null
        val to = LocalDate.now()
        val s = repo.summary(p, null, to.minusDays(days - 1L), to)
        s.symptoms.firstOrNull { it.name == name } to s.entries.filter { it.kind == EntryKind.SYMPTOM && it.name.trim() == name }
    }
    val (st, list) = data ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30 to "30 jours", 90 to "3 mois", 365 to "1 an").forEach { (n, l) -> Chip(l, days == n, { days = n }) }
        }
        if (st == null) { EmptyHint("Rien sur cette période", "Choisissez une période plus longue."); return@Column }
        MvCard {
            Text("${st.days} jour${if (st.days > 1) "s" else ""} sur $days · ${st.count} fois", style = MaterialTheme.typography.titleMedium, color = c.text)
            st.avg?.let { Text("Intensité moyenne ${Fmt.num(it, 1)}/10, au plus ${st.max}/10", color = c.textSecondary) }
            if (st.totalMinutes > 0) Text("Durée totale notée : ${Fmt.duration(st.totalMinutes)}", color = c.textSecondary)
            Spacer(Modifier.height(10.dp))
            DayBars(st.perDay, LocalDate.now().minusDays(days - 1L), LocalDate.now(), 70)
            Row(Modifier.fillMaxWidth()) {
                Text(Fmt.date(LocalDate.now().minusDays(days - 1L)), fontSize = 11.sp, color = c.textSecondary, modifier = Modifier.weight(1f))
                Text("aujourd'hui", fontSize = 11.sp, color = c.textSecondary)
            }
        }
        if (st.areas.isNotEmpty() || st.triggers.isNotEmpty()) MvCard {
            if (st.areas.isNotEmpty()) { Text("Zones les plus fréquentes", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); Text(st.areas.joinToString(", "), color = c.text) }
            if (st.triggers.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("Circonstances les plus fréquentes", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); Text(st.triggers.joinToString(", "), color = c.text)
            }
        }
        MvCard {
            list.forEach { e -> EntryRow(e) { nav.push(Route.EntryEdit(EntryDraft(e))) } }
        }
    }
}

// ====================================================================== Saisie

@Composable
fun EntryEditScreen(d: EntryDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val used by load(d.personId) { db.usedSymptoms(d.personId) }
    val persons by load { db.persons() }
    var personId by remember { mutableStateOf(d.personId) }
    var more by rememberSaveable { mutableStateOf(false) }

    FormPage({
        error?.let { Text(it, color = c.bad) }
        PrimaryButton(if (d.id == 0L) "Enregistrer" else "Enregistrer les changements", {
            val e = d.build().copy(personId = personId)
            error = when {
                e.name.isBlank() -> if (d.kind == EntryKind.SYMPTOM) "Choisissez ou décrivez le symptôme." else "Écrivez quelques mots."
                d.kind == EntryKind.MEASURE && e.value == null -> "Indiquez la valeur mesurée."
                else -> null
            }
            if (error != null) return@PrimaryButton
            app.repo.write { save(e) }
            nav.toast = "Noté dans le journal"
            nav.pop()
        })
    }) {
        if (d.id == 0L) persons?.let { ps -> if (ps.size > 1) PersonChips(ps, personId) { personId = it } }

        when (d.kind) {
            EntryKind.SYMPTOM -> {
                MvCard {
                    Text("Quoi ?", style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    val all = ((used ?: emptyList()) + Suggestions.symptoms).distinct()
                    // Les plus utiles d'abord ; celui qui est choisi reste toujours visible
                    val shown = if (more) all else all.take(9).let { l -> if (d.name in all && d.name !in l) l + d.name else l }
                    ChipFlow {
                        shown.forEach { o -> Chip(o, d.name == o, { d.name = o }) }
                        Chip(if (more) "Moins" else "Plus de choix", false, { more = !more }, icon = if (more) Icons.Default.Remove else Icons.Default.Add)
                    }
                    Spacer(Modifier.height(8.dp))
                    Field(d.name, { d.name = it }, "Ou écrivez-le avec vos mots", error = error != null && d.name.isBlank())
                }
                MvCard {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Intensité", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                        Text("${d.intensity}/10", style = MaterialTheme.typography.headlineSmall, color = c.text, fontWeight = FontWeight.Bold)
                    }
                    Text(intensityWord(d.intensity).replaceFirstChar { it.uppercase() }, color = c.textSecondary)
                    Slider(d.intensity.toFloat(), { d.intensity = it.roundToInt() }, valueRange = 0f..10f, steps = 9,
                        colors = SliderDefaults.colors(thumbColor = intensityColor(d.intensity.coerceAtLeast(2)), activeTrackColor = intensityColor(d.intensity.coerceAtLeast(2))))
                }
            }
            EntryKind.MEASURE -> {
                MvCard {
                    Text("Quelle mesure ?", style = MaterialTheme.typography.titleMedium, color = c.text)
                    Spacer(Modifier.height(8.dp))
                    ChipFlow { Measure.entries.forEach { m -> Chip(m.label, d.name == m.key, { d.name = m.key }) } }
                    Spacer(Modifier.height(10.dp))
                    val m = d.measure ?: Measure.TEMP
                    if (m.twoValues) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(d.value, { d.value = it }, "Systolique (haut)", number = true, modifier = Modifier.weight(1f), placeholder = "120", error = error != null && parseNum(d.value) == null)
                        Field(d.value2, { d.value2 = it }, "Diastolique (bas)", number = true, modifier = Modifier.weight(1f), placeholder = "80")
                    } else Field(d.value, { d.value = it }, m.label, number = true, suffix = m.unit, error = error != null && parseNum(d.value) == null,
                        placeholder = when (m) { Measure.TEMP -> "37,5"; Measure.PULSE -> "70"; Measure.SPO2 -> "98"; Measure.GLUCOSE -> "1,05"; Measure.WEIGHT -> "70"; Measure.SLEEP -> "7,5"; else -> null })
                    if (m == Measure.BP) Text("Mesurez assis, au calme, après 5 minutes de repos.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
                }
            }
            EntryKind.NOTE -> {
                MvCard {
                    Text("Qu'est-ce qui s'est passé ?", style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text("Une chute, un malaise, un nouvel aliment, un changement de traitement, un résultat d'analyse…", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Field(d.name, { d.name = it }, "En quelques mots", error = error != null && d.name.isBlank())
                }
            }
        }

        MvCard {
            Text("Quand ?", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Jour", d.time.toLocalDate(), { it?.let { v -> d.time = v.atTime(d.time.toLocalTime()) } }, Modifier.weight(1f))
                TimeField("Heure", d.time.toLocalTime(), { d.time = d.time.toLocalDate().atTime(it) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Field(d.note, { d.note = it }, "Détails (facultatif)", singleLine = false, minLines = 2)
        }
        if (d.kind == EntryKind.SYMPTOM) FoldCard("Ajouter des précisions", "Durée, endroit, circonstances : utile au médecin, jamais obligatoire.",
            startOpen = d.duration != null || d.areas.isNotEmpty() || d.triggers.isNotEmpty()) {
            Text("Combien de temps ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            Spacer(Modifier.height(8.dp))
            ChipFlow {
                Chip("Je ne sais pas", d.duration == null, { d.duration = null })
                listOf(5, 15, 30, 60, 120, 240, 480, 1440).forEach { m -> Chip(if (m == 1440) "Toute la journée" else Fmt.duration(m), d.duration == m, { d.duration = m }) }
            }
            Text("Où ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            MultiChips(Suggestions.areas, d.areas)
            Text("Dans quelles circonstances ?", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            MultiChips(Suggestions.triggers, d.triggers)
        }

        if (d.id != 0L) SecondaryButton("Supprimer", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
    }
    if (confirmDelete) Confirm("Supprimer cette ligne ?", "Elle disparaîtra du journal et des fiches pour le médecin.", "Supprimer") { ok ->
        confirmDelete = false
        if (ok) { app.repo.write { deleteEntry(d.id) }; nav.pop() }
    }
}
