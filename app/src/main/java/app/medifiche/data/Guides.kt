package app.medifiche.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Suivis guidés : quelques questions adaptées, un résumé par mois. Tout s'écrit dans le journal habituel,
 * donc se retrouve aussi dans la fiche pour le médecin.
 */
enum class Guide(
    val key: String, val label: String, val sub: String, val tip: String,
    /** Nom du symptôme noté dans le journal ("" = une mesure). */
    val symptom: String, val chips: List<Pair<String, List<String>>>,
) {
    BP("tension", "Tension", "3 mesures matin et soir, 3 jours de suite",
        "Assis, au calme depuis 5 minutes, le bras posé sur une table, sans parler. Le matin avant le petit-déjeuner et les médicaments, le soir avant de vous coucher. Espacez les mesures d'une minute environ.",
        "", emptyList()),
    MIGRAINE("migraine", "Migraine", "Crises, durée, traitement de crise",
        "Notez chaque crise, même courte. Le nombre de jours où un traitement de crise est pris intéresse beaucoup le médecin : pris trop souvent, il peut lui-même entretenir les maux de tête.",
        "Migraine", listOf("Pendant la crise" to listOf("Nausées", "Gêne à la lumière", "Gêne au bruit", "Aura", "Traitement de crise pris", "Obligé de m'arrêter"),
            "Avant la crise" to listOf("Stress", "Manque de sommeil", "Repas sauté", "Règles", "Alcool", "Écrans"))),
    ASTHMA("asthme", "Asthme", "Gêne, réveils la nuit, traitement de secours",
        "Notez chaque jour avec une gêne. Le médecin regarde surtout : les gênes dans la journée, les réveils la nuit, le recours au traitement de secours et ce que l'asthme vous empêche de faire.",
        "Gêne respiratoire", listOf("Ce qui s'est passé" to listOf("Le jour", "La nuit", "Traitement de secours pris", "Activité limitée", "Sifflements", "Toux"),
            "Circonstances" to listOf("À l'effort", "Rhume", "Pollen", "Poussière", "Animaux", "Froid", "Fumée"))),
    DIABETES("diabete", "Diabète", "Glycémie selon le moment de la journée",
        "Notez le moment de chaque mesure : une même glycémie ne se lit pas pareil à jeun ou après un repas. Vos objectifs sont ceux fixés avec votre médecin.",
        "", listOf("Moment" to listOf("À jeun", "Avant le repas", "2 h après le repas", "Au coucher", "La nuit"),
            "Particularité" to listOf("Malaise", "Resucrage", "Sport", "Repas inhabituel", "Malade"))),
    PAIN("douleur", "Douleur", "Intensité, endroit, gêne dans la journée",
        "Notez la douleur toujours au même moment de la journée (le soir par exemple) : la courbe sera plus parlante.",
        "Douleur", listOf("Où ?" to Suggestions.areas.take(18), "Ce qu'elle empêche" to listOf("Dormir", "Marcher", "Travailler", "Porter", "Me concentrer"),
            "Ce qui soulage" to listOf("Médicament", "Repos", "Chaleur", "Froid", "Mouvement"))),
    CYCLE("cycle", "Cycle", "Règles, flux, douleurs",
        "Notez chaque jour de règles. La date estimée des prochaines règles est une simple moyenne : elle ne peut servir ni à éviter ni à prévoir une grossesse.",
        "Règles", listOf("Flux" to listOf("Flux léger", "Flux moyen", "Flux abondant"),
            "Ressenti" to listOf("Crampes", "Mal de tête", "Fatigue", "Seins sensibles", "Humeur changeante")));

    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}

object GuideStats {
    private fun day(e: Entry, zone: ZoneId) = Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate()
    private fun tags(e: Entry) = (e.triggers + "," + e.areas).split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Lignes du journal qui concernent ce suivi. */
    fun mine(g: Guide, all: List<Entry>): List<Entry> = when (g) {
        Guide.BP -> all.filter { it.measure == Measure.BP && it.value != null }
        Guide.DIABETES -> all.filter { it.measure == Measure.GLUCOSE && it.value != null }
        else -> all.filter { it.kind == EntryKind.SYMPTOM && it.name.trim() == g.symptom }
    }

