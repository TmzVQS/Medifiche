package app.medifiche.rx

import app.medifiche.data.Drug

/** Un médicament proposé pour une ligne d'ordonnance. [cis] vide : la substance seule, la marque de la boîte n'étant pas écrite. */
data class RxPick(val name: String, val drug: Drug?, val substances: String, val form: String, val unit: String, val detail: String)

/**
 * Retrouve dans la base publique le médicament écrit sur une ordonnance. Il n'est retenu que si le nom, le dosage et la forme
 * ne laissent qu'une possibilité ; sinon les possibilités sont proposées et la personne choisit.
 */
class RxDrugs(all: List<Drug>) {
    /** [sure] : un seul médicament possible, écrit exactement. */
    class Match(val picks: List<RxPick>, val sure: Boolean, val doubts: List<String>)

    /** Le détail n'est calculé que pour les quelques médicaments comparés : la base en compte 16 000. */
    private class E(val d: Drug) {
        val words by lazy(LazyThreadSafetyMode.NONE) { words(d.shortName) }
        val strengths by lazy(LazyThreadSafetyMode.NONE) { strengths(d.shortName) }
        val form by lazy(LazyThreadSafetyMode.NONE) { form(d.name.substringAfter(", ", "") + " " + d.form) }
        val loose by lazy(LazyThreadSafetyMode.NONE) { loose(d.shortName) }
    }

    private val byWord = HashMap<String, MutableList<E>>()
    private val bySubstance = HashMap<String, MutableList<E>>()
    val empty = all.isEmpty()

    /** Noms de laboratoires, déduits de la base : un mot qui suit le nom de nombreuses substances différentes sans en être une. */
    internal val labs: Set<String>

    init {
        val seen = HashMap<String, List<String>>()
        fun sub(x: String) = seen.getOrPut(x) { fast(x) }
        val subsWords = HashSet<String>()
        for (d in all) for (x in d.substances) subsWords += sub(x)
        val after = HashMap<String, HashSet<String>>()
        for (d in all) {
            val w = fast(d.shortName)
            val first = w.firstOrNull() ?: continue
            if (first in subsWords) for (x in w.drop(1)) if (x !in subsWords && x !in MEANING) after.getOrPut(x) { HashSet() } += first
            val e = E(d)
            byWord.getOrPut(first) { ArrayList(2) } += e
            for (x in d.substances) { val c = sub(x).let { l -> l.firstOrNull { it !in SALTS && !it.endsWith("ate") } ?: l.firstOrNull() } ?: continue
                bySubstance.getOrPut(c) { ArrayList(2) }.let { if (it.lastOrNull() !== e) it += e } }
        }
        labs = after.filter { it.value.size >= 6 }.keys + LABS
    }

    /** Ce mot commence-t-il le nom d'un médicament ou d'une substance ? */
    fun known(word: String): Boolean = word.length >= 3 && word !in COMMON && (word in byWord || word in bySubstance)

    /** Noms qui ressemblent à un mot mal lu. Jamais retenus d'office : deux médicaments très différents peuvent se ressembler. */
    fun near(word: String): List<String> {
        if (word.length < 5) return emptyList()
        val max = if (word.length >= 9) 2 else 1
        return (byWord.keys.asSequence() + bySubstance.keys.asSequence()).distinct()
            .filter { it.length >= 5 && kotlin.math.abs(it.length - word.length) <= max }.map { it to distance(it, word, max) }.filter { it.second in 1..max }
            .sortedWith(compareBy({ it.second }, { it.first })).take(6).map { it.first }.toList()
    }

