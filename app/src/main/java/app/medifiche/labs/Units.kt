package app.medifiche.labs

/** Unités des laboratoires français, écrites de bien des façons (« 10^9/L », « Giga/L », « 10³/mm³ »…), ramenées à une seule. */
object Units {
    private const val L = """\s?/\s?"""
    private const val EXP = """10\s?[\^*x]?\s?(?:12|9|6|3|¹²|⁹|⁶|³)"""

    /** Une unité, telle qu'écrite dans un compte rendu. Les plus longues d'abord. */
    const val PATTERN = "(?:" +
        """m[lL]${L}min(?:${L}1[.,]73\s?(?:m\s?[²2]?)?)?""" +
        """|(?:mmol|[µμu]mol|nmol|pmol)${L}(?:24\s?h|mol|[lL](?![a-z]))""" +
        """|mg${L}(?:mmol|g(?![a-zA-Z]))""" +
        """|(?:mg|g)${L}24\s?h""" +
        """|g${L}100\s?m[lL]|(?:[µμu]g|mg|ng|pg|g|G)${L}(?:d[lL]|m[lL]|[lL])""" +
        """|(?:[µμu]|m|k)?(?:UI|U|ui|IU)${L}(?:m[lL]|[lL])""" +
        """|(?:[Gg]iga|GIGA|[Tt][eé]ra|TERA|T)${L}[lL]""" +
        """|$EXP$L(?:[lL]|mm\s?[3³]|[µμu][lL])""" +
        """|(?:M|millions?)${L}mm\s?[3³]|/\s?mm\s?[3³]|/\s?[µμu][lL]""" +
        """|mEq${L}[lL]|mm${L}h|mm|fl|f[lL]|FL|[µμu]m?\s?[3³]|pg|%|sec(?:ondes?)?\.?|s""" +
        """)(?![\p{L}\d])"""

    private val exponents = mapOf("¹²" to "12", "⁹" to "9", "⁶" to "6", "³" to "3")

    /** Forme unique d'une unité ; « G » (giga) et « g » (gramme) restent distincts. */
    fun norm(raw: String): String {
        var s = raw.trim().trimEnd('.').replace('μ', 'µ').replace(Regex("\\s+"), "")
        if (s.startsWith("umol") || s.startsWith("ug") || s.startsWith("uU") || s == "u3" || s == "/uL" || s == "/ul") s = s.replaceFirst('u', 'µ')
        val l = s.lowercase()
        return when {
            l.startsWith("ml/min") -> "mL/min"
            s == "G/L" || s == "G/l" || l == "giga/l" -> "G/L"
            s == "T/L" || s == "T/l" || l == "tera/l" || l == "téra/l" -> "T/L"
            l.startsWith("10") && '/' in l -> {
                val exp = exponents.entries.firstOrNull { it.key in l.substringBefore('/') }?.value
                    ?: Regex("""^10[\^*x]?(\d+)""").find(l)?.groupValues?.get(1).orEmpty()
                val perLitre = l.substringAfter('/') == "l"
                when {
                    perLitre && exp == "9" || !perLitre && exp == "3" -> "G/L"
                    perLitre && exp == "12" || !perLitre && exp == "6" -> "T/L"
                    else -> s
                }
            }
            l == "m/mm3" || l == "m/mm³" || l.startsWith("million") -> "T/L"
            l == "/mm3" || l == "/mm³" || l == "/µl" -> "/mm3"
            l == "g/dl" || l == "g/100ml" -> "g/dL"
            l == "g/l" -> "g/L"
            l == "mg/dl" -> "mg/dL"; l == "mg/l" -> "mg/L"
            l == "µg/dl" -> "µg/dL"; l == "µg/l" || l == "ng/ml" -> "µg/L"
            l == "ng/l" || l == "pg/ml" -> "ng/L"; l == "ng/dl" -> "ng/dL"
            l == "mmol/l" || l == "meq/l" -> "mmol/L"
            l == "µmol/l" -> "µmol/L"; l == "nmol/l" -> "nmol/L"; l == "pmol/l" -> "pmol/L"; l == "mmol/mol" -> "mmol/mol"
            // 1 mUI/L = 1 µUI/mL
            l == "mui/l" || l == "mu/l" || l == "miu/l" || l == "µui/ml" || l == "µu/ml" || l == "µiu/ml" -> "mUI/L"
            l == "ui/l" || l == "u/l" || l == "iu/l" -> "UI/L"
            l == "ui/ml" || l == "u/ml" || l == "ku/l" || l == "kui/l" || l == "iu/ml" -> "kUI/L"
            l == "fl" || l == "µ3" || l == "µ³" || l == "µm3" || l == "µm³" -> "fL"
            l == "pg" -> "pg"; l == "%" -> "%"
            l == "mm" || l == "mm/h" -> "mm"
            l.startsWith("s") -> "s"
            else -> s
        }
    }
}
