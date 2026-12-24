package app.medifiche.rx

import java.time.LocalDate

/** Une ligne lue. [top] et [bottom] : sa place dans la page (0 à 1). [sure] : lue deux fois avec les mêmes chiffres et les mêmes lettres. */
data class RxLine(val text: String, val page: Int = 0, val top: Float = 0f, val bottom: Float = 0f, val sure: Boolean = true, val left: Float = 0f, val right: Float = 1f)

/** Un médicament de l'ordonnance, avec tout ce qui a été lu, compris ou non. */
class RxItem(val lines: List<RxLine>, val head: String, val dosage: String, val match: RxDrugs.Match, val posology: Posology, val extraDoubts: List<String> = emptyList()) {
    val text get() = lines.joinToString("\n") { it.text.replace('\t', ' ') }
    val page get() = lines.first().page
    val doubts: List<String> get() = (extraDoubts + match.doubts + posology.doubts).distinct()
    val ready get() = match.sure && posology.understood
}

class RxResult(val items: List<RxItem>, /** Lignes qui ne sont ni l'en-tête ni un médicament reconnu : montrées, jamais oubliées. */ val leftover: List<RxLine>,
    val date: LocalDate?, val birth: LocalDate?, val prescriber: String)

/** Découpe une ordonnance en médicaments. */
object RxParser {
    private val DATE = Regex("(?<!\\d)(\\d{1,2})\\s?[/.-]\\s?(\\d{1,2})\\s?[/.-]\\s?((?:19|20)\\d{2}|\\d{2})(?!\\d)")
    private val months = listOf("janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre", "novembre", "decembre")
    private val LONG_DATE = Regex("(?<!\\d)(\\d{1,2})(?:er)? (${months.joinToString("|")}) ((?:19|20)\\d{2})")

