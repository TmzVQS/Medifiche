package app.medifiche.data

import java.time.LocalDate
import java.time.YearMonth

/**
 * Ce qui est écrit en clair à côté du Datamatrix (PC, SN, Lot, EXP), pour les boîtes dont le code ne se lit pas.
 * Reçoit le texte brut de la reconnaissance de caractères. Pur Kotlin.
 */
object BoxText {
    private const val SEP = """[\s:.;,)\]=-]*"""
    private val lotLabel = Regex("""(?<![A-Za-z0-9])(?:N[°ºo]\s*(?:de\s*)?)?(?:L[O0]T|BATCH|BN|CH\.?-?\s?B\.?)(?![A-Za-z])$SEP""", RegexOption.IGNORE_CASE)
    private val serialLabel = Regex("""(?<![A-Za-z0-9])(?:S/?N|NS)(?![A-Za-z])$SEP""", RegexOption.IGNORE_CASE)
    private val expiryLabel = Regex("""(?<![A-Za-z0-9])(?:EXP(?:IRY|\.?\s?DATE)?|P[ÉE]R(?:EMPTION|\.)?|PÉREMPTION|UTILISER AVANT(?: LE| FIN)?|VERW\.?\s?BIS)(?![A-Za-z])$SEP""", RegexOption.IGNORE_CASE)
    private val productLabel = Regex("""(?<![A-Za-z0-9])(?:PC|GTIN|CIP(?:\s?13)?)(?![A-Za-z])$SEP""", RegexOption.IGNORE_CASE)
    private val otherLabels = listOf(lotLabel, serialLabel, expiryLabel, productLabel, Regex("""(?<![A-Za-z0-9])(?:FAB|MFG|MFD)(?![A-Za-z])""", RegexOption.IGNORE_CASE))

    private val value = Regex("""^[A-Za-z0-9][A-Za-z0-9/-]{2,19}""")
    private val french = Regex("""3400\d{9}""")

