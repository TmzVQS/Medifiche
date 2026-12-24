package app.medifiche.labs

import kotlin.math.abs

/**
 * Compare deux prises de sang, analyse par analyse. « Mieux » a un seul sens ici : plus près des valeurs de référence
 * imprimées par le laboratoire. Un écart plus petit que les variations habituelles du corps est dit « stable ».
 */
object LabCompare {
    enum class Verdict(val label: String) {
        BACK_IN("Revenu dans les valeurs de référence"),
        CLOSER("Se rapproche des valeurs de référence"),
        SAME_IN("Dans les valeurs de référence"),
        SAME_OUT("Toujours en dehors, sans vrai changement"),
        FARTHER("S'éloigne des valeurs de référence"),
        OUT("Sorti des valeurs de référence"),
        UNKNOWN("Pas de valeurs de référence");

        val better get() = this == BACK_IN || this == CLOSER
        val worse get() = this == FARTHER || this == OUT
    }

    data class Row(
        val code: String, val label: String, val before: LabValue, val after: LabValue,
        /** Valeurs dans la même unité. */
        val a: Common, val b: Common,
        val verdict: Verdict,
        /** Écart en % de l'ancienne valeur ; null s'il n'a pas de sens (« < 4 », ancienne valeur nulle). */
        val percent: Double?,
        /** Écart qui ne dépasse pas les variations habituelles d'une prise de sang à l'autre. */
        val small: Boolean,
    )

    class Result(val rows: List<Row>, val onlyBefore: List<LabValue>, val onlyAfter: List<LabValue>) {
        val better get() = rows.filter { it.verdict.better }
        val worse get() = rows.filter { it.verdict.worse }
        val stable get() = rows.filter { !it.verdict.better && !it.verdict.worse }
    }

    fun compare(before: Lab, after: Lab): Result {
        val old = before.values.associateBy { it.code }
        val new = after.values.associateBy { it.code }
        val rows = after.values.mapNotNull { v -> old[v.code]?.let { row(it, v) } }
        val done = rows.map { it.code }.toSet()
        return Result(rows, before.values.filter { it.code !in new && it.code !in done }, after.values.filter { it.code !in old })
    }

    fun row(before: LabValue, after: LabValue): Row? {
        val a = before.common() ?: return null
        val b = after.common() ?: return null
        if (a.unit != b.unit) return null
        val exact = before.op.isEmpty() && after.op.isEmpty()
        val percent = if (exact && a.value > 0) (b.value - a.value) / a.value * 100 else null
        val usual = after.analyte?.usual ?: DEFAULT_USUAL
        val small = percent?.let { abs(it) <= usual } ?: (before.op.isNotEmpty() && before.op == after.op)
        // Chaque résultat est jugé avec les valeurs de référence de son propre laboratoire, sinon avec celles de l'autre
        val sa = before.state ?: stateWith(before, a, b)
        val sb = after.state ?: stateWith(after, b, a)
        val verdict = when {
            sa == null || sb == null -> Verdict.UNKNOWN
            sa == State.IN && sb == State.IN -> Verdict.SAME_IN
            sb == State.IN -> Verdict.BACK_IN
            sa == State.IN -> Verdict.OUT
            sa != sb -> Verdict.FARTHER // de trop haut à trop bas (ou l'inverse) : à montrer
            small || !exact -> Verdict.SAME_OUT
            else -> if (distance(b, a) < distance(a, b)) Verdict.CLOSER else Verdict.FARTHER
        }
        return Row(after.code, after.label, before, after, a, b, verdict, percent, small)
    }

    private fun stateWith(v: LabValue, own: Common, other: Common): State? =
        if (other.low == null && other.high == null) null else v.copy(value = own.value, low = other.low, high = other.high).state

    /** Distance à la borne dépassée, avec ses propres bornes (à défaut celles de l'autre). */
    private fun distance(c: Common, other: Common): Double {
        val lo = c.low ?: if (c.high == null) other.low else null
        val hi = c.high ?: if (c.low == null) other.high else null
        return when { hi != null && c.value > hi -> (c.value - hi) / hi.coerceAtLeast(1e-9); lo != null && c.value < lo -> (lo - c.value) / lo; else -> 0.0 }
    }

    const val DEFAULT_USUAL = 20

    /** Une prise de sang par jour et par personne : un résultat arrivé plus tard, dans un second document, complète le premier. */
    fun byDay(labs: List<Lab>): List<Lab> = labs.groupBy { it.personId to it.date }.values.map { l ->
        if (l.size == 1) l[0]
        else l.sortedByDescending { it.values.size }.let { s -> s[0].copy(values = s.flatMap { it.values }.distinctBy { it.code }, lab = s.firstOrNull { it.lab.isNotBlank() }?.lab.orEmpty()) }
    }.sortedByDescending { it.date }

    /** Suite des valeurs d'une analyse, dans l'unité commune, de la plus ancienne à la plus récente. */
    fun history(labs: List<Lab>, code: String): List<Pair<Lab, Common>> {
        val all = byDay(labs).reversed().mapNotNull { l -> l.values.firstOrNull { it.code == code }?.common()?.let { l to it } }
        val unit = all.lastOrNull()?.second?.unit ?: return emptyList()
        return all.filter { it.second.unit == unit }
    }

    /** La prise de sang la plus proche d'« il y a un an » (entre 9 et 18 mois avant), sinon la précédente. */
    fun yearBefore(all: List<Lab>, after: Lab): Lab? {
        val prev = all.filter { it.personId == after.personId && it.id != after.id && it.date.isBefore(after.date) }
        val target = after.date.minusYears(1)
        return prev.filter { !it.date.isBefore(after.date.minusMonths(18)) && !it.date.isAfter(after.date.minusMonths(9)) }
            .minByOrNull { abs(it.date.toEpochDay() - target.toEpochDay()) }
    }

    fun previous(all: List<Lab>, after: Lab): Lab? =
        all.filter { it.personId == after.personId && it.id != after.id && it.date.isBefore(after.date) }.maxByOrNull { it.date }
}
