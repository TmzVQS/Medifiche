package app.medifiche.labs

import java.time.LocalDate

/**
 * Lit le texte d'un compte rendu de laboratoire. Une ligne de texte par ligne imprimée, les colonnes séparées par une tabulation.
 * Rien n'est deviné : sans nombre, unité comprise et nom reconnu sur la même ligne (ou juste au-dessus), la ligne est laissée de côté.
 */
object LabParser {
    data class Result(
        val date: LocalDate?, val lab: String, val values: List<LabValue>,
        /** Date de naissance imprimée, pour savoir de qui il s'agit. */
        val birth: LocalDate?, val text: String,
    )

    private const val SP = "[ \\u00A0\\u202F]"
    private const val NUM = """(?<![\d.,/])(?:\d{1,3}(?:$SP\d{3}){1,2}(?![\d]|$SP\d{3}(?!\d))|\d+)(?:[.,]\d+)?(?![\d]|/\d)"""
    private const val LT = """(?:<\s?=?|≤|[Ii]nf(?:\.|[ée]rieure?s?)?\s?(?:ou [ée]gale?s?\s?)?(?:à|a)|[Mm]oins de)"""
    private const val GT = """(?:>\s?=?|≥|[Ss]up(?:\.|[ée]rieure?s?)?\s?(?:ou [ée]gale?s?\s?)?(?:à|a)|[Pp]lus de)"""
    private val unitRe = Regex(Units.PATTERN)
    /** « 4,28 à 5,79 », « (13,0 - 17,0) », « 0,74 g/L à 1,06 g/L ». */
    private val range = Regex("""($NUM)\s*(?:${Units.PATTERN})?\s*(?:à|a|-|–|—|et)\s*($NUM)""")
    private val oneSided = Regex("""($LT|$GT)\s*($NUM)""")
    private val number = Regex("""($LT|$GT)?\s*($NUM)""")
    /** Le même séparateur deux fois : « 4.00 - 11.00 » n'est pas le 4 novembre. */
    private val dates = Regex("""(?<![\d.,])(\d{1,2})\s?([/.-])\s?(\d{1,2})\s?\2\s?(\d{4}|\d{2})(?![\d.,])""")
    private val longDates = Regex("""(?<!\d)(\d{1,2})(?:er)?\s+(janvier|f[ée]vrier|mars|avril|mai|juin|juillet|ao[uû]t|septembre|octobre|novembre|d[ée]cembre)\s+(\d{4})""", RegexOption.IGNORE_CASE)
    /** Tirets typographiques et signe moins : « 4,00−11,00 ». */
    private val dashes = Regex("[\u2010-\u2015\u2212]")
    private val months = listOf("janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre")

    fun num(s: String): Double? = s.filter { it.isDigit() || it == ',' || it == '.' }.replace(',', '.').toDoubleOrNull()

    /** [image] : texte reconnu sur une photo ou un scan, où quelques lettres sont fausses. */
    fun parse(text: String, today: LocalDate = LocalDate.now(), image: Boolean = false): Result {
        val lines = text.replace(dashes, "-").lines().map { it.trim(' ', '\u00A0', '\r') }.filter { it.isNotBlank() }
        val birth = birthDate(lines)
        return Result(sampleDate(lines, birth, today), labName(lines), values(lines, image), birth, text)
    }

    // ------------------------------------------------------------------ Résultats

    /** Titres de partie : dans les urines, « Glucose » et « Leucocytes » ne sont pas ceux du sang. */
    private val urineHead = Regex("""\b(urines?|urinaires?|ecbu|cytobacteriologi\w*|bandelette|coproculture|selles|spermogramme|spermocytogramme|lcr|cephalo rachidien)\b""")
    private val bloodHead = Regex("""\b(hematologie|hemogramme|numeration|biochimie|chimie|sang|serum|serique|plasma|hormonologie|hormones|immunologie|hemostase|coagulation|endocrinologie|bilan (?:lipidique|hepatique|martial|thyroidien|renal)|vitamines|proteines specifiques|marqueurs)\b""")
    /** Phrases de commentaire : seuils, objectifs, recommandations… jamais des résultats. */
    private val comment = Regex("""\b(objectifs?|cibles?|risques?|recommand\w*|patients?|seuils?|interpretation|si |selon l|ans\b|grossesse|trimestre|semaines|commentaires?|prelevement|preleve|page|tel|fax|adeli|rpps|normes? de|stade|carence|insuffisance|deficit|suffisan\w*|modere\w*|severe)""")

