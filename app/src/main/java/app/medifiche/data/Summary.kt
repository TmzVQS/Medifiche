package app.medifiche.data

import app.medifiche.labs.Lab
import app.medifiche.labs.LabCompare
import app.medifiche.labs.LabValue
import app.medifiche.labs.State
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Ce qui s'est passé pour un traitement sur une période : prises prévues, prises notées, oublis. */
data class Adherence(
    val treatment: Treatment,
    val planned: Int,
    val taken: Int,
    val skipped: Int,
    /** Prises « si besoin » : nombre de prises et de jours concernés. */
    val asNeededCount: Int = 0,
    val asNeededDays: Int = 0,
    val asNeededUnits: Double = 0.0,
) {
    val missed: Int get() = (planned - taken - skipped).coerceAtLeast(0)
    /** Part des prises prévues réellement prises (0 à 100), null si rien n'était prévu. */
    val percent: Int? get() = if (planned > 0) (taken * 100.0 / planned).roundToInt() else null
}

/** Résumé d'un symptôme sur une période. */
data class SymptomStat(
    val name: String,
    val count: Int,
    val days: Int,
    val avg: Double?,
    val max: Int?,
    val first: LocalDate,
    val last: LocalDate,
    /** Évolution de l'intensité : moyenne de la 2ᵉ moitié moins celle de la 1ʳᵉ. */
    val trend: Double?,
    val areas: List<String>,
    val triggers: List<String>,
    /** Intensité maximale par jour (pour le graphique). */
    val perDay: Map<LocalDate, Int>,
    val totalMinutes: Int,
)

data class MeasureStat(val measure: Measure, val count: Int, val last: Entry, val min: Double, val max: Double, val avg: Double, val avg2: Double?)

