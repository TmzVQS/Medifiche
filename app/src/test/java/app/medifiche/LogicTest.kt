package app.medifiche

import app.medifiche.data.Repo
import app.medifiche.data.Bdpm
import app.medifiche.data.ConsultSummary
import app.medifiche.data.DayMode
import app.medifiche.data.Dose
import app.medifiche.data.Drug
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Gs1
import app.medifiche.data.Intake
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Person
import app.medifiche.data.Treatment
import app.medifiche.reminders.Reminders
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.datamatrix.DataMatrixWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class LogicTest {
    private val gs = '\u001D'

    @Test fun gs1RawDatamatrix() {
        val c = Gs1.parse("]d2010340093000000117280831" + "10A12B3${gs}21XYZ987")!!
        assertEquals("3400930000001", c.cip13)
        assertEquals(LocalDate.of(2028, 8, 31), c.expiry)
        assertEquals("A12B3", c.lot)
        assertEquals("XYZ987", c.serial)
    }

    @Test fun gs1SerialBeforeLotAndDayZero() {
        // Ordre différent, jour « 00 » = fin du mois
        val c = Gs1.parse("${gs}0103400949497294" + "21ABCDEF${gs}172702001" + "0LOT77")!!
        assertEquals("3400949497294", c.cip13)
        assertEquals(LocalDate.of(2027, 2, 28), c.expiry)
        assertEquals("LOT77", c.lot)
        assertEquals("ABCDEF", c.serial)
    }

    @Test fun gs1Bracketed() {
        val c = Gs1.parse("(01)03400949497294(17)261130(10)X1")!!
        assertEquals("3400949497294", c.cip13)
        assertEquals(LocalDate.of(2026, 11, 30), c.expiry)
        assertEquals("X1", c.lot)
    }

    @Test fun plainCodes() {
        assertEquals("3400949497294", Gs1.parse("3400949497294")!!.cip13)
        assertEquals("4949729", Gs1.parse("4949729")!!.cip7)
        assertTrue(Gs1.validEan13("3400949497294"))
        assertNull(Gs1.parse("hello"))
    }

    /** Un vrai Datamatrix GS1 généré puis relu par ZXing, comme le fait le scanner. */
    @Test fun datamatrixRoundTrip() {
        val content = "0103400949497294" + "17280831" + "10AB12" + gs + "21SER1"
        val m = DataMatrixWriter().encode(content, BarcodeFormat.DATA_MATRIX, 200, 200, mapOf(EncodeHintType.GS1_FORMAT to true))
        val w = m.width; val h = m.height
        val px = IntArray(w * h) { i -> if (m.get(i % w, i / w)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        // Marge blanche autour, comme sur une boîte
        val pad = 20
        val W = w + 2 * pad; val H = h + 2 * pad
        val big = IntArray(W * H) { 0xFFFFFFFF.toInt() }
        for (y in 0 until h) for (x in 0 until w) big[(y + pad) * W + x + pad] = px[y * w + x]
        val r = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(W, H, big))),
            mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.DATA_MATRIX), DecodeHintType.TRY_HARDER to true))
        val c = Gs1.parse(r.text)
        assertNotNull("lu : ${r.text}", c)
        assertEquals("3400949497294", c!!.cip13)
        assertEquals(LocalDate.of(2028, 8, 31), c.expiry)
        assertEquals("AB12", c.lot)
        assertEquals("SER1", c.serial)
    }

    @Test fun drugListOnceAMonth() {
        val day = 86_400_000L; val now = 1000 * day
        assertTrue(app.medifiche.data.Bdpm.listDue(now, now - 31 * day, 0))
        assertFalse(app.medifiche.data.Bdpm.listDue(now, now - 29 * day, 0))
        // Échec il y a deux heures : pas de nouvel essai avant le lendemain
        assertFalse(app.medifiche.data.Bdpm.listDue(now, now - 40 * day, now - day / 12))
        assertTrue(app.medifiche.data.Bdpm.listDue(now, now + 5 * day, 0))
    }

    @Test fun occurrencesAndStock() {
        val t = Treatment(personId = 1, name = "X", doses = listOf(Dose(LocalTime.of(8, 0), 1.0), Dose(LocalTime.of(20, 0), 0.5)),
            start = LocalDate.of(2026, 1, 1), stock = 15.0)
        val occ = t.occurrences(LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 3, 0, 0))
        assertEquals(4, occ.size)
        assertEquals(1.5, t.perDay, 1e-9)
        assertEquals(10, t.daysLeft)

        val w = t.copy(dayMode = DayMode.WEEKDAYS, weekdays = 0b0000101) // lundi, mercredi
        // 5 janvier 2026 = lundi
        val wOcc = w.occurrences(LocalDateTime.of(2026, 1, 5, 0, 0), LocalDateTime.of(2026, 1, 12, 0, 0))
        assertEquals(4, wOcc.size)

        val n = t.copy(dayMode = DayMode.EVERY_N, everyN = 3)
        assertEquals(listOf(1, 4, 7), n.occurrences(LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 9, 0, 0))
            .map { it.first.dayOfMonth }.distinct())

        val ended = t.copy(end = LocalDate.of(2026, 1, 1))
        assertEquals(2, ended.occurrences(LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 5, 0, 0)).size)
    }

    @Test fun nextReminder() {
        val a = Treatment(id = 1, personId = 1, name = "A", doses = listOf(Dose(LocalTime.of(8, 0))), start = LocalDate.of(2026, 1, 1))
        val b = Treatment(id = 2, personId = 2, name = "B", doses = listOf(Dose(LocalTime.of(12, 30))), start = LocalDate.of(2026, 1, 1))
        val off = b.copy(id = 3, remind = false, doses = listOf(Dose(LocalTime.of(9, 0))))
        assertEquals(LocalDateTime.of(2026, 1, 2, 12, 30), Reminders.nextDue(listOf(a, b, off), LocalDateTime.of(2026, 1, 2, 8, 0)))
        assertEquals(LocalDateTime.of(2026, 1, 3, 8, 0), Reminders.nextDue(listOf(a, b, off), LocalDateTime.of(2026, 1, 2, 12, 30)))
    }

    @Test fun nextReminderFarAway() {
        val from = LocalDateTime.of(2026, 1, 2, 12, 0)
        val t = Treatment(id = 1, personId = 1, name = "A", doses = listOf(Dose(LocalTime.of(8, 0))), start = LocalDate.of(2026, 1, 1))
        // Tous les 30 jours, ou début dans deux mois : au-delà des 8 jours regardés auparavant
        assertEquals(LocalDateTime.of(2026, 1, 31, 8, 0), t.copy(dayMode = DayMode.EVERY_N, everyN = 30).nextAfter(from))
        assertEquals(LocalDateTime.of(2026, 3, 1, 8, 0), t.copy(start = LocalDate.of(2026, 3, 1)).nextAfter(from))
        assertEquals(null, t.copy(end = LocalDate.of(2026, 1, 2)).nextAfter(from))
        assertEquals(null, t.copy(dayMode = DayMode.WEEKDAYS, weekdays = 0).nextAfter(from))
        // À l'heure pile, la prise est en train d'être rappelée : la suivante est demain
        assertEquals(LocalDateTime.of(2026, 1, 3, 8, 0), t.nextAfter(LocalDateTime.of(2026, 1, 2, 8, 0)))
    }

    @Test fun changedHourIsTheSameDose() {
        val h = 3_600_000L
        fun taken(at: Long) = Intake(treatmentId = 1, personId = 1, planned = at, time = at, status = IntakeStatus.TAKEN, qty = 1.0)
        // Prise à 8 h, traitement déplacé à 9 h : déjà prise ; celle du soir reste à prendre
        assertEquals(listOf(8 * h, null), Repo.matchIntakes(listOf(9 * h, 20 * h), listOf(taken(8 * h)), Repo.SAME_DOSE_MS).map { it?.planned })
        // Prise du matin supprimée : elle ne valide pas celle du soir
        assertEquals(listOf<Long?>(null), Repo.matchIntakes(listOf(20 * h), listOf(taken(8 * h)), Repo.SAME_DOSE_MS).map { it?.planned })
        // L'heure exacte passe avant la plus proche, et une prise ne sert qu'une fois
        assertEquals(listOf(null, 9 * h), Repo.matchIntakes(listOf(8 * h, 9 * h), listOf(taken(9 * h)), Repo.SAME_DOSE_MS).map { it?.planned })
        assertEquals(listOf(8 * h, 10 * h), Repo.matchIntakes(listOf(9 * h, 10 * h), listOf(taken(8 * h), taken(10 * h)), Repo.SAME_DOSE_MS).map { it?.planned })
    }

    @Test fun reminderNumbersDoNotCollide() {
        val day = 29_000_000L * 60_000
        val codes = HashSet<Int>()
        for (t in 1L..40L) for (m in 0 until 1440 step 5) assertTrue(codes.add(Reminders.slotCode(t, day + m * 60_000L)))
    }

    @Test fun treatmentFormChecks() {
        val d = app.medifiche.ui.TreatmentDraft(Treatment(personId = 1, name = "X", start = LocalDate.of(2026, 1, 10)))
        assertEquals(false, d.changed)
        assertEquals(null, d.problem())
        // « Ajouter une prise » ne propose jamais deux fois la même heure
        repeat(12) { d.doses.add(Dose(d.freeTime())) }
        assertEquals(13, d.doses.map { it.time }.distinct().size)
        assertEquals(null, d.problem())
        assertEquals(true, d.changed)
        d.doses.add(d.doses.first())
        assertTrue(d.problem()!!.contains("même heure"))
        d.doses.removeAt(d.doses.lastIndex)
        d.end = LocalDate.of(2026, 1, 9)
        assertTrue(d.problem()!!.contains("date de fin"))
        d.end = null
        d.dayMode = DayMode.WEEKDAYS; d.weekdays = 0
        assertTrue(d.problem()!!.contains("au moins un jour"))
        d.name = " "
        assertTrue(d.problem()!!.contains("nom"))
    }

    @Test fun summaryHighlights() {
        val zone = ZoneId.of("Europe/Paris")
        val p = Person(id = 1, name = "Léa", allergies = "Pénicilline")
        val from = LocalDate.of(2026, 3, 1)
        val to = LocalDate.of(2026, 3, 14)
        fun ms(d: Int, h: Int) = LocalDateTime.of(2026, 3, d, h, 0).atZone(zone).toInstant().toEpochMilli()
        val entries = listOf(
            Entry(personId = 1, time = ms(2, 9), kind = EntryKind.SYMPTOM, name = "Migraine", intensity = 3, areas = "Tempes"),
            Entry(personId = 1, time = ms(4, 9), kind = EntryKind.SYMPTOM, name = "Migraine", intensity = 4, areas = "Tempes"),
            Entry(personId = 1, time = ms(9, 9), kind = EntryKind.SYMPTOM, name = "Migraine", intensity = 7, triggers = "Écrans"),
            Entry(personId = 1, time = ms(12, 9), kind = EntryKind.SYMPTOM, name = "Migraine", intensity = 8),
            Entry(personId = 1, time = ms(5, 9), kind = EntryKind.MEASURE, name = "temp", value = 38.4),
        )
        val ibu = Treatment(id = 5, personId = 1, name = "Ibuprofène", asNeeded = true, start = from)
        val daily = Treatment(id = 6, personId = 1, name = "Levothyrox", doses = listOf(Dose(LocalTime.of(7, 0))), start = from.minusDays(1))
        val intakes = listOf(
            Intake(treatmentId = 5, personId = 1, planned = 0, time = ms(9, 10), status = IntakeStatus.TAKEN, qty = 1.0),
            Intake(treatmentId = 5, personId = 1, planned = 0, time = ms(12, 10), status = IntakeStatus.TAKEN, qty = 1.0),
            Intake(treatmentId = 5, personId = 1, planned = 0, time = ms(12, 20), status = IntakeStatus.TAKEN, qty = 1.0),
        ) + (1..14).filter { it % 2 == 0 }.map { d ->
            Intake(treatmentId = 6, personId = 1, planned = ms(d, 7), time = ms(d, 7), status = IntakeStatus.TAKEN, qty = 1.0)
        }
        val s = ConsultSummary.build(p, null, from, to, entries, listOf(ibu, daily), intakes, emptyList(), zone, LocalDateTime.of(2026, 3, 20, 12, 0))
        val mig = s.symptoms.single()
        assertEquals(4, mig.days)
        assertEquals(5.5, mig.avg!!, 1e-9)
        assertTrue(mig.trend!! >= 1.0)
        val ibuA = s.treatments.first { it.treatment.id == 5L }
        assertEquals(3, ibuA.asNeededCount)
        assertEquals(2, ibuA.asNeededDays)
        val lev = s.treatments.first { it.treatment.id == 6L }
        assertEquals(14, lev.planned)
        assertEquals(50, lev.percent)
        val h = s.highlights().joinToString("\n")
        assertTrue(h, h.contains("Migraine : 4 jours sur 14") && h.contains("en hausse"))
        assertTrue(h, h.contains("Ibuprofène (si besoin) : pris 3 fois, 2 jours"))
        assertTrue(h, h.contains("Levothyrox : 50 %"))
        assertTrue(h, h.contains("Fièvre"))
        val text = s.text()
        assertTrue(text.contains("Allergies : Pénicilline"))
    }

    @Test fun drugHelpers() {
        assertEquals("AMOXICILLINE/ACIDE CLAVULANIQUE 100 mg/12,5 mg ENFANTS", Drug("1", "AMOXICILLINE/ACIDE CLAVULANIQUE 100 mg/12,5 mg ENFANTS, poudre pour suspension buvable", "", "", "", true).shortName)
        assertEquals(30, Drug.boxUnits("plaquette(s) PVC PVDC aluminium de 30 comprimé(s)"))
        assertEquals(30, Drug.boxUnits("2 plaquette(s) thermoformée(s) aluminium de 15 comprimé(s)"))
        assertNull(Drug.boxUnits("1 flacon(s) en verre de 100 ml"))
        assertEquals("gélule", Drug.unitFor("gélule"))
        assertEquals("comprimé", Drug.unitFor("comprimé pelliculé sécable"))
        assertEquals("doliprane 1000 mg comprime", Bdpm.norm("DOLIPRANE 1000 mg, comprimé"))
        assertEquals("é", Bdpm.decode("é".toByteArray(Charsets.UTF_8)))
        assertEquals("é", Bdpm.decode(byteArrayOf(0xE9.toByte())))
    }
}