    private fun values(lines: List<String>, image: Boolean): List<LabValue> {
        val out = LinkedHashMap<String, LabValue>()
        var urine = false
        var pending: Analyte? = null
        var ttl = 0
        for (raw in lines) {
            val line = stripDates(raw)
            val flat = Catalog.flat(line)
            val hasDigit = line.any { it.isDigit() }
            if (!hasDigit) {
                if (urineHead.containsMatchIn(flat)) urine = true
                else if (urine && bloodHead.containsMatchIn(flat)) urine = false
            }
            val hit = Catalog.find(flat) ?: if (image && hasDigit) Catalog.findBlurred(flat) else null
            if (hit != null) {
                val (found, end) = hit
                val rest = flat.substring(end)
                val beforeNumber = rest.takeWhile { !it.isDigit() }
                val inUrine = urine || urineHead.containsMatchIn(beforeNumber)
                // « Albumine » dans les urines est une autre analyse que celle du sang ; le reste des urines est laissé de côté
                val a = when {
                    found.urine -> found
                    inUrine && found.code == "albumin" -> Catalog["ualb"]!!
                    inUrine -> null
                    else -> found
                }
                pending = null
                if (a == null) continue
                val v = read(line.substring(end), a, image)
                when {
                    // « LDL < 1,0 g/L si risque élevé » : un objectif, pas un résultat
                    v != null && v.op.isNotEmpty() && comment.containsMatchIn(flat) -> Unit
                    v != null -> if (a.code !in out) out[a.code] = v
                    // « CA 19-9 … U/mL » n'est pas le calcium : une unité étrangère à cette analyse en désigne une autre
                    numbers(line.substring(end)).first.any { it.unit.isNotEmpty() && it.unit != "%" } ->
                        if (!comment.containsMatchIn(flat)) unknown(line)?.let { if (it.code !in out) out[it.code] = it }
                    // Nom seul (la méthode est entre parenthèses) : le résultat est sur une des lignes suivantes
                    !comment.containsMatchIn(beforeNumber) -> { pending = a; ttl = 3 }
                }
                continue
            }
            val isComment = comment.containsMatchIn(flat)
            val waiting = pending
            if (waiting != null) {
                val v = if (isComment) null else read(line, waiting, image)
                if (v != null) { if (waiting.code !in out) out[waiting.code] = v; pending = null; continue }
                if (--ttl <= 0) pending = null
            }
            // Sur une image, un nom inconnu est souvent un nom mal lu : toujours à vérifier
            if (hasDigit && !urine && !isComment) unknown(line)?.let { if (it.code !in out) out[it.code] = it.copy(check = image) }
        }
        return out.values.toList()
    }

    private class Num(val at: IntRange, val value: Double, val op: String, val unit: String, val unitEnd: Int)

    /** Nombres de la ligne qui ne sont pas des bornes « a à b », avec l'unité qui les suit. */
    private fun numbers(line: String): Pair<List<Num>, List<IntRange>> {
        val ranges = range.findAll(line).map { it.range }.toList()
        val nums = number.findAll(line).filter { m -> ranges.none { m.range.first in it || m.range.last in it } }.mapNotNull { m ->
            val v = num(m.groupValues[2]) ?: return@mapNotNull null
            var i = m.range.last + 1
            while (i < line.length && (line[i].isWhitespace() || line[i] == '\u00A0' || line[i] == '\u202F' || line[i] == '*')) i++
            val u = unitRe.matchAt(line, i)
            Num(m.range, v, op(m.groupValues[1]), u?.let { Units.norm(it.value) }.orEmpty(), (u?.range?.last ?: m.range.last) + 1)
        }.toList()
        return nums to ranges
    }

    private fun op(s: String) = when { s.isBlank() -> ""; Regex("^$LT").containsMatchIn(s.trim()) -> "<"; else -> ">" }

    /** Résultat de l'analyse [a] dans la suite de sa ligne ; null si aucun nombre n'a une unité qui lui convient. */
    private fun read(line: String, a: Analyte, image: Boolean): LabValue? {
        val (nums, ranges) = numbers(line)
        if (nums.isEmpty()) return null
        var n: Num? = null
        var unit = ""
        if (a.unitless) n = nums.firstOrNull { it.unit.isEmpty() }
        else {
            nums.firstOrNull { it.unit.isNotEmpty() && a.toCanonical(it.value, it.unit) != null }?.let { n = it; unit = a.accept(it.unit) ?: it.unit }
            // Unité dans sa propre colonne, après les valeurs de référence
            if (n == null) unitRe.findAll(line).map { it to Units.norm(it.value) }.firstOrNull { (m, u) -> a.toCanonical(1.0, u) != null && (m.range.first == 0 || !line[m.range.first - 1].isLetter()) }
                ?.let { (m, u) -> n = nums.firstOrNull { it.unit.isEmpty() && it.at.first < m.range.first }; unit = a.accept(u) ?: u }
        }
        // Image : « gl », « mgil », « mUVL ». Seulement une unité que cette analyse accepte, et une seule possible
        if (n == null && image) nums.firstOrNull()?.let { first ->
            blurredUnit(line.substring(first.at.last + 1), a, first.value)?.let { u -> n = first; unit = u }
        }
        val r = n ?: return null
        val (lo, hi) = bounds(line, r, nums, ranges)
        return LabValue(code = a.code, name = a.label, value = r.value, op = r.op, unit = unit, low = lo, high = hi, check = image && commaLost(r.value, line.substring(r.at.first, r.at.last + 1), lo, hi, a, unit))
    }

