package app.medifiche

import app.medifiche.data.*
import app.medifiche.labs.*
import app.medifiche.reminders.Moments
import app.medifiche.reminders.NextDoseWidget
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class FollowTest {
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 12, 24)
    private fun ms(d: LocalDate, h: Int = 12, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun sym(d: LocalDate, name: String = "Migraine", i: Int = 6, tags: String = "") = Entry(personId = 1, time = ms(d), kind = EntryKind.SYMPTOM, name = name, intensity = i, triggers = tags)
    private fun bp(d: LocalDate, h: Int, s: Double, dd: Double, m: Int = 0) = Entry(personId = 1, time = ms(d, h, m), kind = EntryKind.MEASURE, name = "bp", value = s, value2 = dd)
    private fun t(id: Long = 1, qty: Double = 1.0, start: LocalDate = today.minusDays(100)) = Treatment(id = id, personId = 1, name = "Propranolol", start = start, doses = listOf(Dose(LocalTime.of(8, 0), qty)))

    // ---- Texte d'un PDF remis en lignes
    @Test fun layoutRebuildsColumns() {
        fun p(s: String, x: Float, y: Float) = TextLayout.Piece(s, x, y, s.length * 5f, 10f)
        // Dans le désordre, avec une ligne légèrement décalée
        val lines = TextLayout.lines(listOf(p("1,28", 200f, 100.6f), p("Cholestérol", 10f, 100f), p("total", 68f, 100f), p("g/L", 230f, 100f), p("Urée", 10f, 120f), p("0,35", 200f, 120f)))
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].startsWith("Cholestérol total\t1,28"))
        assertEquals("Urée\t0,35", lines[1])
    }

    // ---- Changements et avant / après
    @Test fun diffFindsOnlyRealChanges() {
        assertEquals(ChangeKind.START, Effect.diff(null, t(), today)!!.kind)
        assertNull(Effect.diff(t(), t().copy(doses = listOf(Dose(LocalTime.of(9, 0)))), today))
        assertNull(Effect.diff(t(), t().copy(stock = 12.0, notes = "x"), today))
        assertEquals(ChangeKind.DOSE, Effect.diff(t(), t(qty = 2.0), today)!!.kind)
        assertEquals(ChangeKind.STOP, Effect.diff(t(), t().copy(archived = true), today)!!.kind)
        assertEquals(ChangeKind.RESUME, Effect.diff(t().copy(archived = true), t(), today)!!.kind)
    }

    @Test fun effectComparesEqualPeriods() {
        val ch = Change(id = 1, personId = 1, treatmentId = 1, name = "Propranolol", date = today.minusDays(30), kind = ChangeKind.START)
        val before = (1L..12L).map { sym(ch.date.minusDays(it * 2)) }
        val after = listOf(sym(ch.date.plusDays(5)), sym(ch.date.plusDays(20)))
        val r = Effect.compute(ch, before + after + sym(ch.date.minusDays(40)), listOf(ch), today)!!
        assertEquals(30, r.days)
        assertEquals(-1, r.lines.single().way)
        assertTrue(r.others.isEmpty())
        // Pas assez de recul : rien n'est dit
        assertNull(Effect.compute(ch.copy(date = today.minusDays(5)), before + after, listOf(ch), today))
        // Journal commencé après le changement : « rien noté » n'est pas « aucun symptôme »
        assertNull(Effect.compute(ch, after, listOf(ch), today))
        assertEquals(listOf("Magnésium"), Effect.compute(ch, before + after + sym(ch.date.minusDays(40)), listOf(ch, ch.copy(id = 2, treatmentId = 2, name = "Magnésium")), today)!!.others)
    }

    @Test fun asksOnceAfterTenDays() {
        val ch = Change(id = 1, personId = 1, treatmentId = 1, name = "x", date = today.minusDays(12), kind = ChangeKind.START)
        assertEquals(ch, Effect.toAsk(listOf(ch), today))
        assertNull(Effect.toAsk(listOf(ch.copy(date = today.minusDays(3))), today))
        assertNull(Effect.toAsk(listOf(ch.copy(date = today.minusDays(90))), today))
        assertNull(Effect.toAsk(listOf(ch, ch.copy(id = 2, date = today.minusDays(1), kind = ChangeKind.FEEDBACK, feeling = 1)), today))
    }

    // ---- Suivis guidés
    @Test fun bloodPressureRuleOfThree() {
        val start = today.minusDays(3)
        val all = (0L..2L).flatMap { d -> listOf(7, 21).flatMap { h -> (0..3).map { bp(start.plusDays(d), h, if (it == 3) 200.0 else 130.0 + it, 80.0, it) } } }
        val r = GuideStats.bp(all, start)
        assertTrue(r.complete)
        assertEquals(18, r.done) // la 4e mesure de chaque série ne compte pas
        assertEquals(131.0, r.sys!!, 0.001)
        assertFalse(GuideStats.bp(all.take(5), start).complete)
        assertNull(GuideStats.bp(emptyList(), start).sys)
    }

    @Test fun cyclesIgnoreForgottenMonths() {
        val s = LocalDate.of(2026, 6, 1)
        val starts = listOf(0L, 28, 58, 86, 150) // un mois oublié entre les deux dernières
        val l = starts.flatMap { o -> (0L..4L).map { sym(s.plusDays(o + it), "Règles", 2) } }
        val c = GuideStats.cycles(l)
        assertEquals(5, c.starts.size)
        assertEquals(listOf(28, 30, 28), c.lengths)
        assertNull(c.next)
        assertEquals(s.plusDays(86 + 29), GuideStats.cycles(l.dropLast(5)).next)
    }

    @Test fun migraineMonthCountsDaysNotCrises() {
        val d = LocalDate.of(2026, 11, 3)
        val rows = GuideStats.month(Guide.MIGRAINE, listOf(sym(d, tags = "Traitement de crise pris"), sym(d), sym(d.plusDays(4))), java.time.YearMonth.of(2026, 11)).toMap()
        assertEquals("2 jours", rows["Jours avec migraine"])
        assertEquals("1 jour", rows["Jours avec traitement de crise"])
    }

    // ---- Prévention
    private fun items(birth: LocalDate, sex: String = "F", v: List<Vaccine> = emptyList(), d: List<PrevDone> = emptyList()) = Prevention.items(Person(id = 1, name = "C", birth = birth, sex = sex), v, d, today).associateBy { it.key }

    @Test fun preventionByAgeAndSex() {
        val w = items(LocalDate.of(1970, 1, 1))
        assertTrue(listOf("sein", "colon", "col", "dtp").all { it in w })
        assertFalse("grippe" in w)
        val m = items(LocalDate.of(1970, 1, 1), "H")
        assertFalse("sein" in m || "col" in m); assertTrue("colon" in m)
        val old = items(LocalDate.of(1945, 5, 5))
        assertTrue(listOf("grippe", "covid", "pneumo", "zona", "vrs").all { it in old })
        assertFalse("sein" in old || "colon" in old)
        assertTrue(Prevention.items(Person(id = 1, name = "C"), emptyList(), emptyList(), today).isEmpty())
        // Bébé, enfant et personne très âgée : pas de plantage
        listOf(0L, 1, 5, 6, 12, 17, 24, 25, 44, 64, 65, 99, 124, 130).forEach { a -> items(today.minusYears(a)); items(today.minusYears(a).plusDays(1), "") }
    }

    @Test fun preventionDueDates() {
        val b = LocalDate.of(1970, 1, 1)
        fun st(d: LocalDate) = items(b, d = listOf(PrevDone(personId = 1, item = "colon", date = d)))["colon"]!!
        assertEquals(Prevention.Status.OK, st(today.minusMonths(10)).status)
        assertEquals(Prevention.Status.DUE, st(today.minusMonths(25)).status)
        fun dtp(d: LocalDate) = items(b, v = listOf(Vaccine(personId = 1, name = "Diphtérie-Tétanos-Polio (DTP)", date = d)))["dtp"]!!
        assertEquals(Prevention.Status.OK, dtp(LocalDate.of(2016, 3, 1)).status) // rappel des 45 ans fait à 46
        assertEquals(LocalDate.of(2035, 1, 1), dtp(LocalDate.of(2016, 3, 1)).next)
        assertEquals(Prevention.Status.DUE, dtp(LocalDate.of(1996, 3, 1)).status)
        assertEquals(Prevention.Status.OK, items(LocalDate.of(1950, 1, 1), v = listOf(Vaccine(personId = 1, name = "Grippe", date = today.minusMonths(2))))["grippe"]!!.status)
    }

    // ---- Voyage
    @Test fun travelQuantities() {
        val n = Travel.needs(listOf(t().copy(stock = 10.0, perBox = 30)), today.plusDays(5), today.plusDays(11), today).single()
        assertEquals(10.0, n.units, 0.0) // 7 jours + 3 de réserve
        assertEquals(5.0, n.missing!!, 0.0) // 5 pris avant le départ
        assertEquals(1, n.boxes)
        assertEquals(LocalTime.of(2, 0), Travel.there(LocalTime.of(20, 0), 360))
        assertTrue(Travel.needs(listOf(t().copy(end = today)), today.plusDays(5), today.plusDays(9), today).isEmpty())
    }

    // ---- Health Connect
    @Test fun importNeverDoubles() {
        fun night(uid: String, h: Double, end: Long) = HealthImport.Item(uid, Entry(personId = 1, time = end, kind = EntryKind.MEASURE, name = "sleep", value = h), end - (h * 3_600_000).toLong())
        val wake = ms(today, 7)
        val a = night("montre", 7.5, wake); val b = night("telephone", 6.0, wake - 600_000)
        assertEquals(listOf("montre"), HealthImport.pick(listOf(b, a), emptyList(), emptySet()).map { it.uid })
        assertTrue(HealthImport.pick(listOf(a), emptyList(), setOf("montre")).isEmpty())
        val e = bp(today, 8, 130.0, 80.0)
        assertTrue(HealthImport.pick(listOf(HealthImport.Item("x", e)), listOf(e.copy(id = 5)), emptySet()).isEmpty())
        assertEquals(1, HealthImport.pick(listOf(HealthImport.Item("x", e)), listOf(e.copy(id = 5, value = 150.0)), emptySet()).size)
    }

    // ---- Widget et SMS
    @Test fun widgetShowsLateThenNext() {
        fun slot(d: LocalDate, h: Int, done: Boolean = false) = DoseSlot(t(), d.atTime(h, 0), Dose(LocalTime.of(h, 0)), if (done) Intake(treatmentId = 1, personId = 1, planned = 0, time = 0, status = IntakeStatus.TAKEN, qty = 1.0) else null)
        val now = today.atTime(10, 0); val names = mapOf(1L to "Camille")
        assertEquals("Pas encore noté", NextDoseWidget.content(listOf(slot(today, 8), slot(today, 20)), now, names, false).head)
        val next = NextDoseWidget.content(listOf(slot(today, 8, true), slot(today, 20)), now, names, false)
        assertEquals("Prochaine prise à 20h00", next.head); assertEquals("Propranolol", next.main)
        assertFalse(NextDoseWidget.content(listOf(slot(today, 20)), now, names, true).toString().contains("Propranolol"))
        assertEquals("Rien à prendre", NextDoseWidget.content(emptyList(), now, names, false).main)
    }

    @Test fun smsHidesDrugByDefault() {
        assertFalse(Moments.smsText("Camille", LocalTime.of(8, 0), null).contains("("))
        assertTrue(Moments.smsText("Camille", LocalTime.of(8, 0), "Propranolol").contains("Propranolol"))
    }

    // ---- ANSM
    @Test fun officialLinks() {
        val (u, t) = Bdpm.link("<a target='_blank' href='https://ansm.sante.fr/x?a=1&amp;b=2'>M&eacute;dicament : l&#039;essentiel</a>")!!
        assertEquals("https://ansm.sante.fr/x?a=1&b=2", u); assertEquals("Médicament : l'essentiel", t)
        assertNull(Bdpm.link("<a href='javascript:alert(1)'>x</a>"))
        assertNull(Bdpm.link("sans lien"))
    }

    // ---- Analyses
    @Test fun sameDayReportsAreMerged() {
        val d = LocalDate.of(2026, 5, 5)
        val l = LabCompare.byDay(listOf(Lab(id = 1, personId = 1, date = d, values = listOf(LabValue(code = "tsh", name = "TSH", value = 2.0, unit = "mUI/L"))),
            Lab(id = 2, personId = 1, date = d, lab = "Labo", values = listOf(LabValue(code = "x:a", name = "A", value = 1.0), LabValue(code = "x:b", name = "B", value = 1.0)))))
        assertEquals(1, l.size); assertEquals(3, l[0].values.size); assertEquals("Labo", l[0].lab)
    }

    @Test fun frenchNumbers() {
        assertEquals("1,28", num(1.28)); assertEquals("4", num(4.0)); assertEquals("0,005", num(0.005)); assertEquals("250\u202F000", num(250000.0)); assertEquals("6500", num(6500.0)); assertEquals("-1,5", num(-1.5))
    }
}
