package app.medifiche.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Une personne suivie (soi, un enfant, un parent…). Tout est facultatif sauf le prénom. */
data class Person(
    val id: Long = 0,
    val name: String,
    val birth: LocalDate? = null,
    /** "", "F" ou "H". */
    val sex: String = "",
    val bloodGroup: String = "",
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    /** Une allergie ou intolérance par ligne. */
    val allergies: String = "",
    /** Maladies, antécédents, opérations : une ligne chacun. */
    val conditions: String = "",
    val notes: String = "",
    val doctorName: String = "",
    val doctorPhone: String = "",
    val doctorEmail: String = "",
    val emergencyName: String = "",
    val emergencyPhone: String = "",
    /** 0 = non précisé, 1 = oui, 2 = non. */
    val organDonor: Int = 0,
    val ssn: String = "",
    val color: Int = 0,
) {
    val age: Int? get() = birth?.let { Period.between(it, LocalDate.now()).years }
    val allergyList: List<String> get() = allergies.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val conditionList: List<String> get() = conditions.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val initial: String get() = name.trim().firstOrNull()?.uppercase() ?: "?"
}

/** Une prise prévue dans la journée : heure et quantité. */
data class Dose(val time: LocalTime, val qty: Double = 1.0)

enum class DayMode { DAILY, WEEKDAYS, EVERY_N }

/** Un traitement (médicament, collyre, pansement…). */
data class Treatment(
    val id: Long = 0,
    val personId: Long,
    val name: String,
    /** Code CIS de la base publique des médicaments, s'il est connu. */
    val cis: String = "",
    val cip13: String = "",
    val substances: String = "",
    val form: String = "",
    /** Unité d'une prise : comprimé, gélule, ml… */
    val unit: String = "comprimé",
    val doses: List<Dose> = listOf(Dose(LocalTime.of(8, 0))),
    val dayMode: DayMode = DayMode.DAILY,
    /** Jours de la semaine (lundi = bit 0) quand [dayMode] = WEEKDAYS. */
    val weekdays: Int = 0b1111111,
    /** Tous les N jours à partir de [start] quand [dayMode] = EVERY_N. */
    val everyN: Int = 2,
    /** « Si besoin » : pas d'horaire, on note chaque prise. */
    val asNeeded: Boolean = false,
    /** Maximum par jour pour un traitement « si besoin » (indiqué par le médecin), 0 = non précisé. */
    val maxPerDay: Int = 0,
    val start: LocalDate = LocalDate.now(),
    val end: LocalDate? = null,
    /** Unités restantes ; null = stock non suivi. */
    val stock: Double? = null,
    /** Unités par boîte (pour « + 1 boîte »). */
    val perBox: Int = 0,
    /** Prévenir quand il reste moins de N jours. */
    val alertDays: Int = 7,
    val reason: String = "",
    val prescriber: String = "",
    val notes: String = "",
    /** Date de fin de l'ordonnance (rappel de renouvellement). */
    val prescriptionEnd: LocalDate? = null,
    val remind: Boolean = true,
    val archived: Boolean = false,
) {
    fun activeOn(day: LocalDate): Boolean = !archived && !day.isBefore(start) && (end == null || !day.isAfter(end))

    fun scheduledOn(day: LocalDate): Boolean {
        if (asNeeded || !activeOn(day)) return false
        return when (dayMode) {
            DayMode.DAILY -> true
            DayMode.WEEKDAYS -> weekdays and (1 shl (day.dayOfWeek.value - 1)) != 0
            DayMode.EVERY_N -> ChronoUnit.DAYS.between(start, day) % everyN.coerceAtLeast(1) == 0L
        }
    }

    /** Prises prévues entre [from] (inclus) et [to] (exclu), dans l'ordre. */
    fun occurrences(from: LocalDateTime, to: LocalDateTime): List<Pair<LocalDateTime, Dose>> {
        if (asNeeded || !to.isAfter(from)) return emptyList()
        val out = ArrayList<Pair<LocalDateTime, Dose>>()
        var day = from.toLocalDate()
        val last = to.toLocalDate()
        while (!day.isAfter(last)) {
            if (scheduledOn(day)) for (d in doses.sortedBy { it.time }) {
                val t = day.atTime(d.time)
                if (!t.isBefore(from) && t.isBefore(to)) out += t to d
            }
            day = day.plusDays(1)
        }
        return out
    }

    /** Première prise prévue après [after] (exclu), même dans plusieurs mois ; null s'il n'y en a plus. */
    fun nextAfter(after: LocalDateTime, maxDays: Int = 400): LocalDateTime? {
        if (asNeeded || archived || doses.isEmpty()) return null
        var day = maxOf(after.toLocalDate(), start)
        repeat(maxDays) {
            if (end != null && day.isAfter(end)) return null
            if (scheduledOn(day)) doses.map { day.atTime(it.time) }.filter { it.isAfter(after) }.minOrNull()?.let { return it }
            day = day.plusDays(1)
        }
        return null
    }

    /** Unités prises en moyenne par jour (pour estimer la fin du stock). */
    val perDay: Double
        get() {
            if (asNeeded) return 0.0
            val daily = doses.sumOf { it.qty }
            return when (dayMode) {
                DayMode.DAILY -> daily
                DayMode.WEEKDAYS -> daily * Integer.bitCount(weekdays and 0b1111111) / 7.0
                DayMode.EVERY_N -> daily / everyN.coerceAtLeast(1)
            }
        }

    /** Jours de stock restants, si le stock est suivi et le traitement régulier. */
    val daysLeft: Int? get() = stock?.let { s -> if (perDay > 0) (s / perDay).toInt() else null }

    fun scheduleText(): String {
        if (asNeeded) return if (maxPerDay > 0) "Si besoin, $maxPerDay fois par jour au plus" else "Si besoin"
        val times = doses.sortedBy { it.time }.joinToString(", ") { "${Fmt.units(it.qty, unit)} à ${Fmt.time(it.time)}" }
        val days = when (dayMode) {
            DayMode.DAILY -> "tous les jours"
            DayMode.WEEKDAYS -> Fmt.weekdays(weekdays)
            DayMode.EVERY_N -> "tous les $everyN jours"
        }
        return "$times, $days"
    }

    companion object {
        fun encodeDoses(d: List<Dose>) = d.joinToString(";") { "${it.time}=${it.qty}" }
        fun decodeDoses(s: String): List<Dose> = s.split(';').mapNotNull { part ->
            val (t, q) = part.split('=').let { if (it.size == 2) it[0] to it[1] else return@mapNotNull null }
            runCatching { Dose(LocalTime.parse(t), q.toDouble()) }.getOrNull()
        }
    }
}

