package app.medifiche.labs

import java.time.LocalDate

/** Une prise de sang : un compte rendu de laboratoire. */
data class Lab(
    val id: Long = 0,
    val personId: Long,
    val date: LocalDate,
    val lab: String = "",
    /** Adresse du document d'origine (dossier choisi), pour le rouvrir. */
    val source: String = "",
    val fileName: String = "",
    /** Empreinte du fichier : le même compte rendu n'est jamais ajouté deux fois. */
    val hash: String = "",
    val notes: String = "",
    val values: List<LabValue> = emptyList(),
)

/** Un résultat, tel qu'écrit par le laboratoire (unité et valeurs de référence comprises). */
data class LabValue(
    val id: Long = 0,
    /** [Analyte.code], ou « x:nom » pour une analyse que Médifiche ne connaît pas. */
    val code: String,
    val name: String,
    val value: Double,
    /** "", "<" ou ">" : « < 4,0 » (sous ce que l'appareil sait mesurer). */
    val op: String = "",
    val unit: String = "",
    val low: Double? = null,
    val high: Double? = null,
    /** Lecture d'image où une virgule a pu se perdre : à vérifier. Jamais enregistré, ôté dès que la valeur est corrigée. */
    val check: Boolean = false,
) {
    val analyte: Analyte? get() = Catalog[code]
    val label: String get() = analyte?.label ?: name

    /** Position par rapport aux valeurs de référence imprimées par le laboratoire ; null s'il n'y en a pas (ou si on ne peut pas trancher). */
    val state: State? get() = when {
        low == null && high == null -> null
        op == "<" -> when { low != null && value <= low -> State.LOW; high == null || value <= high -> State.IN; else -> null }
        op == ">" -> when { high != null && value >= high -> State.HIGH; low == null || value >= low -> State.IN; else -> null }
        high != null && value > high -> State.HIGH
        low != null && value < low -> State.LOW
        else -> State.IN
    }

    /** Valeur et bornes dans l'unité commune de l'analyse ; null si l'unité n'est pas convertible (jamais comparée alors). */
    fun common(): Common? {
        val a = analyte ?: return Common(value, low, high, unit)
        val v = a.toCanonical(value, unit) ?: return null
        return Common(v, low?.let { a.toCanonical(it, unit) }, high?.let { a.toCanonical(it, unit) }, a.unit)
    }

    /** « 1,28 g/L », « < 4 mg/L ». */
    fun text(): String = (if (op.isEmpty()) "" else "$op ") + num(value) + (if (unit.isEmpty()) "" else " " + unit.replace("/mm3", "/mm³"))
    fun rangeText(): String = when {
        low != null && high != null -> "${num(low)} à ${num(high)}"
        high != null -> "moins de ${num(high)}"
        low != null -> "plus de ${num(low)}"
        else -> ""
    }

    /** Lecture à vérifier : valeur impossible, ou unité inattendue. */
    val doubtful: Boolean get() = check || analyte?.let { a -> common()?.let { it.value !in a.plausible } ?: true } == true
}

/** Nombre tel qu'on l'écrit en français, sans arrondir ce que le laboratoire a imprimé (3 décimales au plus). */
fun num(v: Double): String {
    val t = java.math.BigDecimal(v).setScale(if (kotlin.math.abs(v) >= 1000) 0 else 3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
    val int = t.substringBefore(',')
    return if (int.length <= 4) t else int.reversed().chunked(3).joinToString("\u202F").reversed() + t.substring(int.length)
}

enum class State { LOW, IN, HIGH }
data class Common(val value: Double, val low: Double?, val high: Double?, val unit: String)