    fun date(s: String): LocalDate? {
        val t = Posology.clean(s)
        LONG_DATE.find(t)?.destructured?.let { (d, m, y) -> return runCatching { LocalDate.of(y.toInt(), months.indexOf(m) + 1, d.toInt()) }.getOrNull() }
        return DATE.find(t)?.destructured?.let { (d, m, y) -> runCatching { LocalDate.of(if (y.length == 2) 2000 + y.toInt() else y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }
    }

    private val BIRTH = Regex("\\b(?:nee?(?:\\(e\\))? le|ne\\(e\\) le|date de naissance|ddn|naissance)(?![a-z])")
    private val HEADER = Regex("^(?:le |la )?(?:dr|docteur|pr|professeur|mme|mr|m\\.|monsieur|madame|mlle|enfant|nom|prenoms?|patiente?|tel|telephone|fax|portable|e-?mail|courriel|site|rue|avenue|av\\.|bd|boulevard|place|allee|chemin|route|cabinet|centre|" +
        "hopital|clinique|maison|service|rpps|adeli|finess|n° ?(?:rpps|finess|adeli|am)|siret|cpam|ordonnance|prescriptions?|identification|medecin|medecine|specialiste|chirurgien|diplome|ancien|consultations?|sur rendez|page|poids|taille|age|sexe|ins|" +
        "n° ?(?:ss|secu|securite|ins)|securite sociale|membre|conventionne|secteur|signature|date|fait|cachet|en cas d'urgence|urgences?|samu|nombre de|total|valable|articles?|duplicata|bizone|affection|cerfa)\\b")
    private val PLACE_DATE = Regex("^[a-z' -]{2,40},? (?:le )?(?:(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche) )?(?:${DATE.pattern}|${LONG_DATE.pattern})\\W*\\w?\\W*$")
    private val CODE = Regex("(?:\\d[ .]?){9,}|\\b\\d{5} [a-z]|@|www\\.|https?:|\\b\\d+,? (?:bis |ter )?(?:rue|avenue|av|bd|boulevard|place|allee|chemin|route|impasse)\\b")
    private val BULLET = Regex("^\\s*(?:[-•*·–—►▪●>+]+\\s*|\\(?\\d{1,2}\\s?[).°/-]+\\s+(?=\\D)|[^\\p{L}\\d\\s]{0,2}\\p{L}?\\)\\s*)")
    /** Une ligne de posologie qui commence par un mot aussi porté par un médicament ne doit pas ouvrir un nouveau médicament. */
    private val DOSE_START = Regex("^(?:\\d|un |une |deux |trois |quatre |demi|matin|midi|soir|si |en cas|pendant|prendre|a prendre|appliquer|instiller|injecter|inhaler|boire|avaler|ne |max|qsp|q\\.s|ar |a renouveler|renouveler|tous|toutes|le |la |les |au |avant|apres|pour |puis|sans|avec|voie|non |ns\\b|posologie|et |ou |arret|stop)")
    private val HEAD_FORM = Regex("[\\s,(]*(?:(?:comprim[eé]s?|cprs?\\b|cps?\\b|comp\\b|g[eé]lules?|capsules?|sachets?|suppositoires?|sirop|collyre|cr[eè]me|pommade|gel\\b|patchs?|pellicul[eé]s?|s[eé]cables?|quadris[eé]cables?|enrob[eé]s?|effervescente?s?|gastro-?\\s?r[eé]sistante?s?|" +
        "orodispersibles?|dispersibles?|solution|suspension|buvable|injectable|poudre|pour|granul[eé]s|lib[eé]ration|prolong[eé]e|modifi[eé]e|LP\\b|L\\.P\\.|en sachets?|nasale?|spray|inhalation|en|à|a|de|stylo|seringue|pr[eé]remplie?|voie orale)(?![a-z0-9])[\\s,.)]*)+", RegexOption.IGNORE_CASE)

    private fun first(s: String) = RxDrugs.words(s).firstOrNull().orEmpty()

    /** Cette ligne nomme-t-elle un médicament ? */
    private fun isDrug(raw: String, drugs: RxDrugs): Boolean {
        val s = raw.replace(BULLET, "")
        val t = Posology.clean(s)
        if (DOSE_START.containsMatchIn(t)) return false
        val w = first(s)
        if (w.length < 3) return false
        val opening = t.startsWith(w)
        if (opening && drugs.known(w)) return true
        // Un signe parasite devant le nom : le médicament ne doit pas se fondre dans le précédent
        if (RxDrugs.hasStrength(s) && RxDrugs.words(s).take(2).any { it.length >= 5 && drugs.known(it) }) return true
        // Nom mal lu ou absent de la base : le dosage, ou des majuscules suivies d'une forme, trahissent un médicament
        return opening && (RxDrugs.hasStrength(s) || drugs.empty && RxDrugs.form(s) != null || w.length >= 5 && s.take(w.length).let { h -> h == h.uppercase() } && (RxDrugs.form(s) != null || drugs.near(w).isNotEmpty()))
    }

    /** Sépare « DOLIPRANE 1000 mg cp » de la posologie écrite à la suite. */
    fun split(raw: String): Pair<String, String> {
        val s = raw.replace(BULLET, "").replace('\t', ' ').trim()
        var end = RxDrugs.strengthEnd(s)
        if (end < 0) end = Regex("[\\p{L}][\\p{L}0-9'’.-]*(?:\\s+(?!(?:un|une|demi|matin|midi|soir|si|en|pendant|prendre|appliquer|pour|le|la|au)\\b)[\\p{L}][\\p{L}0-9'’.-]*)*").matchAt(s, 0)?.range?.last?.plus(1) ?: s.length
        HEAD_FORM.matchAt(s, end)?.let { end += it.value.length }
        // Marque entre parenthèses : « PARACETAMOL 1 g (DOLIPRANE) »
        Regex("^\\s*\\([\\p{L} -]{3,40}\\)").find(s.substring(end))?.let { end += it.value.length; HEAD_FORM.matchAt(s, end)?.let { f -> end += f.value.length } }
        return s.substring(0, end).trim(' ', ',', ':', ';', '-') to s.substring(end).trim(' ', ',', ':', ';', '.', '-')
    }

    fun parse(lines: List<RxLine>, drugs: RxDrugs): RxResult {
        val items = ArrayList<MutableList<RxLine>>()
        val leftover = ArrayList<RxLine>()
        var date: LocalDate? = null; var birth: LocalDate? = null; var doctor = ""
        var open: MutableList<RxLine>? = null
        for (l in lines) {
            val t = Posology.clean(l.text)
            if (t.count { it.isLetterOrDigit() } < 2) continue
            val born = BIRTH.containsMatchIn(t)
            if (born && l.sure) birth = birth ?: date(t.substring(BIRTH.find(t)!!.range.first))
            val header = born || HEADER.containsMatchIn(t) || PLACE_DATE.containsMatchIn(t) || CODE.containsMatchIn(t) && !RxDrugs.hasStrength(l.text)
            if (header) {
                if (!born && date == null && l.sure) date = date(t)
                if (doctor.isEmpty() && l.sure) Regex("^(?:Dr|Docteur|DR|DOCTEUR)\\.?\\s+(\\p{L}[\\p{L} .'’-]{2,40})").find(l.text.trim())?.let { doctor = "Dr " + it.groupValues[1].trim() }
                open = null
                continue
            }
            if (isDrug(l.text, drugs)) { open = mutableListOf(l); items += open }
            else if (open != null) {
                // Page suivante : la suite d'un médicament n'y est pas supposée
                if (open.last().page != l.page) { open = null; leftover += l } else open += l
            } else leftover += l
        }
        val out = items.map { b -> item(b, drugs) }
        // Le même médicament deux fois : schéma en plusieurs lignes, ou double lecture
        val twice = out.groupBy { first(it.head) }.filter { it.value.size > 1 }.keys
        return RxResult(out.map { i -> if (first(i.head) in twice) RxItem(i.lines, i.head, i.dosage, i.match, i.posology.copy(doses = emptyList()), listOf("Ce médicament est écrit plusieurs fois sur l'ordonnance.")) else i },
            leftover, date, birth, doctor)
    }

    private fun item(b: List<RxLine>, drugs: RxDrugs): RxItem {
        var (head, rest) = split(b[0].text)
        // « PARACETAMOL (DOLIPRANE) 1000 mg » : la substance suffit, la parenthèse ne doit pas gêner la recherche
        val more = b.drop(1).toMutableList()
        // Dosage ou forme écrits sur la ligne d'en dessous
        var headSure = b[0].sure
        if (!RxDrugs.hasStrength(head) && rest.isEmpty() && more.isNotEmpty() && Regex("^\\W*\\d+(?:[.,]\\d+)? ?(?:mg|g|µg|microgrammes?|%)").containsMatchIn(Posology.clean(more[0].text))) {
            val (h, r) = split(head + " " + more[0].text); head = h; rest = r; headSure = headSure && more[0].sure; more.removeAt(0)
        }
        val dosage = (listOf(rest) + more.map { it.text.replace(BULLET, "") }).filter { it.isNotBlank() }.joinToString(" ; ").replace('\t', ' ')
        val match = drugs.match(head, headSure)
        var p = Posology.parse(dosage, more.all { it.sure } && (rest.isBlank() || b[0].sure))
        val extra = ArrayList<String>()
        // Le méthotrexate oral se prend une fois par SEMAINE : pris chaque jour, il peut tuer
        if (weekly(head + " " + match.picks.joinToString(" ") { it.substances })) {
            if (p.dayMode == app.medifiche.data.DayMode.DAILY && !p.asNeeded) p = p.copy(doses = emptyList())
            extra += WEEKLY_WARNING
        }
        return RxItem(b, head, dosage, match, p, extra)
    }

    const val WEEKLY_WARNING = "Le méthotrexate se prend en général UNE SEULE FOIS PAR SEMAINE. En cas de doute, appelez votre pharmacien avant toute prise."
    /** Méthotrexate, sous son nom ou celui d'une marque. */
    fun weekly(names: String) = RxDrugs.words(names).any { it.startsWith("methotrexat") || it in WEEKLY }
    private val WEEKLY = setOf("novatrex", "imeth", "prexate", "metoject", "nordimet")
}
