package app.medifiche

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.medifiche.rx.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Ordonnances inventées (scripts/ordonnances-test.py), déposées dans cache/rx. Une dose remplie et fausse fait échouer le test ; une dose laissée vide, non. */
@RunWith(AndroidJUnit4::class)
class RxReadTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = ctx.applicationContext as MedificheApp
    private fun sum(p: Posology) = if (!p.understood) "?" else "${p.doses.map { it.time to it.qty }} ${p.asNeeded} ${p.maxPerDay} ${p.dayMode} ${p.weekdays} ${p.everyN} ${p.days} ${p.months} ${p.unit}"

    @Test fun neverAWrongDose() {
        val dir = File(ctx.cacheDir, "rx"); val list = dir.listFiles { f -> f.name.endsWith(".jpg") || f.name.endsWith(".pdf") }?.sorted().orEmpty()
        assumeTrue("Pas d'ordonnance d'essai", list.isNotEmpty() && app.bdpm.installed)
        val t = System.currentTimeMillis(); val drugs = RxDrugs(app.bdpm.everything()); val log = StringBuilder("base en ${System.currentTimeMillis() - t} ms\n")
        val truth = JSONArray(File(dir, "rx.json").readText())
        val hard = File(dir, "x.json").takeIf { it.exists() }?.let { JSONArray(it.readText()) }
        var names = 0; var doses = 0; var total = 0; var seen = 0; val wrong = ArrayList<String>()
        for (f in list) {
            val want = (if (f.name[0] == 'x') hard!!.getJSONArray(f.name.substring(1, 3).toInt()) else truth.getJSONArray(f.name[2].digitToInt())).let { a -> List(a.length()) { a.getJSONArray(it).getString(0) to a.getJSONArray(it).getString(1) } }
            val t0 = System.currentTimeMillis()
            val r = runBlocking { RxReader.read(ctx, listOf(Uri.fromFile(f)), drugs) }
            log.append("== ${f.name} ${System.currentTimeMillis() - t0} ms, ${r.result.items.size}/${want.size}, date ${r.result.date} né ${r.result.birth} ${r.result.prescriber}, reste ${r.result.leftover.map { it.text }}\n")
            r.pages.forEach { it.recycle() }
            total += want.size
            for (i in r.result.items) {
                val (h, p) = want.maxByOrNull { (h, _) -> RxDrugs.words(h).count { it in RxDrugs.words(i.head) } * 10 - RxDrugs.distance(h.take(8), i.head.take(8), 8) }!!
                val good = drugs.match(h); val goodP = Posology.parse(p); seen++
                if (i.match.sure) { names++; if (!good.sure || good.picks[0].name != i.match.picks[0].name) wrong += "${f.name} ${i.head} → ${i.match.picks[0].name}" }
                if (i.posology.understood) { doses++; if (sum(goodP) != sum(i.posology) && !i.extraDoubts.isNotEmpty()) wrong += "${f.name} ${i.dosage} → ${sum(i.posology)} au lieu de ${sum(goodP)}" }
                log.append("  ${if (i.match.sure) "N" else "-"}${if (i.posology.understood) "D" else "-"} ${i.lines.map { (if (it.sure) "" else "~") + it.text }} ${if (i.ready) "" else i.doubts}\n")
            }
        }
        log.append("TOTAL $total médicaments, $seen vus, $names noms sûrs, $doses doses remplies, ${wrong.size} fausses\n$wrong\n")
        File(dir, "resultat.txt").writeText(log.toString())
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** PDF d'une téléconsultation : le texte est repris tel quel, et chaque ligne retrouve sa place dans la page. */
    @Test fun textPdf() {
        assumeTrue(app.bdpm.installed)
        val doc = android.graphics.pdf.PdfDocument(); val pg = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()); val paint = android.graphics.Paint().apply { textSize = 12f }
        listOf("Docteur Claire MARTIN", "Médecine générale", "Le 20/12/2026", "Madame Jeanne DUPONT, née le 14/05/1958", "DOLIPRANE 1000 mg, comprimé", "1 comprimé 3 fois par jour pendant 5 jours", "BISOPROLOL 2,5 mg, comprimé", "1/2 comprimé le matin")
            .forEachIndexed { i, t -> pg.canvas.drawText(t, 60f, 80f + i * 40, paint) }
        doc.finishPage(pg); val f = File(ctx.cacheDir, "teleconsultation.pdf"); f.outputStream().use { doc.writeTo(it) }; doc.close()
        val r = runBlocking { RxReader.read(ctx, listOf(Uri.fromFile(f)), RxDrugs(app.bdpm.everything())) }
        assertFalse(r.scanned); assertEquals(1, r.pages.size); assertEquals(2, r.result.items.size)
        assertEquals(java.time.LocalDate.of(1958, 5, 14), r.result.birth)
        assertTrue(r.result.items.all { it.ready }); assertEquals(5, r.result.items[0].posology.days); assertEquals(0.5, r.result.items[1].posology.doses[0].qty, 0.0)
        val top = r.result.items[0].lines[0]
        assertTrue("${top.top} ${top.bottom} ${top.left}", top.top < 236f / 842 && top.bottom > 238f / 842 && top.left in 0.08f..0.12f)
        f.delete()
    }

    @Test fun brokenFiles() {
        val f = File(ctx.cacheDir, "casse.jpg"); f.writeBytes(ByteArray(3000) { it.toByte() })
        val g = File(ctx.cacheDir, "vide.pdf"); g.writeText("%PDF-1.4 rien")
        for (x in listOf(f, g)) { try { runBlocking { RxReader.read(ctx, listOf(Uri.fromFile(x)), RxDrugs(emptyList())) }; fail(x.name) } catch (_: app.medifiche.labs.LabException) {}; x.delete() }
    }
}
