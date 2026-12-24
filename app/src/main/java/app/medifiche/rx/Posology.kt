package app.medifiche.rx

import app.medifiche.data.DayMode
import app.medifiche.data.Dose
import java.text.Normalizer
import java.time.LocalTime

/**
 * Posologie comprise dans le texte d'une ordonnance. Une erreur de dose est dangereuse : au moindre mot ou chiffre non compris,
 * [doses] reste vide et [doubts] dit pourquoi. Rien n'est jamais deviné.
 */
data class Posology(
    /** Prises de la journée ; vide = à indiquer à la main. Pour « si besoin », une seule, dont l'heure ne compte pas. */
    val doses: List<Dose> = emptyList(),
    /** Unité écrite sur l'ordonnance (« comprimé », « goutte »…), sinon null. */
    val unit: String? = null,
    val asNeeded: Boolean = false,
    val maxPerDay: Int = 0,
    val dayMode: DayMode = DayMode.DAILY,
    val weekdays: Int = 127,
    val everyN: Int = 2,
    /** Durée écrite, en jours ou en mois. */
    val days: Int? = null,
    val months: Int? = null,
    /** Heures choisies par l'appli (« 3 fois par jour ») et non écrites sur l'ordonnance. */
    val hoursProposed: Boolean = false,
    /** À lire avant d'enregistrer. */
    val doubts: List<String> = emptyList(),
) {
    val understood get() = doses.isNotEmpty()

    companion object {
        val MORNING: LocalTime = LocalTime.of(8, 0)
        val NOON: LocalTime = LocalTime.of(12, 0)
        val AFTERNOON: LocalTime = LocalTime.of(16, 0)
        val EVENING: LocalTime = LocalTime.of(20, 0)
        val BED: LocalTime = LocalTime.of(22, 0)

        fun times(n: Int): List<LocalTime> = when (n) {
            1 -> listOf(MORNING); 2 -> listOf(MORNING, EVENING); 3 -> listOf(MORNING, NOON, EVENING); 4 -> listOf(MORNING, NOON, AFTERNOON, EVENING)
            else -> emptyList()
        }

        private sealed interface T
        private data class Qty(val v: Double, val unit: String?) : T
        private data class At(val t: LocalTime) : T
        private data class Freq(val n: Int) : T
        private data class Hours(val n: Int) : T
        private data class Every(val n: Int) : T
        private data class Day(val i: Int) : T
        private data class Max(val v: Double, val unit: String?) : T
        private data class For(val days: Int?, val months: Int?, val sure: Boolean) : T
        /** « 1-0-1 » : matin, midi, soir (coucher). */
        private data class Scheme(val q: List<Double>) : T
        private data class Stop(val why: String) : T
        private data class Unknown(val word: String) : T
        private data class Note(val text: String) : T
        private data object PerDay : T
        private data object Daily : T
        private data object Weekly : T
        private data object Need : T
        private data object Apply : T
        private data object Skip : T

        /** Minuscules sans accents ; fractions, tirets et signes ramenés à une seule écriture. */
        fun clean(s: String): String = Normalizer.normalize(
            s.replace("½", " 1/2 ").replace("¼", " 1/4 ").replace("¾", " 3/4 ").replace("œ", "oe").replace("Œ", "OE").lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[–—−]"), "-").replace('×', 'x').replace(Regex("[’‘`´]"), "'").replace(Regex("\\s+"), " ").trim()

        private const val END = "(?![a-z0-9])"
        /** Nombre : entier, décimal, fraction, « 1 1/2 », ou en lettres. */
        private const val N = "(?:\\d+ (?:et )?1/[24]|\\d+/\\d+|\\d+[.,]\\d+|\\d+|une? demi-?e?|une? quart|demi-?e?|une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|douze|quinze)"
        private const val INT = "(?:\\d+|une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|douze|quinze)"
        private const val UNIT = "comprimes?|cprs?|cps?|cp|comp|gelules?|gellules?|capsules?|caps|sachets?|sach|gouttes?|gttes?|gtt|bouffees?|inhalations?|pulverisations?|suppositoires?|suppos?|" +
            "ampoules?|amp|ml|applications?|patchs?|injections?|ovules?|pastilles?|doses?|unites?|ui|cuilleres? a (?:cafe|soupe)|cuilleres?|mesures?|pipettes?|unidoses?|lyophilisats?|lyoc"
        private const val PER_DAY = "(?:par|/|x ?/|chaque) ?(?:jour|jours|j|24 ?h(?:eures)?)$END"

        private val words = mapOf("un" to 1.0, "une" to 1.0, "deux" to 2.0, "trois" to 3.0, "quatre" to 4.0, "cinq" to 5.0, "six" to 6.0, "sept" to 7.0, "huit" to 8.0, "neuf" to 9.0, "dix" to 10.0,
            "douze" to 12.0, "quinze" to 15.0)

        fun number(s: String): Double? {
            val t = s.trim()
            words[t]?.let { return it }
            if (t.contains("demi")) return 0.5
            if (t.endsWith("quart")) return 0.25
            Regex("(\\d+) (?:et )?1/([24])").matchEntire(t)?.let { return it.groupValues[1].toDouble() + 1.0 / it.groupValues[2].toDouble() }
            // Seules les fractions d'un comprimé que l'on coupe : « 3/7 » est une erreur de lecture
            Regex("(\\d+)/(\\d+)").matchEntire(t)?.let { return when (t) { "1/2" -> 0.5; "1/4" -> 0.25; "3/4" -> 0.75; "3/2" -> 1.5; else -> null } }
            return t.replace(',', '.').toDoubleOrNull()
        }

        fun unit(s: String): String? = when {
            s.isEmpty() -> null
            s.startsWith("gel") -> "gélule"
            s.startsWith("cap") || s.startsWith("c") && !s.startsWith("cu") || s.startsWith("ly") -> "comprimé"
            s.startsWith("sac") -> "sachet"
            s.startsWith("gout") || s.startsWith("gt") -> "goutte"
            s.startsWith("bou") || s.startsWith("inh") -> "bouffée"
            s.startsWith("pul") -> "pulvérisation"
            s.startsWith("sup") -> "suppositoire"
            s.startsWith("amp") -> "ampoule"
            s == "ml" -> "ml"
            s.startsWith("app") -> "application"
            s.startsWith("pat") -> "patch"
            s.startsWith("inj") -> "injection"
            s.startsWith("ov") -> "ovule"
            s.startsWith("pas") -> "pastille"
            s.startsWith("uni") && s.startsWith("unid") -> "unidose"
            s.startsWith("dos") -> "dose"
            s.startsWith("uni") || s == "ui" -> "unité"
            s.startsWith("cui") -> if ("cafe" in s) "cuillère à café" else if ("soupe" in s) "cuillère à soupe" else null
            s.startsWith("mes") -> "mesure"
            s.startsWith("pip") -> "pipette"
            else -> null
        }

        private class Rule(p: String, val make: (List<String>) -> T) { val re = Regex(p) }

        private fun int(s: String) = number(s)?.takeIf { it % 1.0 == 0.0 }?.toInt() ?: 0
        private fun span(n: String, u: String, sure: Boolean): T {
            val k = int(n)
            return when { k <= 0 -> Stop("La durée n'est pas claire."); u.startsWith("m") -> For(null, k, sure); u.startsWith("s") -> For(k * 7, null, sure); else -> For(k, null, sure) }
        }

        private const val SYMPTOM = "besoin|necessaire|necessite|douleurs?|douloureux|fievre|nausees?|vomissements?|toux|migraines?|crises?|diarrhees?|constipation|spasmes?|demangeaisons?|insomnies?|anxiete|angoisses?|" +
            "allergies?|brulures?|gene|maux de tete|mal de tete|cephalees?|ballonnements?|reflux|essoufflement|sifflements?|temperature"
        private val dayNames = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

        /** Dans l'ordre : la première règle qui convient à cet endroit du texte l'emporte. */
        private val rules: List<Rule> = listOf(
            Rule("[ ,;:.()\\[\\]+*•\"'«»=]+|- ") { Skip },
            // --- Ce qui ne se résume pas à une prise fixe
            Rule("(?:sans (?:jamais )?depasser|(?:ne )?(?:pas|jamais) depasser|maximum|maxi|max|au maximum)[ .:]*(?:de )?($N) ?($UNIT|prises?|fois|g|mg)? ?(?:$PER_DAY|en 24 ?h(?:eures)?$END)") { g -> Max(number(g[1]) ?: 0.0, g[2]) },
            Rule("($N) ?($UNIT|prises?|fois|g|mg)? ?$PER_DAY ?(?:au )?(?:maximum|maxi|max|plus)$END") { g -> Max(number(g[1]) ?: 0.0, g[2]) },
            Rule("(?:puis|ensuite|apres quoi|sauf|arret(?:er)?|stop(?:per)?|ne pas|ne plus|jamais|augmenter|augmentation|diminuer|diminution|baisser|reduire|doubler|paliers?|progressi(?:f|ve|vement)|degressi(?:f|ve)|" +
                "jusqu'?(?: ?au?x?)?|selon|suivant|alterner|alternance|ou|a partir|des le|(?:le |la |les )?(?:1er|1ere|premiere?s?|derniere?s?|2eme|2e|deuxieme|3e|troisieme)|j ?\\d+|remplacer?|a la place|relais|sinon|repeter|renouveler (?:apres|si|une)|" +
                "attaque|charge|dose[- ](?:poids|kg)|par kg|/ ?kg|du (?:${dayNames.joinToString("|")}) au)$END") { g -> Stop("« ${g[0].trim()} » : la dose change ou dépend d'autre chose. Si elle change avec le temps, ajoutez un traitement par période.") },
            // --- Quantité à délivrer, renouvellement : pas une dose
            Rule("(?:q\\.? ?s\\.? ?p\\.?|quantite suffisante pour|traitement pour)[ :]*(?:pour )?($INT) ?(jours?|j|semaines?|sem|mois)$END") { g -> Note("« ${g[0].trim().uppercase()} » est la quantité à délivrer. Indiquez une date de fin seulement si le traitement s'arrête.") },
            Rule("(?:ordonnance )?(?:a renouveler|renouvelable|renouveler|ar|a\\.r\\.)[ :]*($INT) ?(?:fois|mois)?$END") { g -> Note("À renouveler ${g[1]} fois.") },
            Rule("(?:$INT ?)?(?:boites?|bte?s?|flacons?|tubes?|plaquettes?|conditionnements?)(?: de \\d+)?$END") { Skip },
            Rule("(?:non substituable|non sub|ns|mte|cif|tfr|non remboursable|nr|ald)$END") { Skip },
            // --- Si besoin
            Rule("(?:si|en cas de|en cas d') ?(?:fievre|temperature|t)? ?(?:>|superieure? a|a partir de|plus de)=? ?3[789](?:[.,]\\d)? ?(?:°|degres)? ?c?$END") { Need },
            Rule("(?:(?:seulement|uniquement) )?(?:si|en cas de|en cas d'|lors des?|au moment des?) ?(?:$SYMPTOM)(?:(?: et| et/ou| ou|,)? (?:$SYMPTOM|persistant|intenses?|forte?s?|importante?s?|abdominales?|persistantes?))*$END") { Need },
            Rule("a la demande$END") { Need },
            Rule("(?:en )?(?:espacer|espacant|espacees?)(?: les prises| chaque prise)?(?: d'au moins| de| au moins)* ?($INT) ?h(?:eures?)?(?: minimum| au moins)?(?: entre (?:les|chaque|deux) prises?)?$END") { g -> Note("Au moins ${g[1]} heures entre deux prises.") },
            Rule("(?:avec )?(?:un )?(?:intervalle|delai)(?: minimum| minimal)?(?: d'au moins| de| d')* ?($INT) ?h(?:eures?)?(?: minimum| au moins)?(?: entre (?:les|chaque|deux) prises?)?$END") { g -> Note("Au moins ${g[1]} heures entre deux prises.") },
            // --- Rythme
            Rule("(?:une?|1) (?:jour|j|matin|soir) sur ($INT)$END") { g -> int(g[1]).let { if (it in 2..7 && !Regex("matin|soir").containsMatchIn(g[0])) Every(it) else Stop("« ${g[0]} » : à régler à la main.") } },
            Rule("tou[ts]e?s? les ($INT) ?(?:jours|j)$END") { g -> int(g[1]).let { if (it in 2..90) Every(it) else Stop("Le rythme n'est pas clair.") } },
            Rule("tou[ts]e?s? les ($INT) ?(?:semaines|sem)$END") { g -> int(g[1]).let { if (it in 2..12) Every(it * 7) else Stop("Le rythme n'est pas clair.") } },
            Rule("tou[ts]e?s? les ($INT) ?h(?:eures)?$END") { g -> Hours(int(g[1])) },
            Rule("(?:par|/|chaque) ?(?:mois|an|trimestre)$END|tous les (?:$INT )?(?:mois|ans)$END|mensuel(?:le)?(?:ment)?$END") { g -> Stop("« ${g[0].trim()} » : ce rythme se règle à la main.") },
            Rule("($INT) ?(?:fois|x) ?(?:par|/|chaque) ?(?:semaine|sem)$END") { g -> if (int(g[1]) == 1) Weekly else Stop("« ${g[0]} » : choisissez les jours.") },
            Rule("(?:(?:par|/|chaque) ?(?:semaine|sem)|toutes les semaines|hebdomadaire|hebdo)$END") { Weekly },
            Rule("(?:tous les |le |les |chaque )?(${dayNames.joinToString("|")})s?(?: de chaque semaine)?$END") { g -> Day(dayNames.indexOf(g[1])) },
            Rule("(?:x ?)?($INT) ?(?:fois|x|prises?) ?$PER_DAY") { g -> Freq(int(g[1])) },
            Rule("($INT) ?(?:fois|x) ?(?:jour|j)$END") { g -> Freq(int(g[1])) },
            Rule("dans une? (?:grand |demi-? ?|petit )?verre (?:d'eau)?$END|avec une? (?:grand )?verre d'eau$END") { Skip },
            Rule("(?:x|fois) ?($INT) ?(?:/|par) ?(?:jour|j|24 ?h)$END") { g -> Freq(int(g[1])) },
            Rule("($INT) ?/ ?(?:jour|j|24 ?h)$END") { g -> Freq(int(g[1])) },
            Rule("(?:tous les jours|chaque jour|quotidien(?:ne)?(?:ment)?)$END") { Daily },
            Rule(PER_DAY) { PerDay },
            // --- Durée
            Rule("(?:pendant|pdt|durant|pour(?: une duree de)?|duree(?: du traitement)?(?: de)?)[ :]*($INT) ?(jours?|j|semaines?|sem|mois)$END") { g -> span(g[1], g[2], true) },
            Rule("(?:x|soit|sur) ?($INT) ?(jours?|j|semaines?|sem|mois)$END") { g -> span(g[1], g[2], false) },
            Rule("($INT) ?(jours?|j|semaines?|sem|mois)$END") { g -> span(g[1], g[2], false) },
            // --- Moments
            Rule("(\\d+(?:/\\d)?|\\d+[.,]5) ?- ?(\\d+(?:/\\d)?|\\d+[.,]5) ?- ?(\\d+(?:/\\d)?|\\d+[.,]5)(?: ?- ?(\\d+(?:/\\d)?|\\d+[.,]5))?(?![\\d/.,-])") { g ->
                val q = g.drop(1).filter { it.isNotEmpty() }.map { if (it == "0") 0.0 else if (it[0] == '0') -1.0 else number(it) ?: -1.0 }
                if (q.all { it in 0.0..6.0 } && q.any { it > 0 }) Scheme(q) else Stop("« ${g[0]} » n'est pas clair.")
            },
            Rule("$INT ?(?:min|minutes|mn|h|heures?) (?:avant|apres)$END") { g -> Note("« ${g[0].trim()} » : ajustez l'heure de la prise.") },
            Rule("(?:a )?([01]?\\d|2[0-3]) ?(?:h|heures?)(?: ?([0-5]\\d))?$END") { g -> At(LocalTime.of(g[1].toInt(), g[2].ifEmpty { "0" }.toInt())) },
            Rule("(?:(?:a|avant|apres|pendant|au moment|au cours|au|aux|lors) )?(?:de |des |du )?(?:chaque|chacun des|tous les|les|aux?) (?:3|trois) (?:principaux )?repas$END|a chaque repas$END|aux repas$END") { Scheme(listOf(1.0, 1.0, 1.0, -9.0)) },
            Rule("(?:le )?soirs?,? (?:au|avant le|avant de se) coucher$END") { At(BED) },
            Rule("(?:le )?matins?,? (?:a jeun,? )?(?:au|avant le|pendant le|avec le|apres le) petit[- ]?dejeuner$END") { At(MORNING) },
            Rule("(?:petit[- ]?dejeuner|petit[- ]?dej|matins?)$END") { At(MORNING) },
            Rule("(?:dejeuner|midis?)$END") { At(NOON) },
            Rule("(?:gouter|apres[- ]midi|16 ?h)$END") { At(AFTERNOON) },
            Rule("(?:diner|soirs?)$END") { At(EVENING) },
            Rule("(?:coucher|avant de dormir)$END") { At(BED) },
            // --- Quantité
            Rule("$N ?(?:mg|g|mcg|µg|μg|ug|microgrammes?|milligrammes?|grammes?|cc|cm)$END") { g -> Stop("La dose est écrite en poids (« ${g[0]} ») : convertissez-la avec l'aide de votre pharmacien.") },
            Rule("($N) ?($UNIT) et (demie?|1/2|un quart|1/4)$END") { g -> Qty((number(g[1]) ?: -1.0) + if ("4" in g[3] || "quart" in g[3]) 0.25 else 0.5, g[2]) },
            Rule("en (?:une?|1) (?:seule )?(?:fois|prise)$END|(?:une?|1) (?:seule )?(?:fois|prise)$END") { Freq(1) },
            Rule("($N) ?-? ?(?:de )?($UNIT)$END") { g -> Qty(number(g[1]) ?: -1.0, g[2]) },
            Rule("($N)(?![a-z0-9/.,-])") { g -> Qty(number(g[1]) ?: -1.0, null) },
            Rule("(?:appliquer|application|mettre|badigeonner|etaler|masser)(?: une? (?:fine |petite )?(?:couche|noisette))?$END") { Apply },
            // --- Mots sans effet sur la dose
            Rule("(?:(?:a|avant|apres|pendant|durant|au milieu|au debut|a la fin|au cours|au moment|en dehors|entre|avec|hors)(?: de| des| du| d'un)?(?: le| les| la| un| chaque)? repas|en mangeant|a jeun|a distance des repas)$END") { g -> Note("« ${g[0].trim()} »") },
            Rule("(?:prendre|a prendre|prise|prises|avaler|boire|croquer|sucer|laisser fondre|fondre|dissoudre|diluer|instiller|inhaler|injecter|deposer|faire|posologie|soit|traitement|voie|orale?|par|per os|po|sc|im|sous[- ]cutanee?|" +
                "intramusculaire|cutanee?|locale?|nasale?|rectale?|vaginale?|ophtalmique|auriculaire|sublinguale?|sous la langue|dans|chaque|chacun|les deux|deux|yeux|oeil|oeils?|narines?|oreilles?|droite?s?|gauches?|sur|zones?|lesions?|peau|visage|" +
                "atteintes?|a traiter|verre|verres|grand|grande|petit|peu|d'eau|eau|avec|sans|macher|ouvrir|entier|entiere|de|du|des|d|le|la|les|l|et|a|au|aux|en|un|ce|cette|avant|heure|heures|apres rincage|agiter|bien|" +
                "comprimes?|cps?|cprs?|gelules?|sachets?|gouttes?|jour|jours|meme|regulierement|regulier|fixe|systematique(?:ment)?|le reste|repas)$END") { Skip },
        )

        private fun lex(s: String): List<T> {
            val out = ArrayList<T>()
            var i = 0
            while (i < s.length) {
                val m = rules.firstNotNullOfOrNull { r -> r.re.matchAt(s, i)?.takeIf { it.value.isNotEmpty() }?.let { r to it } }
                if (m != null) { out += m.first.make(m.second.groupValues); i = m.second.range.last + 1 }
                else {
                    val w = Regex("[a-z0-9]+|.").matchAt(s, i)!!.value
                    out += Unknown(w)
                    i += w.length
                }
            }
            return out.filter { it != Skip }
        }

        /** Quantité vraisemblable pour une prise ; au-delà, c'est sans doute une erreur de lecture. */
        private fun plausible(q: Double, unit: String?) = q > 0 && when (unit) {
            "goutte" -> q <= 60 && q % 1.0 == 0.0
            "ml" -> q <= 30
            "unité" -> q <= 80 && q % 1.0 == 0.0
            "bouffée", "pulvérisation" -> q <= 8 && q % 1.0 == 0.0
            "mesure", "pipette", "dose" -> q <= 6
            else -> q <= 4 && q * 4 % 1.0 == 0.0
        }

        /** [sure] : les chiffres du texte ont été lus deux fois à l'identique. */
        fun parse(text: String, sure: Boolean = true): Posology {
            val s = clean(text)
            if (s.none { it.isLetterOrDigit() }) return Posology(doubts = listOf("Aucune posologie lue."))
            val t = lex(s)
            val doubts = LinkedHashSet<String>()
            t.filterIsInstance<Note>().forEach { doubts += it.text }
            val need = Need in t
            val max = t.filterIsInstance<Max>()
            val span = t.filterIsInstance<For>()
            fun no(why: String) = Posology(asNeeded = need, doubts = listOf(why) + doubts)

            if (!sure) {
                // Même mal lue, une dose qui change ou un rythme particulier doit être signalé
                t.filterIsInstance<Stop>().firstOrNull()?.let { doubts += it.why }
                if (t.any { it is Weekly || it is Every || it is Day }) doubts += "Ce médicament ne semble pas se prendre tous les jours : vérifiez le rythme."
                return no("Les chiffres n'ont pas été lus de façon certaine.")
            }
            t.filterIsInstance<Stop>().firstOrNull()?.let { return no(it.why) }
            t.filterIsInstance<Unknown>().map { it.word }.let { u -> if (u.isNotEmpty()) return no("Pas compris : « ${u.joinToString(" ").take(60)} ».") }
            if (span.size > 1 || max.size > 1) return no("Plusieurs durées ou plusieurs maximums sont écrits.")

            // ---- Jours
            val weekly = Weekly in t; val every = t.filterIsInstance<Every>(); val named = t.filterIsInstance<Day>()
            if (every.size > 1 || every.isNotEmpty() && (weekly || named.isNotEmpty()) || (weekly && named.size > 1)) return no("Les jours de prise ne sont pas clairs.")
            if ((weekly || every.isNotEmpty() || named.isNotEmpty()) && (Daily in t)) return no("Les jours de prise se contredisent.")
            val mode = if (named.isNotEmpty()) DayMode.WEEKDAYS else if (weekly || every.isNotEmpty()) DayMode.EVERY_N else DayMode.DAILY
            if (weekly && named.isEmpty()) doubts += "Une fois par semaine : la première prise est à la date de début, choisissez-la."

            // ---- Fréquence et moments
            val freq = t.filterIsInstance<Freq>().map { it.n }
            val hours = t.filterIsInstance<Hours>().map { it.n }
            val schemes = t.filterIsInstance<Scheme>()
            if (freq.distinct().size > 1 || hours.size > 1 || schemes.size > 1 || freq.isNotEmpty() && hours.isNotEmpty()) return no("Plusieurs rythmes sont écrits.")
            val qs = t.filterIsInstance<Qty>()
            if (qs.any { it.v <= 0 }) return no("La quantité n'est pas claire.")
            val units = qs.mapNotNull { q -> q.unit?.let { unit(it) ?: return no("« ${it} » : quelle quantité ?") } }.distinct()
            if (units.size > 1) return no("Plusieurs unités sont écrites (${units.joinToString(", ")}).")
            var unit = units.firstOrNull()
            val line = t.filter { it is Qty || it is At }
            val ats = line.filterIsInstance<At>().map { it.t }
            if (ats.distinct().size != ats.size) return no("Le même moment est écrit deux fois.")
            if (ats.size == 2 && EVENING in ats && BED in ats) return no("Le soir ou au coucher ? À préciser.")
            var proposed = false
            val perDay = freq.firstOrNull() ?: if (PerDay in t) 1 else null

            val doses: List<Dose> = when {
                schemes.isNotEmpty() -> {
                    if (ats.isNotEmpty() || hours.isNotEmpty()) return no("Plusieurs rythmes sont écrits.")
                    val meals = schemes[0].q.last() == -9.0
                    if (meals) {
                        if (qs.size != 1) return no("La quantité n'est pas claire.")
                        if (perDay != null && perDay != 3) return no("Plusieurs rythmes sont écrits.")
                        times(3).map { Dose(it, qs[0].v) }
                    } else {
                        // « 1 cp 1-0-1 » : ce 1 en plus n'est pas clair
                        if (qs.isNotEmpty()) return no("La quantité n'est pas claire.")
                        val d = schemes[0].q.zip(listOf(MORNING, NOON, EVENING, BED)).filter { it.first > 0 }.map { Dose(it.second, it.first) }
                        if (perDay != null && perDay != d.size) return no("Le nombre de prises se contredit.")
                        doubts += "« ${schemes[0].q.joinToString("-") { app.medifiche.data.Fmt.qty(it) }} » est lu : matin, midi, soir${if (schemes[0].q.size > 3) ", coucher" else ""}."
                        d
                    }
                }
                ats.isNotEmpty() -> {
                    if (hours.isNotEmpty()) return no("Plusieurs rythmes sont écrits.")
                    if (qs.isEmpty()) { if (Apply in t) { unit = "application"; ats.map { Dose(it, 1.0) } } else return no("La quantité n'a pas été lue.") }
                    else pair(line)?.also { d -> if (perDay != null && perDay != d.size) return no("Le nombre de prises par jour et les moments ne correspondent pas.") }
                        ?: return no("La quantité de chaque prise n'est pas claire.")
                }
                else -> {
                    val n = hours.firstOrNull()?.let { h -> when (h) { 24 -> 1; 12 -> 2; 8 -> 3; 6 -> 4; else -> return no("« Toutes les $h heures » : réglez les heures à la main.") } } ?: perDay
                    if (qs.size > 1) return no("Plusieurs quantités sont écrites.")
                    val q = if (qs.isEmpty()) { if (Apply in t) { unit = "application"; 1.0 } else return no("La quantité n'a pas été lue.") } else qs[0].v
                    when {
                        n == null && need -> listOf(Dose(MORNING, q))
                        // « 1 cp » tout seul : combien de fois ?
                        n == null && mode == DayMode.DAILY && Daily !in t -> return no("Le nombre de prises par jour n'a pas été lu.")
                        // « 3 cp par jour » : trois fois un, ou une fois trois ?
                        n == 1 && freq.isEmpty() && hours.isEmpty() && q > 1 && !need -> return no("En une ou plusieurs prises ? L'ordonnance ne le dit pas clairement.")
                        n != null && n !in 1..4 -> return no("$n prises par jour : réglez-les à la main.")
                        else -> {
                            proposed = true
                            val at = if (hours.isEmpty()) times(n ?: 1) else when (hours[0]) { 6 -> listOf(0, 6, 12, 18); 8 -> listOf(6, 14, 22); 12 -> listOf(8, 20); else -> listOf(8) }.map { LocalTime.of(it, 0) }
                            at.map { Dose(it, q) }
                        }
                    }
                }
            }
            if (doses.any { !plausible(it.qty, unit) }) return no("La quantité lue (${doses.map { app.medifiche.data.Fmt.qty(it.qty) }.distinct().joinToString(", ")}) est inhabituelle.")

            // ---- Durée : « x 7 j » peut être un « 3/j » mal lu, elle n'est gardée que si elle est vraisemblable
            var days = span.firstOrNull()?.days; val months = span.firstOrNull()?.months
            span.firstOrNull()?.let { d ->
                val usual = d.months != null || d.days in setOf(5, 6, 7, 8, 10, 12, 14, 15, 20, 21, 28, 30, 42, 56, 60, 84, 90)
                if (!d.sure && !(usual && (ats.isNotEmpty() || schemes.isNotEmpty() || freq.isNotEmpty() || hours.isNotEmpty()))) return no("La durée ou le nombre de prises n'est pas clair.")
                if ((d.days ?: 0) > 366 || (d.months ?: 0) > 12) return no("La durée lue est inhabituelle.")
            }
            if (days != null && days <= 0) days = null

            var limit = 0
            if (need) {
                if (doses.map { it.qty }.distinct().size > 1) return no("La quantité change selon la prise.")
                if (mode != DayMode.DAILY) return no("« Si besoin » et des jours fixes sont écrits ensemble.")
                if (perDay != null || hours.isNotEmpty() || ats.isNotEmpty()) limit = doses.size
            }
            max.firstOrNull()?.let { m ->
                val u = m.unit.orEmpty()
                val times = when {
                    u == "g" || u == "mg" || m.v <= 0 -> null
                    u.startsWith("prise") || u == "fois" -> m.v
                    unit(u) != null && unit(u) == unit -> m.v / doses[0].qty
                    u.isEmpty() && doses[0].qty == 1.0 -> m.v
                    else -> null
                }?.takeIf { it % 1.0 == 0.0 && it in 1.0..12.0 }?.toInt()
                if (times == null) doubts += "Un maximum par jour est écrit : reportez-le vous-même."
                else if (need) limit = if (limit == 0) times else minOf(limit, times)
                else if (times < doses.size) return no("Le maximum par jour est plus petit que le nombre de prises.")
            }
            if (proposed && !need) doubts += if (doses.size > 1) "Heures proposées par l'appli : l'ordonnance ne les donne pas." else "Heure proposée par l'appli : l'ordonnance ne la donne pas."
            return Posology(
                doses = if (need) listOf(Dose(MORNING, doses[0].qty)) else doses.sortedBy { it.time },
                unit = unit, asNeeded = need, maxPerDay = limit, dayMode = mode,
                weekdays = if (named.isEmpty()) 127 else named.fold(0) { a, d -> a or (1 shl d.i) },
                everyN = if (weekly) 7 else every.firstOrNull()?.n ?: 2, days = days, months = months, hoursProposed = proposed && !need, doubts = doubts.toList(),
            )
        }

        /** Associe quantités et moments : « 1 matin et soir », « 1 le matin, 2 le soir », « matin 1, soir 2 », « matin et soir 1 ». null si ce n'est pas net. */
        private fun pair(line: List<T>): List<Dose>? {
            val out = ArrayList<Dose>()
            if (line.first() is Qty) {
                var q = 0.0; var used = true
                for (x in line) if (x is Qty) { if (!used) return null; q = x.v; used = false } else { out += Dose((x as At).t, q); used = true }
                return if (used) out else null
            }
            if (line.last() !is Qty) return null
            if (line.count { it is Qty } == 1) return line.filterIsInstance<At>().map { Dose(it.t, (line.last() as Qty).v) }
            if (line.size % 2 != 0) return null
            for (i in line.indices step 2) out += Dose((line[i] as? At ?: return null).t, (line[i + 1] as? Qty ?: return null).v)
            return out
        }
    }
}
