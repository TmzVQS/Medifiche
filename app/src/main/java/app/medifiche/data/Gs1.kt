package app.medifiche.data

import java.time.LocalDate
import java.time.YearMonth

/**
 * Contenu du code Datamatrix d'une boîte de médicament (norme GS1, obligatoire en Europe depuis 2019) :
 * code produit (GTIN, qui contient le CIP13 en France), date de péremption, lot et numéro de série.
 * Lit aussi un code-barres EAN-13 (anciennes boîtes) ou un CIP13 / CIP7 tapé à la main.
 */
data class BoxCode(
    val cip13: String = "",
    val gtin: String = "",
    val cip7: String = "",
    val expiry: LocalDate? = null,
    val lot: String = "",
    val serial: String = "",
) {
    val isEmpty: Boolean get() = cip13.isEmpty() && cip7.isEmpty() && gtin.isEmpty()
}

object Gs1 {
    private const val GS = '\u001D'

    /** Longueur fixe des identifiants d'application (AI) à 2 chiffres les plus courants. */
    private val fixed = mapOf(
        "00" to 18, "01" to 14, "02" to 14, "11" to 6, "12" to 6, "13" to 6, "15" to 6, "16" to 6, "17" to 6, "20" to 2,
    )

    fun parse(raw: String): BoxCode? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        // Préfixe de symbologie (« ]d2 » = Datamatrix GS1, « ]C1 » = GS1-128, « ]Q3 » = QR GS1)
        if (s.length > 3 && s[0] == ']') s = s.substring(3)
        s = s.trimStart(GS)

        // Saisie à la main ou code-barres simple
        val digits = s.filter { it.isDigit() }
        if (digits == s) {
            when {
                s.length == 13 && s.startsWith("3400") -> return BoxCode(cip13 = s)
                s.length == 13 -> return BoxCode(gtin = s, cip13 = if (s.startsWith("34")) s else "")
                s.length == 7 -> return BoxCode(cip7 = s)
                s.length == 14 && s.startsWith("0") -> return BoxCode(gtin = s, cip13 = cipFromGtin(s))
            }
        }
        // Forme lisible « (01)03400930000000(17)280831(10)A12 »
        if (s.startsWith("(")) return parseBracketed(s)
        return parseRaw(s)
    }

    private fun parseBracketed(s: String): BoxCode? {
        val fields = Regex("""\((\d{2,4})\)([^(]*)""").findAll(s).associate { it.groupValues[1] to it.groupValues[2].trim() }
        return build(fields)
    }

    private fun parseRaw(s: String): BoxCode? {
        val fields = mutableMapOf<String, String>()
        var i = 0
        while (i < s.length) {
            if (s[i] == GS) { i++; continue }
            if (i + 2 > s.length) break
            val ai2 = s.substring(i, i + 2)
            if (!ai2.all { it.isDigit() }) return if (fields.isEmpty()) null else build(fields)
            val len = fixed[ai2]
            if (len != null) {
                if (i + 2 + len > s.length) break
                fields[ai2] = s.substring(i + 2, i + 2 + len)
                i += 2 + len
                continue
            }
            // AI de longueur variable : 2 chiffres (10, 21, 22, 30…) ou 3 / 4 chiffres (240, 710 à 715, 8xxx…)
            val aiLen = when {
                ai2 in listOf("10", "21", "22", "30", "37", "90", "91", "92", "93", "94", "95", "96", "97", "98", "99") -> 2
                ai2.startsWith("2") || ai2.startsWith("4") || ai2.startsWith("7") -> 3
                ai2.startsWith("3") || ai2.startsWith("8") -> 4
                else -> 2
            }
            if (i + aiLen > s.length) break
            val ai = s.substring(i, i + aiLen)
            var end = s.indexOf(GS, i + aiLen)
            if (end < 0) end = s.length
            fields[ai] = s.substring(i + aiLen, end)
            i = end + 1
        }
        return if (fields.isEmpty()) null else build(fields)
    }

    private fun build(f: Map<String, String>): BoxCode? {
        val gtin = f["01"].orEmpty()
        // Codes nationaux (710 Allemagne, 711 France autrefois, 714 Portugal…)
        val national = f["711"] ?: f["710"] ?: f["712"] ?: f["713"] ?: f["714"] ?: ""
        val cip13 = when {
            gtin.length == 14 -> cipFromGtin(gtin)
            national.length == 13 && national.startsWith("3400") -> national
            else -> ""
        }
        val code = BoxCode(
            cip13 = cip13,
            gtin = gtin,
            expiry = f["17"]?.let(::date) ?: f["15"]?.let(::date),
            lot = f["10"].orEmpty(),
            serial = f["21"].orEmpty(),
        )
        return if (code.isEmpty && code.expiry == null) null else code
    }

    /** Le GTIN-14 d'un médicament français est « 0 » + CIP13. */
    fun cipFromGtin(gtin: String): String = if (gtin.length == 14 && gtin.startsWith("03400")) gtin.substring(1) else ""

    /** Date GS1 AAMMJJ ; « 00 » comme jour = dernier jour du mois. */
    fun date(s: String): LocalDate? {
        if (s.length != 6 || !s.all { it.isDigit() }) return null
        val y = 2000 + s.substring(0, 2).toInt()
        val m = s.substring(2, 4).toInt()
        val d = s.substring(4, 6).toInt()
        if (m !in 1..12) return null
        val ym = YearMonth.of(y, m)
        return if (d == 0) ym.atEndOfMonth() else runCatching { ym.atDay(d) }.getOrNull()
    }

    /** Vérifie la clé de contrôle d'un code EAN-13 / CIP13. */
    fun validEan13(s: String): Boolean {
        if (s.length != 13 || !s.all { it.isDigit() }) return false
        val sum = (0 until 12).sumOf { i -> (s[i] - '0') * if (i % 2 == 0) 1 else 3 }
        return (10 - sum % 10) % 10 == s[12] - '0'
    }
}
