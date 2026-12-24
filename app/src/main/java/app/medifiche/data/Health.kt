package app.medifiche.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Ce qui a changé dans un traitement, ou ce que la personne en dit. */
enum class ChangeKind(val label: String) {
    START("Début"), DOSE("Posologie changée"), STOP("Arrêt"), RESUME("Reprise"), FEEDBACK("Ressenti")
}

/** Une étape dans la vie d'un traitement. */
data class Change(
    val id: Long = 0,
    val personId: Long,
    val treatmentId: Long,
    /** Nom au moment du changement. */
    val name: String,
    val date: LocalDate,
    val kind: ChangeKind,
    val before: String = "",
    val after: String = "",
    val note: String = "",
    /** Pour un ressenti : 1 = mieux, 2 = pareil, 3 = moins bien, 0 = ne pas demander. */
    val feeling: Int = 0,
) {
    val text: String get() = when (kind) {
        ChangeKind.DOSE -> if (before.isNotBlank()) "$before → $after" else after
        ChangeKind.FEEDBACK -> FEELINGS[feeling].orEmpty()
        else -> after
    }

    companion object { val FEELINGS = mapOf(1 to "Mieux", 2 to "Pareil", 3 to "Moins bien") }
}

/** Photo d'une ordonnance ou d'un document, gardée dans l'espace privé de l'appli. */
data class Document(
    val id: Long = 0, val personId: Long, val treatmentId: Long = 0, val name: String, val date: LocalDate, val file: String, val note: String = "",
)

/** Un examen de prévention fait (dentiste, dépistage…). */
data class PrevDone(val id: Long = 0, val personId: Long, val item: String, val date: LocalDate)

/** Un suivi guidé en cours ou terminé. */
data class Follow(val id: Long = 0, val personId: Long, val kind: String, val start: LocalDate, val end: LocalDate? = null)

/**
 * Avant / après un changement de traitement. Deux périodes de même durée, comptées en jours avec symptôme (ou en moyenne de mesure).
 * Ne dit jamais que le traitement est la cause : seulement ce qui a été noté.
 */
object Effect {
    const val MIN_DAYS = 14L
    const val MAX_DAYS = 90L

    data class Line(val label: String, val before: String, val after: String, /** -1 en baisse, 0 pareil, 1 en hausse. */ val way: Int, val symptom: Boolean)
    data class Result(val change: Change, val days: Int, val lines: List<Line>, /** D'autres traitements changés pendant la comparaison. */ val others: List<String>)

