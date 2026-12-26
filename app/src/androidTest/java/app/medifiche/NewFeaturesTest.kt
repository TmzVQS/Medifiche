package app.medifiche

import org.junit.Assume.assumeTrue
import app.medifiche.data.Measure
import app.medifiche.reminders.NextDoseWidget
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.HealthConnectClient
import android.content.ComponentName
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetHost
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.medifiche.data.*
import app.medifiche.labs.*
import app.medifiche.reminders.Moments
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Documents d'essai entièrement inventés (voir src/androidTest/assets). */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NewFeaturesTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val app = ctx.applicationContext as MedificheApp

    private fun asset(name: String): Uri = Uri.fromFile(File(ctx.cacheDir, name).apply { ins.context.assets.open(name).use { i -> outputStream().use { i.copyTo(it) } } })
    private fun read(name: String, pw: String = "") = runBlocking { LabReader.read(ctx, asset(name), pw) }
    private fun dump(r: LabReader.Read) = r.result.values.joinToString("\n") { "${it.code} ${it.text()} [${it.rangeText()}] ${it.state}" } + "\n---\n" + r.result.text

    private val expected2025 = mapOf("hb" to 11.2, "wbc" to 6.45, "plt" to 254.0, "glucose" to 0.92, "creat" to 7.4, "ferritin" to 9.0, "tsh" to 2.10)
    private fun check(r: LabReader.Read, want: Map<String, Double>, min: Int) {
        for ((n, v) in want) {
            val x = r.result.values.firstOrNull { it.code == n }
            assertNotNull("$n absent :\n${dump(r)}", x)
            assertEquals("$n :\n${dump(r)}", v, x!!.value, 1e-6)
        }
        assertTrue("${r.result.values.size} valeurs :\n${dump(r)}", r.result.values.size >= min)
    }

    @Test fun a1_textPdf() {
        val t0 = System.currentTimeMillis()
        val r = read("analyses-2025.pdf")
        println("PDF texte : ${System.currentTimeMillis() - t0} ms")
        assertFalse(r.scanned)
        assertEquals(LocalDate.of(2025, 11, 3), r.result.date)
        assertEquals(LocalDate.of(1988, 5, 14), r.result.birth)
        check(r, expected2025, 14)
        assertEquals(dump(r), 14, r.result.values.size)
        val hb = r.result.values.first { it.label.startsWith("Hémoglobine") }
        assertEquals(State.LOW, hb.state); assertEquals(11.5, hb.low!!, 1e-6)
        assertEquals("<", r.result.values.first { it.code == "crp" }.op)
        assertTrue(r.result.values.none { it.doubtful })
    }

    @Test fun a2_compareYears() {
        val a = read("analyses-2024.pdf").result; val b = read("analyses-2025.pdf").result
        val old = Lab(id = 1, personId = 1, date = a.date!!, values = a.values); val new = Lab(id = 2, personId = 1, date = b.date!!, values = b.values)
        assertEquals(old, LabCompare.yearBefore(listOf(new, old), new))
        val r = LabCompare.compare(old, new)
        assertTrue(r.worse.toString(), r.worse.any { it.label.startsWith("Ferritine") } && r.worse.any { it.label.startsWith("Hémoglobine") })
        assertTrue(r.better.toString(), r.better.any { it.label.startsWith("TSH") } && r.better.any { it.label.startsWith("Cholestérol total") })
    }

    @Test fun a3_otherLayoutAndUnits() {
        val r = read("autre-labo.pdf")
        assertEquals(LocalDate.of(2026, 3, 15), r.result.date)
        check(r, mapOf("creat" to 68.0, "chol" to 4.9, "hb" to 12.4, "ferritin" to 41.0, "tsh" to 1.95), 6)
        val b = read("analyses-2025.pdf").result
        val c = LabCompare.compare(Lab(personId = 1, date = b.date!!, values = b.values), Lab(personId = 1, date = r.result.date!!, values = r.result.values))
        val chol = c.rows.first { it.label.startsWith("Cholestérol total") }
        assertEquals("converti dans la même unité", 1.98, chol.a.value, 0.01); assertEquals(1.895, chol.b.value, 0.02)
    }

    @Test fun a4_protectedAndForeign() {
        try { read("protege.pdf"); fail() } catch (e: LabException) { assertTrue(e.needsPassword) }
        try { read("protege.pdf", "0000"); fail() } catch (e: LabException) { assertTrue(e.needsPassword) }
        check(read("protege.pdf", "14051988"), mapOf("hb" to 12.9), 14)
        val f = read("facture.pdf")
        assertTrue("Une facture n'est pas une analyse :\n${dump(f)}", f.result.values.isEmpty())
        val junk = File(ctx.cacheDir, "vide.pdf").apply { writeBytes("%PDF-1.4 cassé".toByteArray()) }
        try { runBlocking { LabReader.read(ctx, Uri.fromFile(junk)) }; fail() } catch (_: LabException) {}
    }

    @Test fun a5_scanAndPhoto() {
        for (n in listOf("scan.pdf", "photo.jpg")) {
            val t0 = System.currentTimeMillis()
            val r = read(n)
            println("$n : ${System.currentTimeMillis() - t0} ms, ${r.result.values.size} valeurs\n${dump(r)}")
            assertTrue(r.scanned)
            // Ce qui est lu et pas signalé comme surprenant doit être juste
            val truth = read("analyses-2025.pdf").result.values.associateBy { it.code }
            for (v in r.result.values) truth[v.code]?.let { t -> if (!v.doubtful) assertEquals("$n ${v.label}\n${dump(r)}", t.value, v.value, 1e-6) }
            check(r, mapOf("plt" to 254.0, "ht" to 36.1, "hdl" to 0.58), 11)
            // Une virgule perdue (« 112 ») est signalée, jamais proposée comme sûre
            r.result.values.first { it.code == "hb" }.let { assertTrue(it.value == 11.2 || it.doubtful) }
        }
        assertTrue(ctx.cacheDir.listFiles()!!.none { it.name.startsWith("analyse") && it.name.endsWith(".tmp") })
    }

    // ---- Base : version 1 → 2, et vieille sauvegarde
    private fun v1(f: File) {
        f.parentFile!!.mkdirs(); f.delete()
        SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
            for (s in ins.context.assets.open("schema-v1.sql").bufferedReader().readText().split(";\n").filter { it.isNotBlank() }) d.execSQL(s)
            d.execSQL("INSERT INTO persons (id, name) VALUES (1, 'Camille')")
            d.execSQL("INSERT INTO treatments (id, person, name, cis, cip13, substances, form, unit, doses, day_mode, weekdays, every_n, as_needed, max_per_day, start, per_box, alert_days, reason, prescriber, notes, remind, archived) " +
                "VALUES (4, 1, 'LEVOTHYROX', '', '', '', '', 'comprimé', '08:00=1.0', 'DAILY', 127, 2, 0, 0, '2025-02-01', 30, 7, '', '', '', 1, 0)")
            d.version = 1
        }
    }

    @Test fun b1_upgradeKeepsEverything() {
        val dir = File(ctx.cacheDir, "v1").apply { deleteRecursively(); mkdirs() }
        val real = ctx
        val w = object : ContextWrapper(real) {
            override fun getDatabasePath(name: String) = File(dir, name)
            override fun getApplicationContext() = this
        }
        val name = app.db.databaseName
        v1(File(dir, name))
        val db = Db(w)
        assertEquals("Camille", db.persons().single().name)
        assertEquals("LEVOTHYROX", db.treatments().single().name)
        val ch = db.changesOf(4).single()
        assertEquals(ChangeKind.START, ch.kind); assertEquals(LocalDate.of(2025, 2, 1), ch.date)
        val id = db.save(Lab(personId = 1, date = LocalDate.of(2025, 1, 1), values = listOf(LabValue(code = "tsh", name = "TSH", value = 2.0, unit = "mUI/L"))))
        assertEquals(1, db.labs(1).single { it.id == id }.values.size)
        db.deletePerson(1)
        assertTrue(db.labs().isEmpty() && db.changes().isEmpty())
        db.close()
    }

    @Test fun b2_oldBackupThenFullRoundTrip() {
        val keep = File(ctx.cacheDir, "keep.db"); app.db.exportTo(keep)
        try {
            val old = File(ctx.cacheDir, "old.db"); v1(old)
            app.db.restoreFrom(old)
            assertEquals(ChangeKind.START, app.db.changes().single().kind)
            // Suivi des changements
            val t = app.db.treatment(4)!!
            app.db.saveTracked(t.copy(doses = listOf(Dose(LocalTime.of(8, 0), 2.0))), "Décision du médecin")
            assertEquals("Décision du médecin", app.db.changesOf(4).first { it.kind == ChangeKind.DOSE }.note)
            // Photo d'ordonnance + analyse dans la sauvegarde
            val photo = Documents.import(ctx, asset("photo.jpg"))!!
            app.db.save(Document(personId = 1, treatmentId = 4, name = "Ordonnance", date = LocalDate.now(), file = photo))
            app.db.save(Lab(personId = 1, date = LocalDate.of(2025, 11, 3), hash = "abc", values = read("analyses-2025.pdf").result.values))
            app.db.setImportant(4, true)
            app.backup.setPassword("motdepasse-essai")
            val f = runBlocking { app.backup.buildForSharing() }
            val bytes = Documents.file(ctx, photo).readBytes()
            app.db.deleteAll(); Documents.prune(ctx, app.db, now = true)
            assertFalse(Documents.file(ctx, photo).exists())
            runBlocking { app.backup.restore(Uri.fromFile(f), "motdepasse-essai") }
            assertArrayEquals(bytes, Documents.file(ctx, photo).readBytes())
            assertEquals(14, app.db.labs(1).single().values.size)
            assertEquals(setOf(4L), app.db.important())
            // Traitement supprimé : l'ordonnance reste, sans lien
            app.db.deleteTreatment(4)
            assertEquals(0L, app.db.documents().single().treatmentId)
            assertTrue(app.db.important().isEmpty())
        } finally { app.db.restoreFrom(keep) }
    }

    // ---- Informations officielles (téléchargement réel)
    @Test fun c1_officialData() {
        runBlocking { if (!app.bdpm.installed) app.bdpm.download() }
        assertTrue("base : ${app.bdpm.state.value}", app.bdpm.installed)
        assertTrue("nouvelles", runBlocking { app.bdpm.newsIfDue(force = true) })
        // Liste vieille de 40 jours : renouvelée toute seule ; à jour : non
        app.prefs.bdpmDate = System.currentTimeMillis() - 40L * 86_400_000; app.prefs.bdpmTry = 0
        val metered = app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
        assertEquals(!metered, runBlocking { app.bdpm.listIfDue() })
        assertFalse(runBlocking { app.bdpm.listIfDue() })
        android.util.Log.i("BoxReadTest", "liste : ${app.prefs.bdpmCount} médicaments, facturé à l'usage : $metered")
        // Boîtes manquantes dans la réponse du site : tout est refusé, l'ancienne liste reste
        assertTrue(runCatching { app.bdpm.import((1..1500).joinToString("\n") { "$it\tX\tc\to\ta\tb\tCommercialisée" }, "", "", atLeast = 1000) }.isFailure)
        assertNotNull(app.bdpm.byBox(BoxCode(cip13 = "3400949497294")))
        val doli = app.bdpm.search("DOLIPRANE 1000 mg, comprimé").first()
        assertNotNull(app.bdpm.byCis(doli.cis))
        val levo = app.bdpm.search("LEVOTHYROX 75").first()
        assertTrue(app.bdpm.conditions(levo.cis).toString(), app.bdpm.conditions(levo.cis).isNotEmpty())
        val g = app.bdpm.search("AMOXICILLINE BIOGARAN 1 g").first()
        val eq = app.bdpm.generics(g.cis)!!
        assertTrue(eq.drugs.isNotEmpty() && app.bdpm.sameGroup(g.cis, eq.drugs.first().cis))
        assertFalse(app.bdpm.sameGroup(g.cis, levo.cis))
        val t0 = System.nanoTime(); repeat(50) { app.bdpm.shortage(g.cis); app.bdpm.safety(g.cis) }
        println("Ruptures + sécurité : ${(System.nanoTime() - t0) / 50 / 1000} µs par médicament")
        // Le réseau n'est pas redemandé pour rien
        assertFalse(runBlocking { app.bdpm.newsIfDue() })
    }

    // ---- SMS : une seule fois, jamais pour une prise notée ni passée avant l'activation
    @Test fun d1_smsOnlyOnce() {
        ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.SEND_SMS").close(); Thread.sleep(500)
        val p = app.prefs
        val keep = File(ctx.cacheDir, "keep2.db"); app.db.exportTo(keep)
        try {
            app.db.deleteAll()
            val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
            val at = now.minusMinutes(31)
            org.junit.Assume.assumeTrue(at.toLocalDate() == now.toLocalDate())
            val pid = app.db.save(Person(name = "Essai"))
            val tid = app.db.save(Treatment(personId = pid, name = "X", doses = listOf(Dose(at.toLocalTime())), start = LocalDate.now().minusDays(3), remind = false))
            p.careOn = true; p.carePhone = "5556"; p.careDelay = 30; p.momentsDone = emptySet(); p.careLast = ""
            p.careSince = System.currentTimeMillis()
            app.db.setImportant(tid, true)
            Moments.sync(ctx); assertTrue("prise d'avant l'activation", p.momentsDone.isEmpty() && p.careLast.isEmpty())
            p.careSince = 0
            app.db.setImportant(tid, false); Moments.sync(ctx); assertTrue(p.momentsDone.isEmpty())
            app.db.setImportant(tid, true); Moments.sync(ctx)
            assertEquals(1, p.momentsDone.count { it.startsWith("sms:$tid:") }.also { assertTrue(p.careLast, p.careLast.isNotEmpty()) }.coerceAtMost(1))
            Thread.sleep(4000); println("SMS : ${p.careLast}")
            p.careLast = "inchangé"; Moments.sync(ctx); assertEquals("inchangé", p.careLast)
            p.momentsDone = emptySet()
            app.db.intakes(null, 0, Long.MAX_VALUE).let { assertTrue(it.isEmpty()) }
            for (d in 0L..1L) app.db.record(Intake(treatmentId = tid, personId = pid, planned = at.minusDays(d).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), time = System.currentTimeMillis(), status = IntakeStatus.TAKEN, qty = 1.0))
            Moments.sync(ctx); assertTrue(p.momentsDone.isEmpty())
        } finally { p.forget(); app.db.restoreFrom(keep); app.repo.changed() }
    }

    // ---- PDF
    @Test fun e1_reports() {
        val me = Person(id = 1, name = "Camille", birth = LocalDate.of(1988, 5, 14), sex = "F")
        val today = LocalDate.now()
        val a = read("analyses-2024.pdf").result; val b = read("analyses-2025.pdf").result
        val labs = listOf(Lab(id = 1, personId = 1, date = today.minusDays(400), values = a.values), Lab(id = 2, personId = 1, date = today.minusDays(20), lab = "Laboratoire des Tilleuls", values = b.values))
        val s = ConsultSummary.build(me, null, today.minusDays(29), today, emptyList(), emptyList(), emptyList(), emptyList(), labs = labs)
        assertTrue(s.text(), s.text().contains("Ferritine")); assertTrue(s.highlights().any { it.contains("hors des valeurs") })
        assertTrue(app.pdf.consultation(s).length() > 2000)
        assertTrue(app.pdf.record(me, emptyList(), emptyList(), labs).length() > 2000)
        val zone = ZoneId.systemDefault()
        val bp = (0L..2L).flatMap { d -> listOf(7, 21).flatMap { h -> (0..2).map { Entry(personId = 1, time = today.minusDays(4 - d).atTime(h, it).atZone(zone).toInstant().toEpochMilli(), kind = EntryKind.MEASURE, name = "bp", value = 138.0, value2 = 86.0) } } }
        for (g in Guide.entries) assertTrue(app.pdf.guide(me, g, bp, listOf(Follow(1, 1, g.key, today.minusDays(4)))).length() > 1000)
        assertTrue(app.pdf.travel(me, Travel.needs(listOf(Treatment(id = 1, personId = 1, name = "X")), today, today.plusDays(9), today), emptyList(), today, today.plusDays(9)).length() > 1000)
    }

    // ---- Widget : la mise en page doit pouvoir être affichée par l'écran d'accueil
    @Test fun f1_widgetLayout() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val v = android.widget.RemoteViews(ctx.packageName, R.layout.widget_next).apply { setTextViewText(R.id.main, "Essai") }.apply(ctx, android.widget.FrameLayout(ctx))
            assertEquals("Essai", v.findViewById<android.widget.TextView>(R.id.main).text.toString())
        }
    }

    // ---- Health Connect réel : des mesures inventées, écrites puis relues par l'import de l'appli
    @Test fun g1_healthConnect() {
        assumeTrue(app.health.available)
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        val write = listOf("WRITE_BLOOD_PRESSURE", "WRITE_WEIGHT", "WRITE_SLEEP").map { "android.permission.health.$it" }
        (app.health.permissions + write).forEach { ui.grantRuntimePermission(ctx.packageName, it) }
        val client = HealthConnectClient.getOrCreate(ctx)
        val zone = java.time.ZoneOffset.UTC
        val t = java.time.Instant.now().minusSeconds(7200).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val me = app.repo.persons().first().id
        val before = app.db.entries(me).map { it.id }.toSet()
        val keep = listOf(app.prefs.healthPerson, app.prefs.healthLast, app.prefs.healthSeen)
        try {
            runBlocking {
                val ids = client.insertRecords(listOf(
                    BloodPressureRecord(time = t, zoneOffset = zone, metadata = Metadata.manualEntry(), systolic = Pressure.millimetersOfMercury(127.0), diastolic = Pressure.millimetersOfMercury(81.0)),
                    WeightRecord(time = t, zoneOffset = zone, metadata = Metadata.manualEntry(), weight = Mass.kilograms(62.4)),
                    SleepSessionRecord(startTime = t.minusSeconds(8 * 3600), startZoneOffset = zone, endTime = t.minusSeconds(1800), endZoneOffset = zone, metadata = Metadata.manualEntry()),
                )).recordIdsList
                assertEquals(3, ids.size)
                app.prefs.healthPerson = me; app.prefs.healthLast = 0; app.prefs.healthSeen = emptySet()
                val n = app.health.run()
                val added = app.db.entries(me).filter { it.id !in before }
                println("Health Connect : $n lignes, " + added.joinToString { "${it.name} ${it.value}/${it.value2}" })
                assertEquals(127.0, added.first { it.name == Measure.BP.key }.value!!, 0.01); assertEquals(81.0, added.first { it.name == Measure.BP.key }.value2!!, 0.01)
                assertEquals(62.4, added.first { it.name == Measure.WEIGHT.key }.value!!, 0.01)
                assertEquals(7.5, added.first { it.name == Measure.SLEEP.key }.value!!, 0.01)
                assertEquals("jamais en double", 0, app.health.run())
                // Ligne effacée du journal : elle ne revient pas
                app.db.deleteEntry(added.first { it.name == Measure.WEIGHT.key }.id)
                assertEquals(0, app.health.run())
                client.deleteRecords(BloodPressureRecord::class, listOf(ids[0]), emptyList()); client.deleteRecords(WeightRecord::class, listOf(ids[1]), emptyList()); client.deleteRecords(SleepSessionRecord::class, listOf(ids[2]), emptyList())
            }
        } finally {
            app.db.entries(me).filter { it.id !in before }.forEach { app.db.deleteEntry(it.id) }
            app.prefs.healthPerson = keep[0] as Long; app.prefs.healthLast = keep[1] as Long
            @Suppress("UNCHECKED_CAST") run { app.prefs.healthSeen = keep[2] as Set<String> }
        }
    }

    // ---- Widget réellement posé dans un hôte, comme l'écran d'accueil
    @Test fun f2_widgetPosted() {
        val i = InstrumentationRegistry.getInstrumentation()
        i.uiAutomation.executeShellCommand("appwidget grantbind --package ${ctx.packageName} --user 0").use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        val m = AppWidgetManager.getInstance(ctx)
        val host = AppWidgetHost(ctx, 77)
        val id = host.allocateAppWidgetId()
        try {
            assertTrue(m.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, NextDoseWidget::class.java)))
            NextDoseWidget.refresh(ctx)
            Thread.sleep(1500)
            i.runOnMainSync {
                host.startListening()
                val v = host.createView(ctx, id, m.getAppWidgetInfo(id))
                val main = v.findViewById<android.widget.TextView>(R.id.main).text.toString()
                println("Widget : ${v.findViewById<android.widget.TextView>(R.id.head).text} / $main / ${v.findViewById<android.widget.TextView>(R.id.sub).text}")
                assertTrue(main.isNotBlank())
            }
        } finally { host.deleteAppWidgetId(id); host.deleteHost() }
    }
}