    private fun blurredUnit(after: String, a: Analyte, v: Double): String? {
        fun flat(s: String) = s.lowercase().replace('{', 'f').replace("é", "e").filter { it.isLetterOrDigit() || it == '%' || it == 'µ' }
        // La barre de « g/L » lue comme un 1, un i ou un point ; le L final lu comme un t
        val token = flat(after.trimStart(' ', '\t', '*').takeWhile { !it.isWhitespace() }.replace(Regex("""(?<=\p{L})[1|!.,](?=\p{L})"""), "").replace(Regex("""(?<=[gG])[t1|!]$"""), "l"))
        if (token.isEmpty() || token[0].isDigit()) return null
        val names = a.units.keys.flatMap { u -> listOf(u to u) + when (u) { "G/L" -> listOf(u to "giga/l"); "T/L" -> listOf(u to "tera/l"); else -> emptyList() } }
        val near = names.map { (u, n) -> u to Catalog.distance(token, flat(n)).let { d -> if (d == 0) 0 else if (flat(n).length >= 3 && d == 1) 1 else 9 } }.filter { it.second <= 1 }
        val best = near.minOfOrNull { it.second } ?: return null
        val units = near.filter { it.second == best }.map { it.first }.distinct().filter { u -> best == 0 || a.toCanonical(v, u)?.let { it in a.plausible } == true }
        return units.singleOrNull()
    }

    /** Résultat sans virgule alors que ses bornes en ont une, ou borne impossible : la virgule a pu disparaître à la lecture. */
    private fun commaLost(v: Double, printed: String, lo: Double?, hi: Double?, a: Analyte, unit: String): Boolean {
        val bounds = listOfNotNull(lo, hi)
        if (printed.none { it == ',' || it == '.' } && (a.decimals > 0 && bounds.isEmpty() && v != 0.0 || bounds.any { it % 1.0 != 0.0 })) return true
        return bounds.any { b -> a.toCanonical(b, unit)?.let { it > a.plausible.endInclusive } == true }
    }

    /** Valeurs de référence : les premières bornes écrites après le résultat, et avant un autre résultat avec unité. */
    private fun bounds(line: String, r: Num, nums: List<Num>, ranges: List<IntRange>): Pair<Double?, Double?> {
        val next = nums.firstOrNull { it.at.first >= maxOf(r.unitEnd, r.at.last + 1) && it.unit.isNotEmpty() && it.op.isEmpty() }?.at?.first ?: line.length
        ranges.firstOrNull { it.first >= r.at.last && it.first < next }?.let { at ->
            val m = range.matchAt(line, at.first)
            val lo = m?.let { num(it.groupValues[1]) }; val hi = m?.let { num(it.groupValues[2]) }
            if (lo != null && hi != null && lo < hi) return lo to hi
        }
        oneSided.findAll(line, r.unitEnd.coerceAtMost(line.length)).firstOrNull { it.range.first < next }?.let { m ->
            val v = num(m.groupValues[2])
            return if (op(m.groupValues[1]) == "<") null to v else v to null
        }
        return null to null
    }

    /** Analyse inconnue de Médifiche : gardée si la ligne est sans ambiguïté (nom, résultat avec unité, valeurs de référence). */
    private fun unknown(line: String): LabValue? {
        val (nums, ranges) = numbers(line)
        val r = nums.firstOrNull { it.unit.isNotEmpty() } ?: return null
        val name = line.substring(0, r.at.first).replace('\t', ' ').replace(Regex("""\([^)]*\)?|[.:*_]{2,}|[:*]"""), " ").replace(Regex(" +"), " ").trim(' ', '-', '.', '–')
        if (name.count { it.isLetter() } < 2 || name.length > 60 || !name.first().isLetterOrDigit() || name.first().isLowerCase()) return null
        val (lo, hi) = bounds(line, r, nums, ranges)
        if (lo == null && hi == null) return null
        return LabValue(code = "x:" + Catalog.flat(name).trim().replace(Regex(" +"), " "), name = name.lowercase().replaceFirstChar { it.uppercase() },
            value = r.value, op = r.op, unit = r.unit, low = lo, high = hi)
    }