    /**
     * Résumé d'un mois : « libellé » to « valeur ». [needed] : prises « si besoin » (médicament, jour), telles que notées dans les
     * traitements. Une case jamais cochée n'est pas écrite « 0 jour » : le médecin lirait qu'aucun traitement n'a été pris.
     */
    fun month(g: Guide, all: List<Entry>, ym: YearMonth, zone: ZoneId = ZoneId.systemDefault(), needed: List<Pair<String, LocalDate>> = emptyList()): List<Pair<String, String>> {
        val l = mine(g, all).filter { YearMonth.from(day(it, zone)) == ym }
        if (l.isEmpty()) return emptyList()
        fun days(list: List<Entry>) = list.map { day(it, zone) }.distinct().size
        fun d(n: Int) = "$n jour${if (n > 1) "s" else ""}"
        fun with(tag: String) = l.filter { tag in tags(it) }
        val out = mutableListOf<Pair<String, String>>()
        fun taken(tag: String?, label: String) {
            tag?.let { days(with(it)) }?.takeIf { it > 0 }?.let { out += label to d(it) }
            needed.filter { YearMonth.from(it.second) == ym }.groupBy({ it.first }, { it.second }).forEach { (name, on) -> out += "Jours avec $name (si besoin)" to d(on.distinct().size) }
        }
        val intensity = l.mapNotNull { it.intensity }
        when (g) {
            Guide.BP -> {
                out += "Mesures" to "${l.size}"
                out += "Moyenne" to Measure.BP.format(l.map { it.value!! }.average(), l.mapNotNull { it.value2 }.takeIf { it.isNotEmpty() }?.average())
            }
            Guide.MIGRAINE -> {
                out += "Jours avec migraine" to d(days(l))
                taken("Traitement de crise pris", "Jours avec traitement de crise")
                out += "Jours où il a fallu s'arrêter" to d(days(with("Obligé de m'arrêter")))
                if (intensity.isNotEmpty()) out += "Intensité moyenne" to "${Fmt.num(intensity.average(), 1)}/10"
                l.mapNotNull { it.durationMin }.takeIf { it.isNotEmpty() }?.let { out += "Durée moyenne" to Fmt.duration(it.average().toInt()) }
            }
            Guide.ASTHMA -> {
                out += "Jours avec une gêne" to d(days(l))
                out += "Nuits avec une gêne" to "${days(with("La nuit"))}"
                taken("Traitement de secours pris", "Jours avec traitement de secours")
                out += "Jours d'activité limitée" to d(days(with("Activité limitée")))
            }
            Guide.DIABETES -> {
                val v = l.map { it.value!! }
                out += "Mesures" to "${l.size}"
                out += "Moyenne" to "${Fmt.num(v.average(), 2)} g/L"
                out += "Plus basse / plus haute" to "${Fmt.num(v.min(), 2)} / ${Fmt.num(v.max(), 2)} g/L"
                for (m in g.chips[0].second) with(m).takeIf { it.isNotEmpty() }?.let { x -> out += "Moyenne « ${m.lowercase()} »" to "${Fmt.num(x.map { it.value!! }.average(), 2)} g/L (${x.size})" }
                out += "Mesures sous 0,70 g/L" to "${v.count { it < 0.70 }}"
            }
            Guide.PAIN -> {
                out += "Jours avec douleur" to d(days(l.filter { (it.intensity ?: 0) > 0 }))
                if (intensity.isNotEmpty()) out += "Intensité moyenne / au plus" to "${Fmt.num(intensity.average(), 1)} / ${intensity.max()} sur 10"
                taken(null, "")
                g.chips[1].second.map { it to days(with(it)) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(3).forEach { (t, n) -> out += "Empêche de : ${t.lowercase()}" to d(n) }
            }
            Guide.CYCLE -> {
                out += "Jours de règles" to d(days(l))
                if (intensity.isNotEmpty()) out += "Douleur moyenne" to "${Fmt.num(intensity.average(), 1)}/10"
                out += "Jours de flux abondant" to d(days(with("Flux abondant")))
            }
        }
        return out
    }

    // ------------------------------------------------------------------ Tension : règle des 3

    /** Une demi-journée du relevé : jusqu'à 3 mesures. */
    data class Slot(val day: LocalDate, val evening: Boolean, val readings: List<Entry>)
    data class BpResult(val slots: List<Slot>, val done: Int, val sys: Double?, val dia: Double?) {
        val complete get() = done >= 18
    }

    const val BP_DAYS = 3

    /** Relevé commencé le [start] : les 3 premières mesures de chaque matin (avant 14 h) et de chaque soir. */
    fun bp(all: List<Entry>, start: LocalDate, zone: ZoneId = ZoneId.systemDefault()): BpResult {
        val l = mine(Guide.BP, all).filter { it.value2 != null }.sortedBy { it.time }
        val slots = (0 until BP_DAYS).flatMap { i ->
            val d = start.plusDays(i.toLong())
            listOf(false, true).map { ev -> Slot(d, ev, l.filter { e -> val t = Instant.ofEpochMilli(e.time).atZone(zone); t.toLocalDate() == d && (t.hour >= 14) == ev }.take(3)) }
        }
        val r = slots.flatMap { it.readings }
        return BpResult(slots, r.size, r.takeIf { it.isNotEmpty() }?.map { it.value!! }?.average(), r.takeIf { it.isNotEmpty() }?.map { it.value2!! }?.average())
    }

    // ------------------------------------------------------------------ Cycle

    data class Cycles(/** Premier jour de chaque période de règles. */ val starts: List<LocalDate>, val lengths: List<Int>, val next: LocalDate?) {
        val average get() = lengths.takeIf { it.isNotEmpty() }?.average()
    }

    /** Une nouvelle période commence après au moins 10 jours sans règles. */
    fun cycles(all: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): Cycles {
        val days = mine(Guide.CYCLE, all).map { day(it, zone) }.distinct().sorted()
        val starts = days.filterIndexed { i, d -> i == 0 || ChronoUnit.DAYS.between(days[i - 1], d) > 10 }
        val lengths = starts.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b).toInt() }
        // Un mois oublié dans le journal donnerait un cycle de 60 jours : pas dans la moyenne
        val ok = lengths.filter { it in 15..50 }
        val next = if (ok.size >= 2 && lengths.last() in 15..50) starts.last().plusDays(Math.round(ok.takeLast(6).average())) else null
        return Cycles(starts, ok, next)
    }
}