enum class IntakeStatus { TAKEN, SKIPPED }

/** Une prise notée (prévue ou « si besoin »). [planned] = 0 pour une prise « si besoin ». */
data class Intake(
    val id: Long = 0,
    val treatmentId: Long,
    val personId: Long,
    val planned: Long,
    val time: Long,
    val status: IntakeStatus,
    val qty: Double,
    val note: String = "",
)

enum class EntryKind { SYMPTOM, MEASURE, NOTE }

/** Mesures proposées dans le journal. */
enum class Measure(val key: String, val label: String, val unit: String, val decimals: Int, val twoValues: Boolean = false) {
    TEMP("temp", "Température", "°C", 1),
    BP("bp", "Tension", "mmHg", 0, twoValues = true),
    PULSE("pulse", "Pouls", "bpm", 0),
    SPO2("spo2", "Saturation", "%", 0),
    GLUCOSE("glucose", "Glycémie", "g/L", 2),
    WEIGHT("weight", "Poids", "kg", 1),
    PEAKFLOW("peakflow", "Débit de pointe", "L/min", 0),
    SLEEP("sleep", "Sommeil", "h", 1);

    fun format(v: Double, v2: Double?): String =
        if (twoValues && v2 != null) "${Fmt.num(v, 0)}/${Fmt.num(v2, 0)} $unit" else "${Fmt.num(v, decimals)} $unit"

    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}

/** Une ligne du journal : un symptôme (intensité 0 à 10), une mesure, ou une simple note. */
data class Entry(
    val id: Long = 0,
    val personId: Long,
    val time: Long,
    val kind: EntryKind,
    /** Nom du symptôme, clé de la mesure ([Measure.key]) ou titre de la note. */
    val name: String,
    val intensity: Int? = null,
    val value: Double? = null,
    val value2: Double? = null,
    val durationMin: Int? = null,
    /** Zones du corps, séparées par des virgules. */
    val areas: String = "",
    /** Circonstances / déclencheurs, séparés par des virgules. */
    val triggers: String = "",
    val note: String = "",
) {
    val measure: Measure? get() = if (kind == EntryKind.MEASURE) Measure.of(name) else null
    val title: String get() = measure?.label ?: name
}

data class Vaccine(
    val id: Long = 0,
    val personId: Long,
    val name: String,
    val date: LocalDate,
    val lot: String = "",
    val nextDue: LocalDate? = null,
    val notes: String = "",
)

/** Un médicament de l'armoire à pharmacie de la maison (commune à toute la famille). */
data class PharmacyItem(
    val id: Long = 0,
    val name: String,
    val cis: String = "",
    val cip13: String = "",
    val lot: String = "",
    val expiry: LocalDate? = null,
    val qty: Int = 1,
    val opened: LocalDate? = null,
    val location: String = "",
    val notes: String = "",
    /** Sur la liste « à racheter ». */
    val toBuy: Boolean = false,
)

