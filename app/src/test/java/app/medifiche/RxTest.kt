package app.medifiche

import app.medifiche.data.Drug
import app.medifiche.data.Fmt
import app.medifiche.rx.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.zip.GZIPInputStream

/** Sur la vraie base publique des médicaments (extrait du 24/12/2026). Ordonnances entièrement inventées. */
class RxTest {
    companion object {
        val all: List<Drug> by lazy {
            GZIPInputStream(RxTest::class.java.getResourceAsStream("/bdpm-test.tsv.gz")!!).bufferedReader().readLines().map { it.split('\t') }
                .map { f -> Drug(f[0], f[1], f[2], "", f[3], f[4] == "1", f[5].split('|', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()) }
        }
        val drugs by lazy { RxDrugs(all) }
    }

    private fun parse(vararg l: String) = RxParser.parse(l.mapIndexed { i, s -> RxLine(s, 0, i / 100f, (i + 1) / 100f) }, drugs)
    private fun show(i: RxItem) = "${if (i.match.sure) i.match.picks[0].name else "?" + i.match.picks.size} | " +
        (if (i.posology.understood) i.posology.doses.joinToString(" ") { "${it.time.hour}:${Fmt.num(it.qty, 2)}" } + (if (i.posology.asNeeded) " besoin${i.posology.maxPerDay}" else "") + (i.posology.days?.let { " ${it}j" } ?: "") else "?")

    private fun f(d: Drug) = RxDrugs.form(d.name.substringAfter(", ", "") + " " + d.form)

    @Test fun names() {
        println("labos : " + drugs.labs.sorted())
        val cases = listOf(
            "DOLIPRANE 1000 mg, comprimé" to "DOLIPRANE 1000 mg", "Doliprane 1 g cp" to "DOLIPRANE 1000 mg", "DOLIPRANE 1000 mg" to "?", "DOLIPRANE" to "?", "DOLIPRANE 1500 mg cp" to "?",
            "LEVOTHYROX 75 µg cp" to "LEVOTHYROX 75 microgrammes", "LEVOTHYROX 75 microgrammes" to "LEVOTHYROX 75 microgrammes", "LEVOTHYROX 0,075 mg" to "LEVOTHYROX 75 microgrammes", "LEVOTHYROX 75" to "?", "LEVOTHYROX 75 mg" to "?",
            "AMOXICILLINE 500 mg gélule" to "AMOXICILLINE 500 mg", "AMOXICILLINE BIOGARAN 500 mg gélule" to "AMOXICILLINE BIOGARAN 500 mg", "AMOXICILINE 500 mg gélule" to "?", "DOLIPRAME 1000 mg cp" to "?",
            "SPASFON" to "?", "SPASFON LYOC 80 mg" to "SPASFON LYOC 80 mg", "KARDEGIC 75 mg" to "KARDEGIC 75 mg", "PARACETAMOL 1 g comprimé" to "PARACETAMOL 1 g", "PREVISCAN 20 mg" to "PREVISCAN 20 mg",
            "METFORMINE 1000 mg cp" to "METFORMINE 1000 mg", "TRAMADOL 50 mg gélule" to "TRAMADOL 50 mg", "TRAMADOL LP 100 mg cp" to "TRAMADOL LP 100 mg", "TAHOR 10 mg" to "TAHOR 10 mg", "OMEPRAZOLE 20 mg gélule" to "OMEPRAZOLE 20 mg", "RAMIPRIL 5 mg cp" to "RAMIPRIL 5 mg",
            "BISOPROLOL 2,5 mg cp" to "BISOPROLOL 2,5 mg", "BISOPROLOL 25 mg cp" to "?", "ZYMAD 10 000 UI/ml" to "ZYMAD 10 000 UI/ml", "ELIQUIS 5 mg" to "ELIQUIS 5 mg", "AUGMENTIN 1 g/125 mg sachet" to "AUGMENTIN 1 g/125 mg", "AUGMENTIN 1 g sachet" to "?",
        )
        val out = cases.map { (s, want) -> val m = drugs.match(s); Triple(s, want, if (m.sure) m.picks[0].name else "?") to m }
        println(out.joinToString("\n") { (t, m) -> "${if (t.second == t.third) "ok " else "NON"} ${t.first} → ${t.third} (voulu ${t.second}) ${m.picks.size} ${m.doubts} ${m.picks.take(3).map { it.name + "/" + it.form }}" })
        val bad = out.filter { it.first.second != it.first.third }
        assertTrue(bad.joinToString("\n") { "${it.first} ${it.second.doubts} ${it.second.picks.take(4).map { p -> p.name + "/" + p.form }}" }, bad.isEmpty())
    }

    /** Chaque médicament vendu, écrit tel quel : jamais un autre retenu d'office. */
    @Test fun wholeBaseNeverWrong() {
        var sure = 0; var n = 0; val bad = ArrayList<String>()
        for (d in all) if (d.marketed && " (" !in d.name.substringBefore(" (rapport")) {
            n++
            val m = drugs.match(d.name.substringBefore(" ("))
            if (!m.sure) continue
            sure++
            val p = m.picks[0]
            if (RxDrugs.strengths(p.name) != RxDrugs.strengths(d.shortName) || p.drug != null && RxDrugs.words(p.name).toSet() != RxDrugs.words(d.shortName).toSet() || p.drug != null && f(p.drug!!) != f(d)) bad += "${d.name} → ${p.name} / ${p.form}"
        }
        println("base : $n vendus, $sure reconnus sans hésiter, ${bad.size} faux")
        assertTrue(bad.take(40).joinToString("\n"), bad.isEmpty())
    }

    /** Une lettre ou un chiffre abîmé : le médicament n'est retenu que si ce qui est écrit existe vraiment à la lettre. */
    @Test fun damagedNames() {
        val r = java.util.Random(7); val bad = ArrayList<String>(); var sure = 0; var n = 0
        val list = all.filter { it.marketed }
        repeat(6000) {
            val d = list[r.nextInt(list.size)]; val s = d.shortName; val i = r.nextInt(s.length)
            val c = if (s[i].isDigit()) '0' + r.nextInt(10) else 'A' + r.nextInt(26)
            val t = s.replaceRange(i, i + 1, c.toString()); if (t.equals(s, true)) return@repeat
            n++
            val m = drugs.match(t + " " + d.form); if (!m.sure) return@repeat
            sure++
            val p = m.picks[0]
            if (RxDrugs.strengths(p.name) != RxDrugs.strengths(t) || !RxDrugs.words(p.name).all { it in RxDrugs.words(t) }) bad += "$t → ${p.name}"
        }
        println("abîmés : $n essais, $sure retenus")
        assertTrue(bad.take(40).joinToString("\n"), bad.isEmpty())
    }

    @Test fun wholePrescription() {
        val r = parse("Docteur Claire MARTIN", "Médecine générale", "12 rue des Lilas 44000 NANTES", "Tél : 02 40 00 00 00", "RPPS 10001234567", "Nantes, le 20/12/2026", "Mme Jeanne DUPONT", "Née le 14/05/1958   68 ans", "Poids : 64 kg",
            "1) AMOXICILLINE 500 mg, gélule", "1 gélule matin, midi et soir pendant 7 jours",
            "2) DOLIPRANE 1000 mg cp : 1 cp toutes les 6 heures si douleur, max 3 par jour",
            "3) KARDEGIC 75 mg, poudre pour solution buvable en sachet", "1 sachet le midi pendant le repas", "QSP 3 mois",
            "- PREDNISOLONE 20 mg cp effervescent", "3 cp le matin pendant 3 jours puis 2 cp pendant 2 jours",
            "Séances de kinésithérapie respiratoire", "A renouveler 2 fois", "Signature")
        println(r.items.joinToString("\n") { show(it) + " ## " + it.doubts }); println(r.leftover.map { it.text })
        assertEquals(LocalDate.of(2026, 12, 20), r.date); assertEquals(LocalDate.of(1958, 5, 14), r.birth); assertEquals("Dr Claire MARTIN", r.prescriber)
        assertEquals(4, r.items.size)
        assertEquals("AMOXICILLINE 500 mg | 8:1 12:1 20:1 7j", show(r.items[0]))
        assertEquals("DOLIPRANE 1000 mg | 8:1 besoin3", show(r.items[1]))
        assertEquals("KARDEGIC 75 mg | 12:1", show(r.items[2]))
        assertTrue(!r.items[3].posology.understood)
    }

    @Test fun weeklyMethotrexate() {
        assertFalse(parse("METHOTREXATE 2,5 mg cp", "4 cp le lundi matin et le soir tous les jours").items[0].posology.understood)
        val day = parse("NOVATREX 2,5 mg cp", "1 cp par jour").items[0]
        assertFalse(day.posology.understood); assertTrue(day.doubts.any { "SEMAINE" in it })
        val week = parse("IMETH 10 mg cp", "1 cp une fois par semaine le lundi").items[0]
        assertTrue(week.posology.understood); assertEquals(1, week.posology.weekdays); assertTrue(week.doubts.any { "SEMAINE" in it })
    }

    /** Rien de ce qui est écrit ne disparaît, sauf l'en-tête. */
    @Test fun nothingLost() {
        val r = parse("Ordonnance", "Arrêter le KARDEGIC", "DOLIPRAME 1000 mg cp", "1 cp matin et soir", "TRUCMUCHE 40 mg", "1 le soir", "KARDEGIC 75 mg", "1 par jour", "KARDEGIC 160 mg", "1 par jour")
        assertEquals(listOf("Arrêter le KARDEGIC"), r.leftover.map { it.text })
        assertEquals(4, r.items.size)
        assertFalse(r.items[0].match.sure); assertTrue(r.items[0].match.picks.any { it.name.startsWith("DOLIPRANE") }); assertFalse(r.items[1].match.sure)
        assertTrue("écrit deux fois", r.items.takeLast(2).none { it.posology.understood })
    }

    @Test fun unsureLineFillsNothing() {
        val r = RxParser.parse(listOf(RxLine("KARDEGIC 75 mg sachet", sure = false), RxLine("1 sachet le midi", sure = false)), drugs)
        assertFalse(r.items[0].match.sure); assertFalse(r.items[0].posology.understood); assertFalse(r.items[0].ready)
    }

    @Test fun unitsMustAgree() {
        assertEquals(Triple("comprimé", true, null), RxFill.unit("comprimé", "comprimé"))
        assertTrue(RxFill.unit(null, "gélule").second)
        // « 1 matin et soir » d'un sirop ou d'une insuline : la dose est vidée
        for (u in listOf("ml", "goutte", "injection", "bouffée", "application", "unité")) { assertFalse(u, RxFill.unit(null, u).second); assertNotNull(RxFill.unit(null, u).third) }
        assertFalse(RxFill.unit("ml", "goutte").second); assertFalse(RxFill.unit("goutte", "ml").second)
        RxFill.unit("sachet", "comprimé").let { assertTrue(it.second); assertNotNull(it.third) }
    }

    @Test fun alreadyTaken() {
        val today = LocalDate.of(2026, 12, 24)
        val old = app.medifiche.data.Treatment(id = 1, personId = 1, name = "DAFALGAN 500 mg", substances = "Paracétamol", start = today.minusDays(9))
        assertEquals(1, RxFill.already(listOf(old), "", "DOLIPRANE 1000 mg", "Paracétamol", today).size)
        assertEquals(0, RxFill.already(listOf(old), "", "KARDEGIC 75 mg", "Acétylsalicylate de dl-lysine", today).size)
        assertEquals(0, RxFill.already(listOf(old.copy(end = today.minusDays(1))), "", "DOLIPRANE 1000 mg", "Paracétamol", today).size)
        assertEquals(0, RxFill.already(listOf(old.copy(archived = true)), "", "DOLIPRANE 1000 mg", "Paracétamol", today).size)
    }

    @Test fun junkAndTables() {
        val r = parse("TRAMADOL LP 100 mg cp", "1 cp le matin", "$) ELIQUIS 2,5 mg cp", "1 cp matin et soir", "; KARDEGIC 75 mg sachet", "1 sachet le midi")
        assertEquals(listOf("TRAMADOL LP 100 mg", "ELIQUIS 2,5 mg", "KARDEGIC 75 mg"), r.items.map { it.match.picks.firstOrNull()?.name })
        // Tableau matin / midi / soir : les colonnes ne sont pas devinées
        assertFalse(parse("DOLIPRANE 1000 mg cp\t1\t1\t1").items[0].posology.understood)
        assertFalse(parse("DOLIPRANE 1000 mg cp\t1\t\t1").items[0].posology.understood)
        val d = RxParser.parse(listOf(RxLine("Nantes, le 24/08/2008", sure = false), RxLine("Née le 14/05/1938", sure = false)), drugs)
        assertNull(d.date); assertNull(d.birth)
        assertEquals(LocalDate.of(2026, 12, 20), parse("Nantes, le 20/12/2026\t4").date)
    }

    /** Les deux lectures doivent être d'accord. */
    @Test fun twoReadings() {
        fun m(a: String, b: String) = RxReader.merge(listOf(RxLine(a, 0, .1f, .12f)), listOf(RxLine(b, 0, .1f, .12f)))[0].sure
        assertTrue(m("1 cp matin et soir", "1 cp  matin et soir.")); assertTrue(m("BISOPROLOL 2,5 mg", "BISOPROLOL 2,5 mg |"))
        for ((a, b) in listOf("1 cp" to "7 cp", "2,5 mg" to "25 mg", "1/2 cp" to "12 cp", "1-0-1" to "1-01", "1 cp matin" to "1 cp matin et soir", "3/j" to "3 j", "1.5 mg" to "15 mg", "0,5 mg" to "0 5 mg")) assertFalse("$a / $b", m(a, b))
        val r = RxReader.merge(listOf(RxLine("A cp matin", 0, .1f, .12f)), listOf(RxLine("KARDEGIC 75 mg", 0, .3f, .32f)))
        assertEquals(2, r.size); assertTrue(r.none { it.sure })
    }

    /** La table est effacée, jamais le texte. */
    @Test fun tableHidden() {
        val w = 100; val h = 140; val g = ByteArray(w * h) { i -> val x = i % w; val y = i / w; (if (x < 15 || x > 85 || y < 10 || y > 130) 80 else if (y == 60 && x in 30..60) 20 else 230).toByte() }
        val m = PageMask.outside(g, w, h)!!
        assertTrue(m[5 * w + 5]); assertFalse(m[60 * w + 45]); assertFalse(m[60 * w + 31])
        assertNull("feuille plein cadre", PageMask.outside(ByteArray(w * h) { 230.toByte() }, w, h))
    }
}
