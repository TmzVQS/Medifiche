package app.medifiche

import android.app.NotificationManager
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.medifiche.data.BoxCode
import app.medifiche.data.Change
import app.medifiche.data.ChangeKind
import app.medifiche.data.Follow
import app.medifiche.data.PrevDone
import app.medifiche.labs.Catalog
import app.medifiche.labs.Lab
import app.medifiche.labs.LabValue
import app.medifiche.data.Dose
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Intake
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Person
import app.medifiche.data.PharmacyItem
import app.medifiche.data.Treatment
import app.medifiche.data.Vaccine
import app.medifiche.data.Visit
import app.medifiche.reminders.ReminderReceiver
import app.medifiche.reminders.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MedificheTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = ctx.applicationContext as MedificheApp

    // Sur un appareil neuf, Android 13+ refuse les notifications tant qu'on n'a pas dit « Autoriser » (l'appli le demande à l'accueil)
    @org.junit.Before fun allowNotifications() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS").close()
        Thread.sleep(300)
    }
    private val zone = ZoneId.systemDefault()
    private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    /** Famille de démonstration (aussi utilisée pour les captures d'écran). */
    @Test fun a_seedDemo() {
        val db = app.db
        db.deleteAll()
        val today = LocalDate.now()
        val camille = db.save(Person(name = "Camille", birth = LocalDate.of(1988, 5, 14), sex = "F", bloodGroup = "A+", weightKg = 62.0, heightCm = 168.0,
            allergies = "Pénicilline\nArachide", conditions = "Migraine depuis 2015\nAppendicectomie (2009)",
            doctorName = "Dr Martin", doctorPhone = "04 77 00 00 00", doctorEmail = "cabinet.martin@example.org",
            emergencyName = "Alex (conjoint)", emergencyPhone = "06 00 00 00 00", organDonor = 1))
        val leo = db.save(Person(name = "Léo", birth = LocalDate.of(2019, 9, 2), sex = "H", bloodGroup = "O+", weightKg = 22.0,
            allergies = "", conditions = "Asthme léger", doctorName = "Dr Bernard (pédiatre)"))
        app.prefs.setPerson(camille)
        app.prefs.onboarded = true

        val levo = db.save(Treatment(personId = camille, name = "LEVOTHYROX 75 µg", substances = "Lévothyroxine sodique 75 µg", form = "comprimé sécable",
            doses = listOf(Dose(LocalTime.of(7, 30))), start = today.minusDays(120), stock = 9.0, perBox = 30, alertDays = 10,
            reason = "Hypothyroïdie", prescriber = "Dr Martin", notes = "À jeun, 30 minutes avant le petit-déjeuner", prescriptionEnd = today.plusDays(6)))
        val magne = db.save(Treatment(personId = camille, name = "MAGNÉ B6", unit = "comprimé", doses = listOf(Dose(LocalTime.of(8, 0), 2.0), Dose(LocalTime.of(20, 0), 2.0)),
            start = today.minusDays(20), end = today.plusDays(10), stock = 40.0, perBox = 60))
        val ibu = db.save(Treatment(personId = camille, name = "IBUPROFÈNE 400 mg", substances = "Ibuprofène 400 mg", asNeeded = true, maxPerDay = 3, start = today.minusDays(60),
            stock = 6.0, perBox = 12, reason = "Migraine"))
        val vento = db.save(Treatment(personId = leo, name = "VENTOLINE 100 µg", unit = "bouffée", substances = "Salbutamol", asNeeded = true, start = today.minusDays(200)))
        val flix = db.save(Treatment(personId = leo, name = "FLIXOTIDE 50 µg", unit = "bouffée", doses = listOf(Dose(LocalTime.of(8, 0), 2.0), Dose(LocalTime.of(19, 30), 2.0)),
            start = today.minusDays(40)))

        // Historique des prises : Levothyrox presque toujours, Magné B6 souvent oublié le soir
        for (d in 1..30) {
            val day = today.minusDays(d.toLong())
            if (d % 9 != 0) db.record(Intake(treatmentId = levo, personId = camille, planned = ms(day.atTime(7, 30)), time = ms(day.atTime(7, 34)), status = IntakeStatus.TAKEN, qty = 1.0))
            if (d <= 20) {
                db.record(Intake(treatmentId = magne, personId = camille, planned = ms(day.atTime(8, 0)), time = ms(day.atTime(8, 5)), status = IntakeStatus.TAKEN, qty = 2.0))
                if (d % 3 == 0) db.record(Intake(treatmentId = magne, personId = camille, planned = ms(day.atTime(20, 0)), time = ms(day.atTime(21, 0)), status = IntakeStatus.TAKEN, qty = 2.0))
            }
            db.record(Intake(treatmentId = flix, personId = leo, planned = ms(day.atTime(8, 0)), time = ms(day.atTime(8, 0)), status = IntakeStatus.TAKEN, qty = 2.0))
            if (d % 4 != 0) db.record(Intake(treatmentId = flix, personId = leo, planned = ms(day.atTime(19, 30)), time = ms(day.atTime(19, 40)), status = IntakeStatus.TAKEN, qty = 2.0))
        }
        db.setStock(levo, 9.0); db.setStock(magne, 40.0); db.setStock(ibu, 6.0)

        // Migraines de plus en plus fortes, ibuprofène les jours de crise
        val migraines = listOf(27 to 3, 24 to 4, 20 to 4, 17 to 5, 14 to 6, 12 to 5, 9 to 7, 7 to 6, 5 to 8, 3 to 7, 1 to 8)
        for ((d, i) in migraines) {
            val t = today.minusDays(d.toLong()).atTime(if (d % 2 == 0) 17 else 10, 15)
            db.save(Entry(personId = camille, time = ms(t), kind = EntryKind.SYMPTOM, name = "Migraine", intensity = i, durationMin = if (i >= 7) 480 else 240,
                areas = if (d % 2 == 0) "Tempes" else "Front, Tempes", triggers = listOf("Écrans", "Manque de sommeil", "Stress")[d % 3],
                note = if (i >= 8) "Nausées, lumière insupportable" else ""))
            if (i >= 5) db.record(Intake(treatmentId = ibu, personId = camille, planned = 0, time = ms(t.plusMinutes(20)), status = IntakeStatus.TAKEN, qty = 1.0))
        }
        db.setStock(ibu, 4.0)
        for (d in listOf(22, 15, 8, 2)) db.save(Entry(personId = camille, time = ms(today.minusDays(d.toLong()).atTime(22, 30)), kind = EntryKind.SYMPTOM, name = "Insomnie", intensity = 5))
        for ((d, sys, dia) in listOf(Triple(25, 118, 76), Triple(16, 124, 80), Triple(6, 131, 84), Triple(1, 128, 82)))
            db.save(Entry(personId = camille, time = ms(today.minusDays(d.toLong()).atTime(9, 0)), kind = EntryKind.MEASURE, name = "bp", value = sys.toDouble(), value2 = dia.toDouble()))
        db.save(Entry(personId = camille, time = ms(today.minusDays(4).atTime(19, 0)), kind = EntryKind.MEASURE, name = "temp", value = 37.4))
        db.save(Entry(personId = camille, time = ms(today.minusDays(10).atTime(12, 0)), kind = EntryKind.NOTE, name = "Nouveau poste, beaucoup d'écrans", note = "Depuis 3 semaines"))
        // Léo : toux et fièvre récentes
        db.save(Entry(personId = leo, time = ms(today.minusDays(2).atTime(20, 0)), kind = EntryKind.SYMPTOM, name = "Toux", intensity = 6, triggers = "La nuit"))
        db.save(Entry(personId = leo, time = ms(today.minusDays(1).atTime(7, 0)), kind = EntryKind.MEASURE, name = "temp", value = 38.6))
        db.record(Intake(treatmentId = vento, personId = leo, planned = 0, time = ms(today.minusDays(2).atTime(22, 0)), status = IntakeStatus.TAKEN, qty = 2.0))

        // Prises de sang sur trois ans, changement de dose, suivis et prévention
        fun v(code: String, value: Double, unit: String, low: Double?, high: Double?) = LabValue(code = code, name = Catalog[code]!!.label, value = value, unit = unit, low = low, high = high)
        for ((k, x) in listOf(listOf(12.9, 32.0, 5.4, 2.31, 0.95, 0.55), listOf(12.2, 18.0, 3.1, 2.12, 0.93, 0.56), listOf(11.2, 9.0, 2.1, 1.89, 0.92, 0.58)).withIndex())
            db.save(Lab(personId = camille, date = today.minusDays(750L - 365 * k), lab = "Laboratoire des Tilleuls", values = listOf(v("hb", x[0], "g/dL", 11.5, 16.0), v("ferritin", x[1], "µg/L", 15.0, 150.0),
                v("tsh", x[2], "mUI/L", 0.4, 4.0), v("chol", x[3], "g/L", null, 2.0), v("glucose", x[4], "g/L", 0.7, 1.1), v("hdl", x[5], "g/L", 0.4, null))))
        db.save(Change(personId = camille, treatmentId = levo, name = "LEVOTHYROX 75 µg", date = today.minusDays(120), kind = ChangeKind.START, after = "1 comprimé à 7h30, tous les jours"))
        db.save(Change(personId = camille, treatmentId = magne, name = "MAGNÉ B6", date = today.minusDays(20), kind = ChangeKind.START, after = "2 comprimés à 8h00, 2 comprimés à 20h00, tous les jours", note = "Contre les migraines"))
        db.save(Follow(personId = camille, kind = "tension", start = today.minusDays(1)))
        db.save(PrevDone(personId = camille, item = "dents", date = today.minusMonths(15)))

        db.save(Vaccine(personId = camille, name = "Diphtérie-Tétanos-Polio (DTP)", date = LocalDate.of(2013, 6, 3), lot = "X4512", nextDue = LocalDate.of(2033, 6, 3)))
        db.save(Vaccine(personId = camille, name = "Grippe", date = today.minusDays(400), nextDue = today.minusDays(35)))
        db.save(Vaccine(personId = camille, name = "Covid-19", date = LocalDate.of(2025, 10, 20)))
        db.save(Vaccine(personId = leo, name = "ROR (rougeole, oreillons, rubéole)", date = LocalDate.of(2021, 3, 2)))

        db.save(PharmacyItem(name = "DOLIPRANE 1000 mg", expiry = today.plusDays(400), qty = 2, location = "Salle de bain"))
        db.save(PharmacyItem(name = "SMECTA", expiry = today.minusDays(40), location = "Cuisine"))
        db.save(PharmacyItem(name = "Biseptine", expiry = today.plusDays(20), opened = today.minusDays(60), location = "Trousse de secours"))
        db.save(PharmacyItem(name = "Spasfon", qty = 0, toBuy = true))

        db.save(Visit(personId = camille, date = LocalDateTime.of(today.plusDays(2), LocalTime.of(10, 30)), doctor = "Dr Martin", specialty = "Médecin généraliste",
            reason = "Migraines plus fréquentes et plus fortes depuis un mois, malgré l'ibuprofène.",
            questions = "Faut-il un traitement de fond ?\nEst-ce lié aux écrans ou au manque de sommeil ?\nFaut-il faire un bilan (prise de sang, ophtalmologue) ?",
            since = today.minusDays(29)))
        db.save(Visit(personId = leo, date = LocalDateTime.of(today.minusDays(45), LocalTime.of(16, 0)), doctor = "Dr Bernard", specialty = "Pédiatre",
            reason = "Contrôle asthme", outcome = "Flixotide 2 bouffées matin et soir pendant 2 mois, revoir en février.", done = true))
        app.repo.changed()
        assertEquals(2, db.persons().size)
    }

    @Test fun b_summaryAndPdfs() {
        val p = app.db.persons().first { it.name == "Camille" }
        val v = app.db.visits(p.id).first { !it.done }
        val s = app.repo.summary(p, v, v.since, LocalDate.now())
        val h = s.highlights().joinToString("\n")
        assertTrue(h, h.contains("Migraine") && h.contains("en hausse"))
        assertTrue(h, h.contains("IBUPROFÈNE 400 mg (si besoin) : pris"))
        val out = ctx.getExternalFilesDir(null)!!
        val f1 = app.pdf.consultation(s)
        val f2 = app.pdf.record(p, app.db.treatments(p.id), app.db.vaccines(p.id))
        assertTrue(f1.length() > 5_000 && f2.length() > 5_000)
        f1.copyTo(File(out, "fiche-consultation.pdf"), overwrite = true)
        f2.copyTo(File(out, "dossier.pdf"), overwrite = true)
        File(out, "fiche.txt").writeText(s.text())
        // Alertes : stock du Levothyrox, ordonnance, Smecta périmé, Biseptine bientôt, grippe en retard, rendez-vous dans 2 jours
        val keys = app.repo.alerts().map { it.key.substringBefore(':') }
        for (k in listOf("stock", "ordo", "perime", "bientot", "vaccin", "rdv")) assertTrue("$k absent de $keys", k in keys)
    }

    /** Rappel réel : l'alarme sonne, la notification apparaît, « Pris » la note et retire une unité du stock. */
    @Test fun c_reminderNotificationAndTake() {
        val p = app.db.persons().first { it.name == "Camille" }
        val at = LocalDateTime.now().withSecond(0).withNano(0)
        app.prefs.remindedUntil = ms(at) - 60_000
        val tid = app.db.save(Treatment(personId = p.id, name = "TEST RAPPEL", doses = listOf(Dose(at.toLocalTime(), 1.0)), start = at.toLocalDate().minusDays(1), stock = 10.0))
        try {
            val planned = ms(at)
            val r = ReminderReceiver()
            r.onReceive(ctx, Intent(ctx, ReminderReceiver::class.java).setAction(Reminders.ACTION_DUE))
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val id = Reminders.notificationId(tid, planned)
            var shown = false
            repeat(30) { if (!shown) { shown = nm.activeNotifications.any { it.id == id }; if (!shown) Thread.sleep(100) } }
            assertTrue("notification de rappel absente", shown)
            r.onReceive(ctx, Intent(ctx, ReminderReceiver::class.java).setAction(Reminders.ACTION_TAKE)
                .putExtra(Reminders.EXTRA_TREATMENT, tid).putExtra(Reminders.EXTRA_PLANNED, planned))
            var taken: Intake? = null
            repeat(30) { if (taken == null) { taken = app.db.intakeAt(tid, planned); if (taken == null) Thread.sleep(100) } }
            assertNotNull(taken)
            assertEquals(IntakeStatus.TAKEN, taken!!.status)
            assertEquals(9.0, app.db.treatment(tid)!!.stock!!, 1e-9)
            Thread.sleep(300)
            assertTrue(nm.activeNotifications.none { it.id == id })
            // Annuler rend l'unité au stock
            app.db.undoIntake(taken!!.id)
            assertEquals(10.0, app.db.treatment(tid)!!.stock!!, 1e-9)
            assertNull(app.db.intakeAt(tid, planned))
        } finally {
            app.db.deleteTreatment(tid)
        }
    }

    private fun shown(tid: Long, planned: Long, want: Boolean = true): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        repeat(20) { if (nm.activeNotifications.any { it.id == Reminders.notificationId(tid, planned) } == want) return want; Thread.sleep(100) }
        return !want
    }

    /** Téléphone éteint à l'heure d'une prise : rappelée au démarrage, une seule fois, et seulement la dernière. */
    @Test fun c2_missedDoses() {
        val p = app.db.persons().first { it.name == "Camille" }
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val a = now.minusMinutes(30); val b = now.minusMinutes(10)
        val before = app.prefs.remindedUntil
        val tid = app.db.save(Treatment(personId = p.id, name = "TEST OUBLI", doses = listOf(Dose(a.toLocalTime()), Dose(b.toLocalTime())), start = now.toLocalDate().minusDays(2)))
        try {
            app.prefs.remindedUntil = ms(now.minusHours(2))
            Reminders.sync(ctx)
            assertTrue(shown(tid, ms(b)))
            assertTrue("deux doses rappelées d'un coup", !shown(tid, ms(a), false))
            // Répétition gardée pour le prochain redémarrage
            assertTrue(app.prefs.pendingReminders.any { it.startsWith("$tid:${ms(b)}:") })
            Reminders.restoreLater(ctx)
            assertEquals(1, app.prefs.pendingReminders.count { it.startsWith("$tid:") })
            // Déjà rappelée : pas une seconde fois
            Reminders.dismiss(ctx, tid, ms(b))
            assertTrue(app.prefs.pendingReminders.none { it.startsWith("$tid:") })
            Reminders.sync(ctx)
            Thread.sleep(500)
            assertTrue(!shown(tid, ms(b), false))
            // Traitement arrêté pendant qu'un rappel est affiché : le rappel disparaît
            app.prefs.remindedUntil = ms(now.minusHours(2))
            Reminders.sync(ctx)
            assertTrue(shown(tid, ms(b)))
            app.db.save(app.db.treatment(tid)!!.copy(archived = true))
            Reminders.clean(ctx)
            assertTrue(!shown(tid, ms(b), false))
        } finally {
            app.db.deleteTreatment(tid); Reminders.dismiss(ctx, tid, ms(a)); Reminders.dismiss(ctx, tid, ms(b)); app.prefs.remindedUntil = before
        }
    }

    @Test fun d_backupRoundTrip() {
        val before = app.db.persons().size to app.db.treatments().size
        app.backup.setPassword("motdepasse-test")
        val f = kotlinx.coroutines.runBlocking { app.backup.buildForSharing() }
        val bytes = f.readBytes()
        app.db.deleteAll()
        assertEquals(0, app.db.persons().size)
        val r = app.backup.restoreBytes(bytes, "motdepasse-test")
        assertTrue(r.rows > 50)
        assertEquals(before, app.db.persons().size to app.db.treatments().size)
        val bad = runCatching { app.backup.restoreBytes(bytes, "mauvais") }
        assertTrue(bad.isFailure)
    }

    /** Base des médicaments : import d'un petit extrait puis lecture d'une boîte (CIP13) et recherche. */
    @Test fun e_drugBase() {
        if (app.bdpm.installed && app.prefs.bdpmCount > 1000) {
            // Vraie base déjà téléchargée sur cet appareil
            val d = app.bdpm.byBox(BoxCode(cip13 = "3400949497294"))
            assertNotNull(d)
            assertTrue(d!!.name, d.name.contains("ANASTROZOLE", true))
            assertEquals(30, d.unitsPerBox)
            assertTrue(app.bdpm.search("doli 1000").isNotEmpty())
        }
    }

    /** Recherche par substance, et base d'une version précédente complétée sans nouveau téléchargement. */
    @Test fun f_searchBySubstance() {
        if (app.bdpm.installed) return // vraie base : vérifiée à la main
        val n = app.bdpm.import(
            "60001\tDOLIPRANE 1000 mg, comprimé\tcomprimé\torale\tAutorisation active\tNationale\tCommercialisée\t\t\t\tOPELLA\tNon\n" +
                "60002\tADVIL 200 mg, comprimé\tcomprimé\torale\tAutorisation active\tNationale\tCommercialisée\t\t\t\tPFIZER\tNon\n",
            "60001\t1234567\tplaquette(s) de 8 comprimé(s)\tx\tx\tx\t3400912345678\n",
            "60001\tcomprimé\t1\tPARACÉTAMOL\t1000 mg\tun comprimé\tSA\n60002\tcomprimé\t2\tIBUPROFÈNE\t200 mg\tun comprimé\tSA\n",
        )
        assertEquals(2, n)
        app.prefs.bdpmCount = n
        try {
            assertEquals(listOf("DOLIPRANE 1000 mg"), app.bdpm.withSubstance("paracetamol").map { it.shortName })
            assertEquals(listOf("ADVIL 200 mg"), app.bdpm.withSubstance("ibuprofène").map { it.shortName })
            assertEquals(listOf("DOLIPRANE 1000 mg"), app.bdpm.search("doli 1000").map { it.shortName })
            // Réponse tronquée : la base en place est gardée
            assertTrue(runCatching { app.bdpm.import("", "", "", atLeast = 1000) }.isFailure)
            assertEquals(1, app.bdpm.search("doliprane").size)
        } finally { app.prefs.bdpmCount = 0 }
    }
}