/** Tout ce qu'il faut pour la fiche de consultation : calculé une fois, affiché à l'écran ou dans le PDF. */
data class ConsultSummary(
    val person: Person,
    val visit: Visit?,
    val from: LocalDate,
    val to: LocalDate,
    val symptoms: List<SymptomStat>,
    val measures: List<MeasureStat>,
    val treatments: List<Adherence>,
    val vaccines: List<Vaccine>,
    val entries: List<Entry>,
    val notes: List<Entry>,
    /** Prises de sang (toutes : la comparaison remonte plus loin que la période). */
    val labs: List<Lab> = emptyList(),
    val changes: List<Change> = emptyList(),
) {
    /** Dernière prise de sang et celle à laquelle la comparer (un an avant, sinon la précédente). */
    val lastLab: Lab? get() = LabCompare.byDay(labs).firstOrNull { !it.date.isAfter(to) }
    val labBefore: Lab? get() = lastLab?.let { l -> LabCompare.byDay(labs).let { all -> LabCompare.yearBefore(all, l) ?: LabCompare.previous(all, l) } }
    /** La dernière prise de sang est assez récente pour figurer dans la fiche (6 mois). */
    val showLab: Boolean get() = lastLab?.date?.isAfter(to.minusMonths(6)) == true
    /** Résultats hors des valeurs de référence du laboratoire. */
    fun outOfRange(): List<LabValue> = if (showLab) lastLab!!.values.filter { it.state == State.HIGH || it.state == State.LOW } else emptyList()
    /** Traitements commencés, changés ou arrêtés pendant la période. */
    val recentChanges: List<Change> get() = changes.filter { !it.date.isBefore(from) && !it.date.isAfter(to) && it.feeling != 0 || !it.date.isBefore(from) && !it.date.isAfter(to) && it.kind != ChangeKind.FEEDBACK }

    val days: Int get() = (ChronoUnit.DAYS.between(from, to) + 1).toInt()

    /** Quelques phrases « en bref », la première chose que lit le médecin. */
    fun highlights(): List<String> {
        val out = mutableListOf<String>()
        for (s in symptoms.take(4)) {
            val inten = s.avg?.let { " (intensité moyenne ${Fmt.num(it, 1)}/10, max ${s.max}/10)" } ?: ""
            val trend = s.trend?.let { t ->
                when {
                    t >= 1.0 -> ", en hausse"
                    t <= -1.0 -> ", en baisse"
                    else -> ", stable"
                }
            } ?: ""
            val span = if (s.first == s.last) "le ${Fmt.date(s.first)}" else "depuis le ${Fmt.date(s.first)}"
            out += "${s.name} : ${s.days} jour${if (s.days > 1) "s" else ""} sur $days$inten$trend, $span."
        }
        for (a in treatments) {
            if (a.asNeededCount > 0) out += "${a.treatment.name} (si besoin) : pris ${a.asNeededCount} fois, ${a.asNeededDays} jour${if (a.asNeededDays > 1) "s" else ""} sur $days."
            else if (a.planned >= 3 && (a.percent ?: 100) < 80) out += "${a.treatment.name} : ${a.percent} % des prises prévues ont été notées (${a.missed} oubli${if (a.missed > 1) "s" else ""})."
        }
        for (m in measures) {
            if (m.measure == Measure.TEMP && m.max >= 38.0) out += "Fièvre : jusqu'à ${Fmt.num(m.max, 1)} °C."
            if (m.measure == Measure.BP && m.max >= 140) out += "Tension : jusqu'à ${Fmt.num(m.max, 0)} mmHg de systolique (${m.count} mesures)."
        }
        for (ch in recentChanges.sortedBy { it.date }) if (ch.kind != ChangeKind.FEEDBACK || ch.note.isNotBlank() || ch.feeling == 3)
            out += "${ch.name} : ${ch.kind.label.lowercase()} le ${Fmt.date(ch.date)}" + listOf(ch.text, ch.note).filter { it.isNotBlank() }.joinToString(", ").let { if (it.isEmpty()) "." else " ($it)." }
        outOfRange().takeIf { it.isNotEmpty() }?.let { l ->
            out += "Prise de sang du ${Fmt.date(lastLab!!.date)}, hors des valeurs du laboratoire : " + l.take(8).joinToString(", ") { "${it.label} ${it.text()} (${if (it.state == State.HIGH) "haut" else "bas"})" } +
                (if (l.size > 8) " et ${l.size - 8} autres" else "") + "."
        }
        return out
    }

    companion object {
        fun build(
            person: Person, visit: Visit?, from: LocalDate, to: LocalDate,
            entries: List<Entry>, treatments: List<Treatment>, intakes: List<Intake>, vaccines: List<Vaccine>,
            zone: ZoneId = ZoneId.systemDefault(), now: LocalDateTime = LocalDateTime.now(),
            labs: List<Lab> = emptyList(), changes: List<Change> = emptyList(),
        ): ConsultSummary {
            fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val inRange = entries.filter { val d = day(it.time); !d.isBefore(from) && !d.isAfter(to) }

            val symptoms = inRange.filter { it.kind == EntryKind.SYMPTOM }.groupBy { it.name.trim() }.map { (name, list) ->
                val sorted = list.sortedBy { it.time }
                val vals = sorted.mapNotNull { it.intensity }
                val perDay = sorted.filter { it.intensity != null }.groupBy { day(it.time) }.mapValues { (_, l) -> l.maxOf { it.intensity!! } }
                val trend = if (vals.size >= 4) {
                    val h = vals.size / 2
                    vals.drop(h).average() - vals.take(h).average()
                } else null
                SymptomStat(
                    name = name, count = list.size, days = sorted.map { day(it.time) }.distinct().size,
                    avg = vals.takeIf { it.isNotEmpty() }?.average(), max = vals.maxOrNull(),
                    first = day(sorted.first().time), last = day(sorted.last().time), trend = trend,
                    areas = top(list.flatMap { split(it.areas) }), triggers = top(list.flatMap { split(it.triggers) }),
                    perDay = perDay.toSortedMap(), totalMinutes = list.sumOf { it.durationMin ?: 0 },
                )
            }.sortedWith(compareByDescending<SymptomStat> { it.days }.thenByDescending { it.max ?: 0 })

            val measures = inRange.filter { it.kind == EntryKind.MEASURE && it.value != null }.groupBy { it.measure }.mapNotNull { (m, list) ->
                m ?: return@mapNotNull null
                val v = list.mapNotNull { it.value }
                MeasureStat(m, list.size, list.maxBy { it.time }, v.min(), v.max(), v.average(),
                    list.mapNotNull { it.value2 }.takeIf { it.isNotEmpty() }?.average())
            }.sortedBy { it.measure.ordinal }

            val fromDt = from.atStartOfDay()
            // Les prises de l'heure qui vient ne comptent pas encore comme oubliées
            val toDt = minOf(to.plusDays(1).atStartOfDay(), now.minusMinutes(60))
            val adh = treatments.filter { t -> !t.start.isAfter(to) && (t.end == null || !t.end.isBefore(from)) }.map { t ->
                val mine = intakes.filter { it.treatmentId == t.id }
                if (t.asNeeded) {
                    val taken = mine.filter { it.status == IntakeStatus.TAKEN && it.planned == 0L }
                    Adherence(t, 0, 0, 0, taken.size, taken.map { day(it.time) }.distinct().size, taken.sumOf { it.qty })
                } else {
                    val occ = t.occurrences(fromDt, toDt)
                    // Rapprochées jour par jour : une prise notée compte même si l'heure du traitement a changé depuis
                    val byDay = mine.filter { it.planned > 0 }.groupBy { day(it.planned) }
                    val notes = occ.groupBy({ it.first.toLocalDate() }, { it.first.atZone(zone).toInstant().toEpochMilli() })
                        .flatMap { (d, ms) -> byDay[d]?.let { Repo.matchIntakes(ms, it, Long.MAX_VALUE).filterNotNull() }.orEmpty() }
                    // Le premier jour, ce qui n'est pas noté n'est pas un oubli : traitement ajouté ou commencé en cours de journée
                    val firstDay = occ.count { it.first.toLocalDate() == t.start } - notes.count { day(it.planned) == t.start }
                    val extra = mine.filter { it.planned == 0L && it.status == IntakeStatus.TAKEN }
                    Adherence(t, occ.size - firstDay.coerceAtLeast(0), notes.count { it.status == IntakeStatus.TAKEN }, notes.count { it.status == IntakeStatus.SKIPPED },
                        extra.size, extra.map { day(it.time) }.distinct().size, extra.sumOf { it.qty })
                }
            }.sortedWith(compareBy<Adherence> { it.treatment.asNeeded }.thenBy { it.treatment.name.lowercase() })

            return ConsultSummary(
                person, visit, from, to, symptoms, measures, adh, vaccines,
                inRange.sortedByDescending { it.time },
                inRange.filter { it.kind == EntryKind.NOTE }.sortedByDescending { it.time },
                labs, changes,
            )
        }

        private fun split(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        private fun top(l: List<String>) = l.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }
    }

    /** Version texte, à coller dans un message au médecin (messagerie sécurisée, e-mail…). */
    fun text(): String = buildString {
        val p = person
        appendLine("Fiche de consultation – ${p.name}" + (p.age?.let { ", $it ans" } ?: ""))
        visit?.let { v ->
            val head = listOfNotNull(v.date?.let { Fmt.dateTime(it) }, v.doctor.ifBlank { null }, v.specialty.ifBlank { null })
            if (head.isNotEmpty()) appendLine("Rendez-vous : " + head.joinToString(", "))
            if (v.reason.isNotBlank()) { appendLine(); appendLine("Motif : ${v.reason.trim()}") }
        }
        appendLine("Période : du ${Fmt.date(from)} au ${Fmt.date(to)}")
        val h = highlights()
        if (h.isNotEmpty()) { appendLine(); appendLine("En bref"); h.forEach { appendLine("- $it") } }
        if (p.allergyList.isNotEmpty()) { appendLine(); appendLine("Allergies : " + p.allergyList.joinToString(", ")) }
        if (p.conditionList.isNotEmpty()) { appendLine("Antécédents : " + p.conditionList.joinToString(", ")) }
        if (symptoms.isNotEmpty()) {
            appendLine(); appendLine("Symptômes")
            for (s in symptoms) {
                append("- ${s.name} : ${s.count} fois sur ${s.days} jour${if (s.days > 1) "s" else ""}")
                s.avg?.let { append(", intensité moyenne ${Fmt.num(it, 1)}/10, max ${s.max}/10") }
                if (s.areas.isNotEmpty()) append(", zones : ${s.areas.joinToString(", ")}")
                if (s.triggers.isNotEmpty()) append(", circonstances : ${s.triggers.joinToString(", ")}")
                appendLine()
            }
        }
        if (measures.isNotEmpty()) {
            appendLine(); appendLine("Mesures")
            for (m in measures) appendLine("- ${m.measure.label} : " + if (m.count == 1) m.measure.format(m.last.value!!, m.last.value2)
                else "dernière ${m.measure.format(m.last.value!!, m.last.value2)}, de ${Fmt.num(m.min, m.measure.decimals)} à ${Fmt.num(m.max, m.measure.decimals)} (${m.count} mesures)")
        }
        val current = treatments.filter { !it.treatment.archived }
        if (current.isNotEmpty()) {
            appendLine(); appendLine("Traitements")
            for (a in current) {
                val t = a.treatment
                append("- ${t.name}")
                if (t.substances.isNotBlank()) append(" (${t.substances})")
                append(" : ${t.scheduleText()}")
                a.percent?.let { append(" – $it % des prises notées") }
                if (a.asNeededCount > 0) append(" – pris ${a.asNeededCount} fois sur la période")
                appendLine()
            }
        }
        if (showLab) lastLab?.let { l ->
            appendLine(); appendLine("Prise de sang du ${Fmt.date(l.date)}" + (if (l.lab.isNotBlank()) " (${l.lab})" else ""))
            for (v in l.values) appendLine("- ${v.label} : ${v.text()}${v.rangeText().let { if (it.isEmpty()) "" else " (réf. $it)" }}" +
                when (v.state) { State.HIGH -> " – haut"; State.LOW -> " – bas"; else -> "" })
        }
        visit?.questionList?.takeIf { it.isNotEmpty() }?.let { q ->
            appendLine(); appendLine("Mes questions"); q.forEach { appendLine("- $it") }
        }
        if (notes.isNotEmpty()) {
            appendLine(); appendLine("Évènements notés")
            notes.take(10).forEach { n -> appendLine("- ${Fmt.date(Instant.ofEpochMilli(n.time).atZone(ZoneId.systemDefault()).toLocalDate())} : ${n.name}${if (n.note.isNotBlank()) " – " + n.note else ""}") }
        }
        appendLine()
        append("Préparé par le patient avec Médifiche (données saisies par le patient, sans valeur de diagnostic).")
    }
}