    // ------------------------------------------------------------------ Date, laboratoire

    private fun stripDates(s: String) = longDates.replace(dates.replace(s) { " ".repeat(it.value.length) }) { " ".repeat(it.value.length) }

    private fun datesIn(s: String): List<Pair<Int, LocalDate>> {
        val a = dates.findAll(s).mapNotNull { m ->
            val (d, _, mo, y) = m.destructured
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            runCatching { m.range.first to LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()
        }
        val b = longDates.findAll(s).mapNotNull { m ->
            val (d, mo, y) = m.destructured
            runCatching { m.range.first to LocalDate.of(y.toInt(), months.indexOf(Catalog.flat(mo)) + 1, d.toInt()) }.getOrNull()
        }
        return (a + b).sortedBy { it.first }.toList()
    }

    private val birthWords = Regex("""\b(nee? ?(?:e )?le|ne e le|date de naissance|naissance|ddn|d d n)\b""")

    private fun birthDate(lines: List<String>): LocalDate? {
        for ((i, l) in lines.withIndex()) {
            val m = birthWords.find(Catalog.flat(l)) ?: continue
            datesIn(l).firstOrNull { it.first >= m.range.first }?.let { return it.second }
            lines.getOrNull(i + 1)?.let { n -> datesIn(n).firstOrNull()?.let { return it.second } }
        }
        return null
    }

    /** Date de la prise de sang : « prélevé le » d'abord, puis l'enregistrement du dossier, puis l'édition. */
    private val dateWords = listOf(
        Regex("""\b(preleve\w*|prelevements?)\b"""), Regex("""\b(dossier|demande|enregistre\w*|recu\w*|reception|examens? du|visite)\b"""),
        Regex("""\b(edite\w*|edition|imprime\w*|valide\w*|compte rendu)\b"""),
    )

    private fun sampleDate(lines: List<String>, birth: LocalDate?, today: LocalDate): LocalDate? {
        fun ok(d: LocalDate) = d != birth && !d.isAfter(today) && d.year >= 1980
        for (w in dateWords) for ((i, l) in lines.withIndex()) {
            val m = w.find(Catalog.flat(l)) ?: continue
            datesIn(l).firstOrNull { it.first > m.range.first && ok(it.second) }?.let { return it.second }
            // Étiquette au-dessus de la date
            if (datesIn(l).isEmpty()) lines.getOrNull(i + 1)?.takeIf { !birthWords.containsMatchIn(Catalog.flat(it)) }
                ?.let { n -> datesIn(n).firstOrNull { ok(it.second) }?.let { return it.second } }
        }
        // Une seule date plausible dans tout le document : c'est elle ; sinon on demande
        return lines.filter { !birthWords.containsMatchIn(Catalog.flat(it)) }.flatMap { datesIn(it) }.map { it.second }.filter(::ok).distinct().singleOrNull()
    }

    private val brands = listOf("Biogroup", "Cerballiance", "Inovie", "Synlab", "Eurofins", "Unilabs", "Labosud", "Bioclinic", "Dynabio", "Novescia", "LxBIO",
        "Biofusion", "Laborizon", "Dyomedea", "Neolab", "Ouilab", "Bio-Evolution", "Oriade", "Noviale", "Biolam", "Medilys", "Labazur", "Cerba", "Biomnis")

    private fun labName(lines: List<String>): String {
        val all = lines.joinToString("\n") { Catalog.flat(it) }
        brands.firstOrNull { Regex("\\b" + Catalog.flat(it).trim() + "\\b").containsMatchIn(all) }?.let { return it }
        return lines.take(25).firstOrNull { l -> Regex("""\b(laboratoires?|lbm|centre hospitalier|hopital|chu)\b""").containsMatchIn(Catalog.flat(l)) && l.length < 90 }
            ?.replace('\t', ' ')?.replace(Regex(" +"), " ")?.trim()?.take(60).orEmpty()
    }

    // ------------------------------------------------------------------ De qui s'agit-il ?

    /** La personne du compte rendu, d'après sa date de naissance puis son prénom ; null si rien ne permet de le dire. */
    fun <T> whose(r: Result, people: List<T>, name: (T) -> String, birth: (T) -> LocalDate?): T? {
        if (r.birth != null) people.filter { birth(it) == r.birth }.let { l -> if (l.size == 1) return l[0] }
        val words = Catalog.flat(r.text).split(Regex("\\s+")).toSet()
        val hits = people.filter { p ->
            // Une autre date de naissance est imprimée : ce n'est pas cette personne
            if (r.birth != null && birth(p) != null) return@filter false
            val first = Catalog.flat(name(p)).trim().split(' ').firstOrNull().orEmpty()
            first.length >= 3 && first in words
        }
        return hits.singleOrNull()
    }
}