    /** null si l'on n'a pas assez de recul (moins de 14 jours de chaque côté). */
    fun compute(change: Change, entries: List<Entry>, changes: List<Change>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Result? {
        fun day(e: Entry) = Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate()
        // Le journal doit avoir été tenu avant : « rien noté » ne veut pas dire « aucun symptôme »
        val first = entries.minOfOrNull { day(it) } ?: return null
        val after = ChronoUnit.DAYS.between(change.date, today)
        val before = ChronoUnit.DAYS.between(first, change.date)
        val n = minOf(after, before, MAX_DAYS)
        if (n < MIN_DAYS) return null
        val from = change.date.minusDays(n)
        // Le jour du changement n'est compté d'aucun côté
        val a = entries.filter { val d = day(it); !d.isBefore(from) && d.isBefore(change.date) }
        val b = entries.filter { val d = day(it); d.isAfter(change.date) && !d.isAfter(change.date.plusDays(n)) }
        val lines = mutableListOf<Line>()
        fun symptoms(l: List<Entry>) = l.filter { it.kind == EntryKind.SYMPTOM && (it.intensity ?: 1) > 0 }.groupBy { it.name.trim() }
        val sa = symptoms(a); val sb = symptoms(b)
        for (name in (sa.keys + sb.keys)) {
            val da = sa[name].orEmpty().map { day(it) }.distinct().size
            val db = sb[name].orEmpty().map { day(it) }.distinct().size
            if (da + db < 3) continue
            fun month(d: Int) = d * 30.0 / n
            fun txt(d: Int, l: List<Entry>?) = perMonth(month(d)) + (l?.mapNotNull { it.intensity }?.takeIf { it.isNotEmpty() }?.let { ", ${Fmt.num(it.average(), 1)}/10" } ?: "")
            val diff = month(db) - month(da)
            lines += Line(name, txt(da, sa[name]), txt(db, sb[name]), when { diff >= 1 && db - da >= 2 -> 1; diff <= -1 && da - db >= 2 -> -1; else -> 0 }, true)
        }
        lines.sortByDescending { l -> (sa[l.label]?.size ?: 0) + (sb[l.label]?.size ?: 0) }
        for (m in Measure.entries) {
            val va = a.filter { it.measure == m && it.value != null }; val vb = b.filter { it.measure == m && it.value != null }
            if (va.size < 3 || vb.size < 3) continue
            fun avg(l: List<Entry>) = m.format(l.map { it.value!! }.average(), l.mapNotNull { it.value2 }.takeIf { it.isNotEmpty() }?.average())
            val x = va.map { it.value!! }.average(); val y = vb.map { it.value!! }.average()
            lines += Line("${m.label} (moyenne)", avg(va), avg(vb), when { x <= 0 -> 0; (y - x) / x > 0.03 -> 1; (y - x) / x < -0.03 -> -1; else -> 0 }, false)
        }
        if (lines.isEmpty()) return null
        val others = changes.filter { it.treatmentId != change.treatmentId && it.kind != ChangeKind.FEEDBACK && !it.date.isBefore(from) && !it.date.isAfter(change.date.plusDays(n)) }
            .map { it.name }.distinct()
        return Result(change, n.toInt(), lines, others)
    }

    private fun perMonth(v: Double): String = Math.round(v).let { r -> if (v > 0 && r == 0L) "moins d'1 jour par mois" else "$r jour${if (r > 1) "s" else ""} par mois" }

    /** Jours laissés à un traitement avant de demander « Comment ça va ? ». */
    const val ASK_AFTER = 10L
    const val ASK_UNTIL = 60L

    /** Dernier changement dont on n'a pas encore demandé le ressenti, parmi les [changes] d'un traitement en cours. */
    fun toAsk(changes: List<Change>, today: LocalDate): Change? {
        val last = changes.filter { it.kind == ChangeKind.START || it.kind == ChangeKind.DOSE || it.kind == ChangeKind.RESUME }.maxWithOrNull(compareBy({ it.date }, { it.id })) ?: return null
        val d = ChronoUnit.DAYS.between(last.date, today)
        if (d !in ASK_AFTER..ASK_UNTIL) return null
        return last.takeIf { changes.none { it.kind == ChangeKind.FEEDBACK && !it.date.isBefore(last.date.plusDays(1)) } }
    }

    /** Ce qui a changé entre deux versions d'un traitement enregistré. */
    fun diff(old: Treatment?, new: Treatment, today: LocalDate): Change? {
        fun c(kind: ChangeKind, date: LocalDate, before: String = "", after: String = "") =
            Change(personId = new.personId, treatmentId = new.id, name = new.name, date = date, kind = kind, before = before, after = after)
        return when {
            old == null -> c(ChangeKind.START, new.start, after = new.scheduleText())
            !old.archived && new.archived -> c(ChangeKind.STOP, minOf(new.end ?: today, today))
            old.archived && !new.archived -> c(ChangeKind.RESUME, today, after = new.scheduleText())
            old.name.trim() != new.name.trim() && old.cis != new.cis -> c(ChangeKind.DOSE, today, "${old.name}, ${old.scheduleText()}", "${new.name}, ${new.scheduleText()}")
            // Changer seulement l'heure d'une prise n'est pas un changement de dose
            doseKey(old) != doseKey(new) -> c(ChangeKind.DOSE, today, old.scheduleText(), new.scheduleText())
            else -> null
        }
    }

    private fun doseKey(t: Treatment) = listOf(t.asNeeded, t.maxPerDay.takeIf { _ -> t.asNeeded }, if (t.asNeeded) t.doses.firstOrNull()?.qty else t.doses.map { it.qty }.sorted(),
        t.unit, if (t.asNeeded) null else t.dayMode, if (t.dayMode == DayMode.WEEKDAYS) t.weekdays else null, if (t.dayMode == DayMode.EVERY_N) t.everyN else null)
}
