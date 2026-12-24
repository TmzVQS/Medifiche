package app.medifiche

import app.medifiche.data.DayMode
import app.medifiche.data.Fmt
import app.medifiche.rx.Posology
import org.junit.Assert.*
import org.junit.Test

class PosologyTest {
    /** Résumé lisible : « 8:1 20:1 comprimé 7j », « ? » si rien n'est rempli. */
    private fun p(s: String): String { val r = Posology.parse(s); return sum(r) }
    private fun sum(r: Posology) = if (!r.understood) "?" else buildString {
        if (r.asNeeded) append("besoin ${Fmt.num(r.doses[0].qty, 2)} max${r.maxPerDay}")
        else append(r.doses.joinToString(" ") { "${it.time.hour}${if (it.time.minute > 0) "h${it.time.minute}" else ""}:${Fmt.num(it.qty, 2)}" })
        r.unit?.let { append(" $it") }
        when (r.dayMode) { DayMode.DAILY -> {}; DayMode.EVERY_N -> append(" /${r.everyN}j"); DayMode.WEEKDAYS -> append(" j${r.weekdays}") }
        r.days?.let { append(" ${it}j") }; r.months?.let { append(" ${it}m") }
    }

    private val good = listOf(
        "1 cp matin et soir pendant 7 jours" to "8:1 20:1 comprimé 7j",
        "1 comprimé 3 fois par jour" to "8:1 12:1 20:1 comprimé",
        "1 cp x 3 / jour" to "8:1 12:1 20:1 comprimé",
        "1 cp x3/j pdt 5 jours" to "8:1 12:1 20:1 comprimé 5j",
        "1 gélule 2x/j" to "8:1 20:1 gélule",
        "1-0-1" to "8:1 20:1", "1 - 1 - 2" to "8:1 12:1 20:2", "1/2-0-1/2" to "8:0,5 20:0,5", "0-0-0-1" to "22:1",
        "1 le matin et 2 le soir" to "8:1 20:2", "Matin : 1 cp, Soir : 2 cp" to "8:1 20:2 comprimé", "matin et soir 1 cp" to "8:1 20:1 comprimé",
        "Un demi-comprimé le soir au coucher" to "22:0,5 comprimé", "Un demi-comprimé au coucher" to "22:0,5 comprimé", "½ cp le matin" to "8:0,5 comprimé", "1 cp et demi le matin" to "8:1,5 comprimé", "1 1/2 cp le soir" to "20:1,5 comprimé",
        "1 comprimé par jour" to "8:1 comprimé", "1 cp/j le matin à jeun" to "8:1 comprimé", "Prendre 1 comprimé le matin avant le petit déjeuner" to "8:1 comprimé",
        "1 sachet matin, midi et soir avant les repas pendant 3 mois" to "8:1 12:1 20:1 sachet 3m",
        "1 cp à chaque repas" to "8:1 12:1 20:1 comprimé", "1 cp aux 3 repas" to "8:1 12:1 20:1 comprimé",
        "1 cp toutes les 8 heures" to "6:1 14:1 22:1 comprimé", "1 cp toutes les 6h si douleur" to "besoin 1 max4 comprimé",
        "1 cp si besoin, max 4 par jour" to "besoin 1 max4 comprimé", "1 gélule en cas de douleur sans dépasser 3 gélules par jour" to "besoin 1 max3 gélule",
        "2 cp si besoin sans dépasser 6 cp par jour" to "besoin 2 max3 comprimé", "1 cp si fièvre > 38,5°C" to "besoin 1 max0 comprimé",
        "1 cp 3 fois par jour si douleur, espacer de 6 heures" to "besoin 1 max3 comprimé",
        "1 comprimé une fois par semaine" to "8:1 comprimé /7j", "1 cp par semaine le lundi" to "8:1 comprimé j1", "1 cp 1 jour sur 2" to "8:1 comprimé /2j", "1 cp le lundi, mercredi et vendredi" to "8:1 comprimé j21",
        "10 gouttes matin et soir" to "8:10 20:10 goutte", "1 goutte dans chaque œil 4 fois par jour" to "8:1 12:1 16:1 20:1 goutte", "5 ml matin et soir" to "8:5 20:5 ml",
        "2 bouffées matin et soir" to "8:2 20:2 bouffée", "12 unités le soir" to "20:12 unité", "1 application matin et soir pendant 15 jours" to "8:1 20:1 application 15j", "Appliquer matin et soir" to "8:1 20:1 application",
        "1 cp à 8h et à 20h" to "8:1 20:1 comprimé", "1 cp à 7h30" to "7h30:1 comprimé", "1 cp matin et soir x 7 j" to "8:1 20:1 comprimé 7j", "1 cp matin et soir pendant 2 semaines" to "8:1 20:1 comprimé 14j",
        "1 cp le matin, QSP 3 mois" to "8:1 comprimé", "1 cp le soir, à renouveler 2 fois" to "20:1 comprimé", "1 cp par jour AR 5 fois NS" to "8:1 comprimé", "deux comprimés le soir" to "20:2 comprimé",
        "2 cp par jour en une prise" to "8:2 comprimé", "1 suppositoire le soir pendant 3 jours" to "20:1 suppositoire 3j", "1 injection par jour" to "8:1 injection",
    )