    fun parse(text: String): BoxCode? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val gtin = product(lines)
        val code = BoxCode(
            cip13 = Gs1.cipFromGtin(gtin), gtin = gtin,
            expiry = after(lines, expiryLabel) { date(it) },
            lot = after(lines, lotLabel) { token(it, 3) }.orEmpty(),
            serial = after(lines, serialLabel) { token(it, 6) }.orEmpty(),
        )
        return code.takeIf { !it.isEmpty || it.expiry != null || it.lot.isNotEmpty() }
    }

    /** Code produit sur 14 chiffres, ou vide. La clé de contrôle écarte un chiffre mal lu. */
    private fun product(lines: List<String>): String {
        for (l in lines) {
            val d = digits(l)
            // Un CIP13 français se reconnaît tout seul, même si « PC » est mal lu
            french.findAll(d).map { it.value }.firstOrNull(Gs1::validEan13)?.let { return "0$it" }
        }
        // Boîte étrangère : seulement juste après « PC »
        return after(lines, productLabel) { rest -> Regex("""^\d{14}(?!\d)""").find(digits(rest))?.value?.takeIf(::validGtin14) }.orEmpty()
    }

    /** Chiffres souvent pris pour des lettres, espaces retirés. */
    private fun digits(s: String): String = buildString {
        for (ch in s) when (ch) {
            'O', 'o', 'Q', 'D' -> append('0')
            'I', 'l', '|', '!' -> append('1')
            'Z' -> append('2')
            'S' -> append('5')
            'B' -> append('8')
            ' ', '\t' -> {}
            else -> append(ch)
        }
    }

    internal fun validGtin14(s: String): Boolean {
        if (s.length != 14 || !s.all(Char::isDigit)) return false
        val sum = (0 until 13).sumOf { i -> (s[i] - '0') * if (i % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10 == s[13] - '0'
    }

    /** Ce qui suit l'étiquette sur sa ligne ou, si elle est seule, au début de la ligne d'après. */
    private fun <T : Any> after(lines: List<String>, label: Regex, read: (String) -> T?): T? {
        for ((i, l) in lines.withIndex()) for (m in label.findAll(l)) {
            val rest = l.substring(m.range.last + 1)
            if (rest.isNotBlank()) { read(rest)?.let { return it }; continue }
            val next = lines.getOrNull(i + 1) ?: continue
            // La ligne d'après porte sa propre étiquette : ce n'est pas la valeur cherchée
            if (otherLabels.none { it.find(next)?.range?.first == 0 }) read(next)?.let { return it }
        }
        return null
    }

    private fun token(s: String, min: Int): String? =
        value.find(s)?.value?.trimEnd('-', '/')?.takeIf { v -> v.length >= min && v.any(Char::isDigit) && !Regex("""\d{1,2}[/-]\d{2,4}""").matches(v) }

    private val months = listOf(
        listOf("JAN"), listOf("FEB", "FEV", "FÉV"), listOf("MAR"), listOf("APR", "AVR"), listOf("MAY", "MAI"), listOf("JUN", "JUIN"),
        listOf("JUL", "JUIL"), listOf("AUG", "AOU", "AOÛ"), listOf("SEP"), listOf("OCT", "OKT"), listOf("NOV"), listOf("DEC", "DÉC", "DEZ"),
    )

    /** Date au début du texte ; sans jour, le dernier jour du mois. */
    internal fun date(s: String): LocalDate? {
        val sep = """\s?[/.\s-]\s?"""
        fun n(m: MatchResult, i: Int) = m.groupValues[i].toInt()
        Regex("""^(\d{2})$sep(\d{2})$sep(20\d{2})(?!\d)""").find(s)?.let { return day(n(it, 3), n(it, 2), n(it, 1)) }
        Regex("""^(20\d{2})$sep(\d{2})$sep(\d{2})(?!\d)""").find(s)?.let { return day(n(it, 1), n(it, 2), n(it, 3)) }
        Regex("""^(\d{2})$sep(20\d{2})(?!\d)""").find(s)?.let { return day(n(it, 2), n(it, 1), 0) }
        Regex("""^(20\d{2})$sep(\d{2})(?!\d)""").find(s)?.let { return day(n(it, 1), n(it, 2), 0) }
        // Trois groupes de deux chiffres : l'ordre n'est pas certain, rien n'est deviné
        if (Regex("""^\d{2}$sep\d{2}$sep\d{2}(?!\d)""").containsMatchIn(s)) return null
        // « 03 20 » peut être le début de « 03 2029 » : année courte seulement avec un vrai séparateur
        Regex("""^(\d{2})\s?[/.-]\s?(\d{2})(?!\d)""").find(s)?.let { return day(2000 + n(it, 2), n(it, 1), 0) }
        Regex("""^(?:(\d{2})$sep)?(\p{L}{3,9})\.?\s?[/.-]?\s?(20\d{2})(?!\d)""").find(s)?.let { m ->
            val month = months.indexOfFirst { names -> names.any { m.groupValues[2].uppercase().startsWith(it) } } + 1
            return day(n(m, 3), month, m.groupValues[1].toIntOrNull() ?: 0)
        }
        return null
    }

    private fun day(y: Int, m: Int, d: Int): LocalDate? {
        if (y !in 2015..2045 || m !in 1..12) return null
        val ym = YearMonth.of(y, m)
        return if (d == 0) ym.atEndOfMonth() else runCatching { ym.atDay(d) }.getOrNull()
    }
}

/** Réunit plusieurs lectures de la même boîte : une valeur n'est retenue que si elle a été lue deux fois à l'identique. */
class BoxVotes {
    private val gtin = HashMap<String, Int>()
    private val lot = HashMap<String, Int>()
    private val serial = HashMap<String, Int>()
    private val expiry = HashMap<LocalDate, Int>()
    private var empty = 0
    private var noProduct = 0

    fun add(c: BoxCode?): BoxCode {
        if (c == null) {
            // Plus rien de lisible depuis un moment : la boîte a pu changer
            if (++empty >= 6) clear()
            return result()
        }
        empty = 0
        val now = best(gtin)
        if (now != null && c.gtin.isNotEmpty() && c.gtin != now) clear()
        // Un autre lot, ou des lignes lues sans revoir le code produit : ce code peut être celui de la boîte d'avant
        val other = best(lot)
        if (c.gtin.isNotEmpty()) { gtin.merge(c.gtin, 1, Int::plus); noProduct = 0 }
        else if (++noProduct >= 6 || other != null && c.lot.isNotEmpty() && c.lot != other) gtin.clear()
        if (c.lot.isNotEmpty()) lot.merge(c.lot, 1, Int::plus)
        if (c.serial.isNotEmpty()) serial.merge(c.serial, 1, Int::plus)
        c.expiry?.let { expiry.merge(it, 1, Int::plus) }
        return result()
    }

    private fun clear() { gtin.clear(); lot.clear(); serial.clear(); expiry.clear(); empty = 0; noProduct = 0 }

    /** La valeur la plus lue ; à égalité, aucune. */
    private fun <T> best(m: Map<T, Int>): T? {
        val top = m.maxByOrNull { it.value }?.takeIf { it.value >= 2 } ?: return null
        return top.key.takeIf { m.count { it.value == top.value } == 1 }
    }

    private fun result(): BoxCode {
        val g = best(gtin).orEmpty()
        return BoxCode(cip13 = Gs1.cipFromGtin(g), gtin = g, expiry = best(expiry), lot = best(lot).orEmpty(), serial = best(serial).orEmpty())
    }
}
