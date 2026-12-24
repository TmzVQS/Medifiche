package app.medifiche.data

import app.medifiche.labs.Catalog
import java.time.LocalDate
import java.time.Period

/**
 * Rendez-vous de prévention proposés en France selon l'âge et le sexe.
 * Sources vérifiées en décembre 2026 : calendrier des vaccinations 2026 (ministère de la Santé), dépistages organisés et
 * « Mon bilan prévention » (Assurance maladie). Cas général seulement : une maladie, une grossesse ou un antécédent familial change le calendrier.
 */
object Prevention {
    enum class Status(val label: String) { TODO("À vérifier"), DUE("À refaire"), OK("À jour"), LATER("Plus tard") }

    data class Item(
        val key: String, val title: String, val text: String, val status: Status,
        /** Dernière fois connue. */
        val last: LocalDate? = null,
        /** Prochaine échéance. */
        val next: LocalDate? = null,
        val vaccine: String? = null, val url: String = "",
    )

    const val VACCINES_URL = "https://sante.gouv.fr/prevention-en-sante/preserver-sa-sante/vaccination/calendrier-vaccinal"
    private const val BILAN_URL = "https://www.ameli.fr/assure/sante/mon-bilan-prevention"
    private const val DENTAL_URL = "https://www.ameli.fr/assure/sante/themes/carie-dentaire/mt-dents-tous-les-ans"
    private const val COL_URL = "https://www.ameli.fr/assure/sante/themes/cancer-col-uterus/depistage-organise-cancer-col-uterus"
    private const val COLON_URL = "https://www.ameli.fr/assure/sante/themes/cancer-colorectal/cancer-colorectal-depistage"
    private const val BREAST_URL = "https://www.cancer.fr/toute-l-information-sur-les-cancers/se-faire-depister"