/** Un rendez-vous médical à préparer. */
data class Visit(
    val id: Long = 0,
    val personId: Long,
    val date: LocalDateTime? = null,
    val doctor: String = "",
    val specialty: String = "",
    val reason: String = "",
    /** Une question par ligne. */
    val questions: String = "",
    /** Début de la période du journal à montrer. */
    val since: LocalDate = LocalDate.now().minusDays(30),
    /** Ce qu'a dit le médecin (noté pendant ou après le rendez-vous). */
    val outcome: String = "",
    val done: Boolean = false,
) {
    val questionList: List<String> get() = questions.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

/** Formats d'affichage en français. */
object Fmt {
    private val fr = Locale.FRANCE
    private val dayFmt = DateTimeFormatter.ofPattern("d MMM yyyy", fr)
    private val dayShort = DateTimeFormatter.ofPattern("EEE d MMM", fr)
    private val dayLong = DateTimeFormatter.ofPattern("EEEE d MMMM", fr)
    private val monthYear = DateTimeFormatter.ofPattern("MM/yyyy", fr)

    fun date(d: LocalDate): String = d.format(dayFmt)
    fun dayShort(d: LocalDate): String = d.format(dayShort).replaceFirstChar { it.uppercase() }
    fun dayLong(d: LocalDate): String = d.format(dayLong).replaceFirstChar { it.uppercase() }
    fun monthYear(d: LocalDate): String = d.format(monthYear)
    fun time(t: LocalTime): String = "%dh%02d".format(t.hour, t.minute)
    fun dateTime(t: LocalDateTime): String = "${dayShort(t.toLocalDate())} à ${time(t.toLocalTime())}"

    fun num(v: Double, decimals: Int): String =
        if (decimals == 0) Math.round(v).toString()
        else String.format(fr, "%.${decimals}f", v).trimEnd('0').trimEnd(',').ifEmpty { "0" }

    fun qty(v: Double): String = when (v) {
        0.25 -> "¼"; 0.5 -> "½"; 0.75 -> "¾"
        else -> num(v, 2)
    }

    /** « 2 comprimés », « 1 comprimé », « ½ comprimé ». */
    fun units(v: Double, unit: String): String {
        if (unit.isBlank()) return qty(v)
        val plural = v > 1 && !unit.endsWith("s") && !unit.endsWith("x") && unit != "ml" && unit != "mg"
        return "${qty(v)} ${if (plural) unit + "s" else unit}"
    }

    fun weekdays(mask: Int): String {
        val all = DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }
        if (all.size == 7) return "tous les jours"
        val names = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
        return all.joinToString(", ") { names[it.value - 1] }
    }

    fun duration(min: Int): String = when {
        min < 60 -> "$min min"
        min % 60 == 0 && min < 24 * 60 -> "${min / 60} h"
        min < 24 * 60 -> "${min / 60} h ${min % 60}"
        else -> { val d = min / (24 * 60); "$d jour" + (if (d > 1) "s" else "") }
    }

    fun ago(day: LocalDate, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(day, today)
        return when {
            n == 0L -> "aujourd'hui"
            n == 1L -> "hier"
            n in 2..30 -> "il y a $n jours"
            n < 0 -> "dans ${-n} jour" + if (n < -1) "s" else ""
            else -> "le ${date(day)}"
        }
    }
}

/** Listes proposées pour aller vite (on peut toujours écrire autre chose). */
object Suggestions {
    val symptoms = listOf(
        "Douleur", "Mal de tête", "Migraine", "Fièvre", "Fatigue", "Nausées", "Vertiges", "Toux",
        "Essoufflement", "Mal de gorge", "Nez bouché", "Douleur au ventre", "Diarrhée", "Constipation",
        "Brûlures d'estomac", "Mal de dos", "Douleurs articulaires", "Palpitations", "Insomnie",
        "Anxiété", "Démangeaisons", "Éruption cutanée", "Vomissements", "Courbatures",
    )
    val areas = listOf(
        "Tête", "Front", "Tempes", "Yeux", "Gorge", "Cou", "Épaules", "Poitrine", "Ventre", "Bas du ventre",
        "Haut du dos", "Bas du dos", "Bras", "Mains", "Hanches", "Genoux", "Jambes", "Pieds", "Peau", "Tout le corps",
    )
    val triggers = listOf(
        "Au réveil", "Après un repas", "À l'effort", "Au repos", "La nuit", "Stress", "Écrans", "Manque de sommeil",
        "Alcool", "Règles", "Froid", "Chaleur", "Après un médicament", "En position allongée",
    )
    val units = listOf("comprimé", "gélule", "sachet", "ml", "goutte", "bouffée", "application", "injection", "patch", "unité", "cuillère")
    val vaccines = listOf(
        "Diphtérie-Tétanos-Polio (DTP)", "Coqueluche", "Grippe", "Covid-19", "ROR (rougeole, oreillons, rubéole)",
        "Hépatite B", "Hépatite A", "Pneumocoque", "Méningocoque C", "Méningocoque B", "Méningocoques ACWY",
        "Papillomavirus (HPV)", "Zona", "VRS (bronchiolite)", "Varicelle", "Fièvre jaune", "Typhoïde", "Rage", "BCG (tuberculose)",
    )
    val bloodGroups = listOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")
    val specialties = listOf(
        "Médecin généraliste", "Pédiatre", "Cardiologue", "Dermatologue", "Gynécologue", "Gastro-entérologue",
        "Neurologue", "Ophtalmologue", "ORL", "Pneumologue", "Rhumatologue", "Endocrinologue", "Psychiatre",
        "Dentiste", "Kinésithérapeute", "Urgences",
    )
}