    /** Doses qui changent, chiffres douteux, mots inconnus : la dose reste vide. */
    private val empty = listOf(
        "3 cp par jour", "2 cp par jour", "1 à 2 cp 3 fois par jour", "1 ou 2 cp le soir", "1 cp", "1 cp x 3", "matin et soir", "500 mg matin et soir", "1 g x 3 / j",
        "3 cp pendant 3 jours puis 2 cp pendant 3 jours", "2 cp le premier jour puis 1 cp", "1 cp matin et soir sauf le dimanche", "Ne pas prendre le soir", "Arrêter 1 cp le soir", "selon INR",
        "1 cp x 3 j", "1 cp x 31j", "1 cp matin et soir x 31j", "1 cp matin et soir 37 jours", "l cp matin et soir", "I cp matin et soir", "1O gouttes le soir", "7 cp matin et soir", "15 cp le soir", "1 cp 9 fois par jour",
        "1 cp matin 2 soir 3", "matin 1 cp soir", "1 cp par jour matin et soir", "1 cp 2 fois par jour matin midi et soir", "1 cp par mois", "3 fois par semaine 1 cp", "1 cp du lundi au vendredi",
        "1 dose-poids 4 fois par jour", "1 dose de 12 kg 4 fois par jour", "15 mg/kg", "1 cp toutes les 4 heures", "1 cp matin et soir blabla", "1 cp 2 gélules le soir", "1 cp le soir, augmenter si besoin", "3/7 cp le matin", "", "   ",
        "1 cp matin et soir pendant 7 jours pendant 3 mois", "1 cuillère matin et soir", "1 cp matin matin", "1 cp 1-0-1", "0-0-0", "12-03-2024", "J1 : 2 cp", "1 cp J0 J7", "1 cp le matin jusqu'à disparition", "1 cp si besoin le lundi",
        "1 cp toutes les 3 semaines et tous les jours", "1,5 goutte le soir", "100 gouttes le soir", "1 cp tous les 3 mois", "1 cp matin et soir, max 1 par jour",
    )

    @Test fun understood() { val bad = good.filter { p(it.first) != it.second }.map { "« ${it.first} » : ${p(it.first)} au lieu de ${it.second} ${Posology.parse(it.first).doubts}" }; assertTrue(bad.joinToString("\n"), bad.isEmpty()) }
    @Test fun leftEmpty() { val bad = empty.filter { p(it) != "?" }.map { "« $it » : ${p(it)}" }; assertTrue(bad.joinToString("\n"), bad.isEmpty()) }
    @Test fun unsureReadingIsEmpty() { for ((s, _) in good) assertFalse(s, Posology.parse(s, sure = false).understood) }
    @Test fun unsureStillWarns() {
        assertTrue(Posology.parse("3 cp pendant 3 jours puis 2 cp", sure = false).doubts.any { "puis" in it })
        assertTrue(Posology.parse("4 cp une fois par semaine", sure = false).doubts.any { "tous les jours" in it })
    }
    @Test fun emptyAlwaysExplained() { for (s in empty) assertTrue(s, Posology.parse(s).doubts.isNotEmpty()) }

    /** Un seul caractère abîmé ne doit pas donner une autre dose sans que rien ne soit vide… sauf si le chiffre lui-même devient un autre chiffre plausible. */
    @Test fun damagedLetterNeverChangesDose() {
        val bad = ArrayList<String>()
        for ((s, want) in good.filter { it.second != "?" }) for (i in s.indices) if (!s[i].isDigit() && s[i] !in "½,") for (r in listOf("", "#", "z", " ")) {
            val t = s.replaceRange(i, i + 1, r); val got = Posology.parse(t); if (!got.understood) continue
            val w = Posology.parse(s)
            if (got.doses.map { it.qty } != w.doses.map { it.qty } || got.doses.map { it.time } != w.doses.map { it.time } && !w.hoursProposed || got.doses.size != w.doses.size || got.dayMode != w.dayMode || got.asNeeded != w.asNeeded || (got.days ?: w.days) != w.days) bad += "« $s » → « $t » : ${sum(got)} au lieu de $want"
        }
        assertTrue("${bad.size}\n" + bad.take(60).joinToString("\n"), bad.isEmpty())
    }
}