    /** [done] : ce que la personne a noté comme fait. Vide si la date de naissance n'est pas connue. */
    fun items(p: Person, vaccines: List<Vaccine>, done: List<PrevDone>, today: LocalDate): List<Item> {
        val birth = p.birth ?: return emptyList()
        if (birth.isAfter(today) || birth.year < 1850) return emptyList()
        val age = Period.between(birth, today).years
        val out = mutableListOf<Item>()
        fun lastDone(key: String) = done.filter { it.item == key && !it.date.isAfter(today) }.maxOfOrNull { it.date }
        fun lastVaccine(vararg names: String): LocalDate? {
            val want = names.map { Catalog.flat(it).trim() }
            return vaccines.filter { v -> !v.date.isAfter(today) && Catalog.flat(v.name).let { n -> want.any { w -> Regex("(?<![a-z0-9])" + Regex.escape(w)).containsMatchIn(n) } } }.maxOfOrNull { it.date }
        }
        fun birthday(a: Int): LocalDate = birth.plusYears(a.toLong())

        /** À refaire tous les [months] mois. */
        fun repeat(key: String, title: String, text: String, last: LocalDate?, months: Long, vaccine: String? = null, url: String) {
            val next = last?.plusMonths(months)
            out += Item(key, title, text, when { last == null -> Status.TODO; next!!.isAfter(today) -> Status.OK; else -> Status.DUE }, last, next, vaccine, url)
        }
        fun once(key: String, title: String, text: String, last: LocalDate?, vaccine: String? = null, url: String) {
            out += Item(key, title, text, if (last != null) Status.OK else Status.TODO, last, null, vaccine, url)
        }

        // ------------------------------------------------ Vaccins
        if (age < 2) out += Item("vax-bebe", "Vaccins du nourrisson", "De 2 à 18 mois, plusieurs vaccins sont obligatoires. Le médecin ou le pédiatre suit le carnet de santé.", Status.TODO, url = VACCINES_URL)
        val dtp = lastVaccine("Diphtérie", "DTP", "dTcaP", "DTCaP", "Tétanos", "Repevax", "Boostrix", "Revaxis", "Coqueluche")
        val steps = if (age >= 6) listOf(6, 11, 25, 45) + generateSequence(65) { it + 10 }.takeWhile { it <= 505 } else emptyList()
        val step = steps.lastOrNull { it <= age }
        if (step != null) {
            // Le rappel de 11 ans se fait entre 11 et 13 ans : pas « en retard » avant ; une dose faite un peu avant l'âge compte
            val okSince = birthday(step).minusYears(if (step >= 25) 5 else 1)
            val next = steps.first { it > age }.let { birthday(it) }
            val text = when (step) {
                6 -> "Rappel à 6 ans, puis entre 11 et 13 ans."
                11 -> "Rappel entre 11 et 13 ans, puis à 25 ans."
                else -> "Rappel à 25, 45 et 65 ans, puis tous les 10 ans, avec la coqueluche."
            }
            out += Item("dtp", "Diphtérie, tétanos, polio, coqueluche", text,
                when { dtp == null -> Status.TODO; dtp.isBefore(okSince) -> Status.DUE; else -> Status.OK }, dtp, if (dtp != null && !dtp.isBefore(okSince)) next else null, "Diphtérie-Tétanos-Polio (DTP)", VACCINES_URL)
        }
        if (age in 1..200 && birth.year >= 1980) once("ror", "Rougeole, oreillons, rubéole", "Deux doses en tout pour les personnes nées depuis 1980. Vérifiez qu'il y en a bien deux dans le carnet.", lastVaccine("ROR", "Rougeole", "Priorix"), "ROR (rougeole, oreillons, rubéole)", VACCINES_URL)
        if (age in 11..26) once("hpv", "Papillomavirus (HPV)", if (age < 15) "Pour les filles et les garçons, 2 doses entre 11 et 14 ans." else "Rattrapage possible jusqu'à 26 ans inclus, en 3 doses.", lastVaccine("Papillomavirus", "HPV", "Gardasil"), "Papillomavirus (HPV)", VACCINES_URL)
        if (age in 11..24) once("acwy", "Méningocoques ACWY", if (age < 15) "Une dose entre 11 et 14 ans, même après un vaccin contre le méningocoque C." else "Rattrapage : une dose entre 15 et 24 ans.", lastVaccine("Méningocoques ACWY", "ACWY", "Nimenrix", "MenQuadfi", "Menveo"), "Méningocoques ACWY", VACCINES_URL)
        if (age >= 65) {
            repeat("grippe", "Grippe", "Chaque automne à partir de 65 ans (et plus tôt en cas de maladie chronique ou de grossesse).", lastVaccine("Grippe", "Efluelda", "Fluad"), 12, "Grippe", VACCINES_URL)
            repeat("covid", "Covid-19", if (age >= 80) "Chaque automne, et une dose de plus au printemps à partir de 80 ans." else "Chaque automne à partir de 65 ans.", lastVaccine("Covid"), if (age >= 80) 6 else 12, "Covid-19", VACCINES_URL)
            once("pneumo", "Pneumocoque", "Une seule dose à partir de 65 ans.", lastVaccine("Pneumocoque", "Prevenar", "Capvaxive"), "Pneumocoque", VACCINES_URL)
            once("zona", "Zona", "Deux doses espacées de 2 mois à partir de 65 ans.", lastVaccine("Zona", "Shingrix", "Zostavax"), "Zona", VACCINES_URL)
        }
        if (age >= 75) once("vrs", "VRS (bronchiolite)", "Une dose à partir de 75 ans (65 ans en cas de maladie respiratoire ou cardiaque chronique).", lastVaccine("VRS", "Abrysvo", "Arexvy", "mResvia"), "VRS (bronchiolite)", VACCINES_URL)

        // ------------------------------------------------ Dépistages
        if (p.sex != "H") {
            if (age in 25..29) repeat("col", "Dépistage du col de l'utérus", "De 25 à 29 ans : deux premiers examens à un an d'écart, puis un tous les 3 ans.", lastDone("col"), 36, url = COL_URL)
            if (age in 30..65) repeat("col", "Dépistage du col de l'utérus", "De 30 à 65 ans : un test HPV tous les 5 ans (3 ans après un dernier frottis).", lastDone("col"), 60, url = COL_URL)
            if (age in 50..74) repeat("sein", "Dépistage du cancer du sein", "De 50 à 74 ans : une mammographie tous les 2 ans, prise en charge à 100 %.", lastDone("sein"), 24, url = BREAST_URL)
        }
        if (age in 50..74) repeat("colon", "Dépistage du cancer colorectal", "De 50 à 74 ans : un test à faire chez soi tous les 2 ans. Le kit se demande en pharmacie, au médecin ou en ligne.", lastDone("colon"), 24, url = COLON_URL)

        // ------------------------------------------------ Rendez-vous
        val brackets = listOf(18..25, 45..50, 60..65, 70..75)
        brackets.firstOrNull { age in it }?.let { b ->
            val last = lastDone("bilan")?.takeIf { !it.isBefore(birthday(b.first)) }
            once("bilan", "Mon bilan prévention", "Un rendez-vous gratuit par tranche d'âge (18-25, 45-50, 60-65 et 70-75 ans), chez un médecin, une sage-femme, un infirmier ou un pharmacien.", last, url = BILAN_URL)
        }
        if (age in 3..24) repeat("dents", "Examen des dents", "Un examen par an, pris en charge à 100 % de 3 à 24 ans (« M'T dents »).", lastDone("dents"), 12, url = DENTAL_URL)
        else if (age >= 25) repeat("dents", "Examen des dents", "Un contrôle par an est conseillé, même sans douleur.", lastDone("dents"), 12, url = DENTAL_URL)
        if (age >= 45) repeat("vue", "Contrôle de la vue", "Un contrôle régulier de la vue et de la pression de l'œil est utile à partir de 45 ans. Le rythme se décide avec l'ophtalmologue.", lastDone("vue"), 36, url = "")

        // ------------------------------------------------ Ce qui vient
        val upcoming = buildList {
            if (p.sex != "H" && age < 25) add(Triple(25, "col", "Dépistage du col de l'utérus"))
            if (p.sex != "H" && age < 50) add(Triple(50, "sein", "Dépistage du cancer du sein"))
            if (age < 50) add(Triple(50, "colon", "Dépistage du cancer colorectal"))
            if (age < 65) add(Triple(65, "zona", "Vaccins grippe, pneumocoque et zona"))
            brackets.firstOrNull { it.first > age }?.let { add(Triple(it.first, "bilan", "Mon bilan prévention")) }
        }
        upcoming.filter { (a, k, _) -> a - age <= 5 && out.none { it.key == k } }.sortedBy { it.first }
            .forEach { (a, k, t) -> out += Item(k, t, "À partir de $a ans.", Status.LATER, next = birthday(a)) }
        return out.sortedBy { listOf(Status.DUE, Status.TODO, Status.OK, Status.LATER).indexOf(it.status) }
    }
}