    /** [head] : le nom tel qu'écrit, avec dosage et forme (« DOLIPRANE 1000 mg cp »). */
    fun match(head: String, sure: Boolean = true): Match {
        val w = words(head).ifEmpty { return Match(emptyList(), false, listOf("Le nom n'a pas été lu.")) }
        val first = w.first()
        val doubts = ArrayList<String>()
        if (empty) return Match(emptyList(), false, listOf("La liste des médicaments n'est pas sur ce téléphone : tapez le nom vous-même."))
        val exact = byWord[first].orEmpty()
        val brand = exact.isNotEmpty()
        val pool = if (brand) exact else bySubstance[first].orEmpty()
        if (pool.isEmpty()) {
            val near = near(first).flatMap { n -> byWord[n].orEmpty().ifEmpty { bySubstance[n].orEmpty() } }
            val st = strengths(head)
            return Match(picks(near.filter { it.d.marketed && (st.isEmpty() || it.strengths == st) }), false,
                listOf(if (near.isEmpty()) "« ${first.uppercase()} » n'est pas dans la base des médicaments." else "« ${first.uppercase()} » n'existe pas : le nom est peut-être mal lu. Comparez bien avant de choisir."))
        }
        // Chaque mot écrit doit être dans le nom ou les substances du médicament (« DOLIPRANE CODEINE » n'est pas du DOLIPRANE)
        val rest = w.drop(1)
        var c = pool.filter { e -> rest.all { r -> r in e.words || e.d.substances.any { r in words(it) } || r == words(e.d.holder).firstOrNull() } }
        if (c.isEmpty()) { doubts += "« ${w.joinToString(" ").uppercase()} » ne correspond exactement à aucun médicament."; c = pool }
        val named = doubts.isEmpty()
        // Médicaments retirés de la vente : seulement s'il n'y a rien d'autre
        c = c.filter { it.d.marketed }.ifEmpty { doubts += "Ce médicament n'est plus vendu en France selon la base publique."; c }

        val st = strengths(head)
        var strengthOk = false
        if (st.isEmpty()) {
            if (c.map { it.strengths }.distinct().size > 1) doubts += "Le dosage n'est pas écrit ou n'a pas été lu." else strengthOk = c.all { it.strengths.isEmpty() }
            if (!strengthOk && doubts.isEmpty()) doubts += "Le dosage n'a pas été lu : vérifiez-le."
        } else {
            val same = c.filter { it.strengths == st }
            if (same.isEmpty()) doubts += "Le dosage lu n'existe pas pour ce médicament dans la base : vérifiez-le." else { c = same; strengthOk = true }
        }
        // « 100/6 » n'est pas « 200/6 » : tout chiffre ou lettre isolée doit se retrouver dans le nom officiel
        val bits = loose(head)
        c.filter { it.loose == bits }.let { same -> if (same.isEmpty()) doubts += "Des chiffres ou des lettres lus ne sont pas dans le nom officiel : vérifiez." else c = same }
        val f = form(head)
        if (f != null) { val same = c.filter { it.form == f }; if (same.isEmpty()) doubts += "La forme lue ne correspond pas à ce médicament." else c = same }
        if (!sure) doubts += "Le nom ou le dosage n'a pas été lu de façon certaine."

        // Mots du nom officiel absents de l'ordonnance : « LP », « ENFANTS », « LYOC »… changent le médicament
        val extra = c.filter { e -> (e.words - w.toSet()).any { it !in labWords(e) } }
        val plain = c - extra.toSet()
        if (plain.isNotEmpty()) c = plain
        val generic = c.all { e -> e.d.substances.any { e.words.first() in words(it) } }

        // Écrit en substance (« AMOXICILLINE 500 mg ») : le pharmacien choisira la marque, l'appli n'en invente pas une
        if (generic && c.size > 1 && named) {
            val subs = c.map { e -> e.d.substances.flatMap { core(it).take(1) }.toSet() }.distinct()
            val forms = c.map { it.form }.distinct()
            val name = c.map { it.words.filter { x -> x !in labWords(it) } }.distinct()
            if (strengthOk && subs.size == 1 && name.size == 1 && forms.size == 1 && forms[0] != null) {
                val e = c.first()
                val label = (head.trim().split(Regex("\\s+")).takeWhile { t -> !t[0].isDigit() }.joinToString(" ").ifEmpty { name[0].joinToString(" ") }).uppercase().trim(' ', ',', ':', '-') +
                    " " + (AMOUNT.find(e.d.shortName)?.let { e.d.shortName.substring(it.range.first).trim() } ?: "")
                val unit = c.map { Drug.unitFor(it.d.form) }.distinct().singleOrNull() ?: "unité"
                val p = RxPick(label.trim(), null, active(e.d), forms[0]!!, unit, "Toutes marques")
                return Match(listOf(p), sure && doubts.isEmpty(), doubts + "Marque non précisée : scannez la boîte quand vous l'aurez, pour la notice et les alertes officielles.")
            }
        }
        val picks = picks(c)
        val one = picks.size == 1 && plain.isNotEmpty() && strengthOk && named && sure && doubts.isEmpty()
        if (!one && doubts.isEmpty()) doubts += if (picks.size > 1) "Plusieurs médicaments portent ce nom : choisissez le bon." else "Le nom officiel est un peu différent : vérifiez-le."
        return Match(picks, one, doubts)
    }

    /** Mots d'un générique qui ne sont que le nom du laboratoire. */
    private fun labWords(e: E): Set<String> {
        val subs = e.d.substances.flatMap(::words).toSet()
        if (e.words.first() !in subs) return emptySet()
        return e.words.filter { it !in subs && (it in labs || it in words(e.d.holder)) }.toSet()
    }

    private fun picks(l: List<E>): List<RxPick> = l.map { it.d }.distinctBy { it.name.substringBefore(" (") }.sortedBy { it.name }.take(12)
        .map { d -> RxPick(d.shortName, d, active(d), d.form, Drug.unitFor(d.form), listOf(d.name.substringBefore(" (").substringAfter(", ", d.form), d.holder).filter { it.isNotBlank() }.joinToString(" · ")) }

    companion object {
        /** Substance sans son sel : « HÉMIFUMARATE DE BISOPROLOL » → bisoprolol. */
        internal fun core(s: String): List<String> = words(s).let { w -> w.filter { it !in SALTS && !it.endsWith("ate") }.ifEmpty { w } }
        /** « Amoxicilline, amoxicilline trihydratée » : la même substance, citée une fois. */
        private fun active(d: Drug) = d.substances.distinctBy { core(it).firstOrNull() }.joinToString(", ") { cap(it) }
        private fun cap(s: String) = s.lowercase().replaceFirstChar { it.uppercase() }

        /** Mots français courants qui commencent aussi un nom de la base : ils ne suffisent pas à reconnaître un médicament. */
        private val COMMON = setOf("eau", "solution", "gel", "serum", "sel", "sels", "alcool", "acide", "chlorure", "sulfate", "poudre", "creme", "collyre", "sirop", "adulte", "enfant", "nourrisson", "medecine", "paris", "france",
            "mademoiselle", "monsieur", "madame", "docteur", "prendre", "avec", "sans", "pour", "matin", "soir", "midi", "jour", "jours", "traitement", "ordonnance", "comprime", "gelule", "sachet", "pendant", "avant", "apres", "tous", "toutes",
            "les", "des", "une", "voie", "gouttes", "pharmacie", "laboratoire", "test", "rapid", "bio", "saint", "sainte", "centre", "cabinet", "hopital", "clinique", "medical", "general", "mois", "nom", "date", "sur", "par", "douleur")
        private val SALTS = setOf("chlorhydrate", "sulfate", "phosphate", "acetate", "maleate", "fumarate", "succinate", "tartrate", "besilate", "mesilate", "bromhydrate", "acide", "sel", "extrait", "base", "chlorure", "citrate", "lactate", "nitrate",
            "de", "d", "du", "sodique", "sodium", "potassium", "calcium", "hydrate", "monohydrate", "dihydrate", "trihydrate", "hemihydrate", "anhydre", "sec", "bromure", "dipropionate", "valerate", "propionate", "gluconate", "carbonate", "bicarbonate")
        /** Mots qui changent le médicament : jamais pris pour un laboratoire. */
        private val MEANING = setOf("lp", "adulte", "adultes", "enfant", "enfants", "nourrisson", "nourrissons", "fort", "forte", "faible", "lyoc", "retard", "duo", "plus", "sr", "xr", "codeine", "cafeine", "vitamine", "rapide", "lent", "nuit", "jour",
            "conservateur", "alcool", "sucre", "nouveau", "nes", "intraveineux", "iv", "im", "sc", "dilue", "concentre")
        private val LABS = setOf("arrow", "biogaran", "teva", "sandoz", "mylan", "viatris", "eg", "zentiva", "zydus", "cristers", "ranbaxy", "almus", "accord", "krka", "evolugen", "ratiopharm", "winthrop", "actavis", "qualimed", "hcs", "alter", "isomed",
            "sun", "pharma", "conseil", "labo", "lab", "generiques", "generics", "sante", "healthcare", "france", "medipha", "tillomed", "aurobindo", "bluefish", "ab7", "reddy", "dr", "substipharm", "pharmaki", "phr", "set", "intas", "stada", "ranopharma",
            "cooper", "panpharma", "kabi", "fresenius", "hospira", "pfizer", "altan", "noridem", "nepenthes", "biphar", "arw", "g", "gam", "gen", "eugia", "milpharm", "amarox", "laurus", "macleods", "hetero", "torrent", "zf", "ph", "medac", "ethypharm")

        private val FORM_WORDS = Regex("\\b(?:comprimes?|cprs?|cps?|cp|comp|gelules?|capsules?|sachets?|suppositoires?|suppos?|sirop|collyre|creme|pommade|gel|patchs?|pellicules?|secables?|quadrisecables?|enrobes?|effervescents?|effervescente|gastro|resistants?|orodispersibles?|" +
            "dispersibles?|solution|suspension|buvables?|injectable|poudre|pour|gouttes?|a|la|le|de|du|et|en|liberation|prolongee|modifiee|dose|doses|inhalation|flacons?|ampoules?|boites?|granules|lotion|spray|nasal|nasale|stylo|seringue|preremplie?s?|prerempli|ovules?|voie|orale?|" +
            "cutanee?|dispositif|transdermique|molles?|macher|croquer|sucer|pastilles?|unidoses?|recipient|unidose|mg|g|ml|mcg|ug|microgrammes?|milligrammes?|grammes?|ui|mui|pour cent|h|heures?|j|nr|ns|non|substituable|mte|bte|dosee?|a|par|dans|sans|sucre|x|l)\\b")

        /** Mots d'au moins deux caractères contenant une lettre, sans accents : version rapide de [words] pour parcourir toute la base. */
        internal fun fast(s: String): List<String> {
            val out = ArrayList<String>(4); val b = StringBuilder(); var letter = false
            fun end() { if (b.length >= 2 && letter) out += b.toString(); b.setLength(0); letter = false }
            for (ch in s) {
                val c = when (val l = ch.lowercaseChar()) { 'é', 'è', 'ê', 'ë' -> 'e'; 'à', 'â', 'ä' -> 'a'; 'î', 'ï' -> 'i'; 'ô', 'ö' -> 'o'; 'ù', 'û', 'ü' -> 'u'; 'ç' -> 'c'; 'œ' -> { b.append('o'); 'e' }; else -> l }
                if (c in 'a'..'z') { b.append(c); letter = true } else if (c in '0'..'9') b.append(c) else end()
            }
            end()
            return out
        }

        /** Mots du nom, sans dosage ni forme. « LP » est gardé : ce n'est pas le même médicament. */
        fun words(s: String): List<String> = Posology.clean(s).replace(Regex("\\bl\\.? ?p\\b\\.?|liberation prolongee"), " lp ").replace(AMOUNT, " ").replace(Regex("[^a-z0-9 ]"), " ")
            .replace(FORM_WORDS, " ").split(' ').filter { w -> w.length >= 2 && w.any { it.isLetter() } }

        private val AMOUNT = Regex("(?<![\\w.,])(\\d{1,3}(?:[ .]000)+|\\d{1,3}(?: \\d{3})+(?= ?(?:ui|mui|u\\b))|\\d+(?:[.,]\\d+)?)\\s*(microgrammes?|milligrammes?|grammes?|mg|mcg|µg|μg|ug|g|mui|m\\.?u\\.?i|ui|u\\.i\\.?|%|pour cent)(?![a-z])(?:\\s?/\\s?(?:\\d+(?:[.,]\\d+)?\\s*)?(?:ml|dose|h|heures?|24 ?h)(?![a-z]))?", RegexOption.IGNORE_CASE)

        /** Dosages dans une même unité : « 1 g » = « 1000 mg », « 0,05 mg » = « 50 µg ». */
        fun strengths(s: String): Set<String> = AMOUNT.findAll(s.replace('\u00A0', ' ')).mapNotNull { m ->
            val raw = m.groupValues[1]
            val v = (if (Regex("\\d{1,3}(?:[ .]\\d{3})+").matches(raw) && !raw.startsWith("0")) raw.replace(Regex("[ .]"), "") else raw.replace(',', '.')).toBigDecimalOrNull() ?: return@mapNotNull null
            val u = m.groupValues[2].lowercase().replace(".", "")
            val per = Regex("/\\s?((?:\\d+(?:[.,]\\d+)?\\s*)?(?:ml|dose|h|24 ?h))", RegexOption.IGNORE_CASE).find(m.value)?.groupValues?.get(1)?.lowercase()?.replace(" ", "")?.replace(',', '.')
            val (k, x) = when {
                u.startsWith("micro") || u == "mcg" || u == "µg" || u == "μg" || u == "ug" -> "µg" to v
                u.startsWith("mi") || u == "mg" -> "µg" to v * 1000.toBigDecimal()
                u.startsWith("g") -> "µg" to v * 1_000_000.toBigDecimal()
                u.startsWith("mu") -> "ui" to v * 1_000_000.toBigDecimal()
                u.startsWith("u") -> "ui" to v
                else -> "%" to v
            }
            x.stripTrailingZeros().toPlainString() + k + (per?.let { "/$it" } ?: "")
        }.toSet()

        /** Chiffres hors dosage et lettres isolées, que [words] laisse de côté. */
        internal fun loose(s: String): Set<String> = Posology.clean(s).replace(Regex("\\bl\\.? ?p\\b\\.?"), " ").replace(AMOUNT, " ").replace(Regex("[^a-z0-9]"), " ").split(' ')
            .filter { it.isNotEmpty() && (it.any(Char::isDigit) || it.length == 1 && it !in setOf("a", "d", "l", "h", "x")) }.toSet()

        fun hasStrength(s: String) = AMOUNT.containsMatchIn(s)
        /** Fin du dosage (dernier de la suite « 500 mg/62,5 mg »), pour séparer le nom de la posologie. */
        fun strengthEnd(s: String): Int {
            var end = -1
            for (m in AMOUNT.findAll(s)) if (end < 0 || s.substring(end, m.range.first).isBlank() || s.substring(end, m.range.first).trim() in setOf("/", "+", "-")) end = m.range.last + 1 else break
            return end
        }

        fun form(s: String): String? {
            val t = Posology.clean(s)
            return when {
                Regex("\\bgelules?").containsMatchIn(t) -> "gélule"
                Regex("\\borodispersibles?|\\blyophilisats?|\\blyoc\\b").containsMatchIn(t) -> "comprimé orodispersible"
                Regex("\\beffervescente?s?|\\beff\\b").containsMatchIn(t) -> "comprimé effervescent"
                Regex("\\bcomprimes?|\\bcp?rs?\\b|\\bcps?\\b|\\bcomp\\b").containsMatchIn(t) -> "comprimé"
                Regex("\\bcapsules?").containsMatchIn(t) -> "capsule"
                Regex("\\bsuppo").containsMatchIn(t) -> "suppositoire"
                Regex("\\bcollyre").containsMatchIn(t) -> "collyre"
                Regex("\\bsirop").containsMatchIn(t) -> "sirop"
                Regex("\\bcreme").containsMatchIn(t) -> "crème"
                Regex("\\bpommade").containsMatchIn(t) -> "pommade"
                Regex("\\bgel\\b").containsMatchIn(t) -> "gel"
                Regex("\\binjectable|\\bstylo|\\bseringue").containsMatchIn(t) -> "injectable"
                Regex("\\bpatchs?\\b|transdermique").containsMatchIn(t) -> "patch"
                Regex("\\binhal").containsMatchIn(t) -> "inhalation"
                Regex("\\bsachets?|\\bgranules").containsMatchIn(t) -> "sachet"
                Regex("buvable").containsMatchIn(t) -> "buvable"
                else -> null
            }
        }

        /** Nombre de lettres à changer, au plus [max] (au-delà : max + 1). */
        fun distance(a: String, b: String, max: Int): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1); cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (cur.min() > max) return max + 1
                prev = cur
            }
            return prev[b.length]
        }
    }
}
