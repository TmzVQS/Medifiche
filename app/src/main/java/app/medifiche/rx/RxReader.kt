package app.medifiche.rx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.medifiche.labs.LabException
import app.medifiche.labs.LabReader
import app.medifiche.labs.TextLayout
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lit une ordonnance (photo ou PDF) entièrement sur le téléphone. Une photo est lue deux fois, à deux tailles différentes :
 * une ligne dont les lettres ou les chiffres ne sont pas les mêmes les deux fois est marquée comme incertaine.
 */
object RxReader {
    class Read(val result: RxResult, /** Pages telles que lues, pour montrer chaque ligne à côté de ce qui a été compris. */ val pages: List<Bitmap>, val scanned: Boolean)

    const val MAX_PAGES = 4
    private const val SHOWN_SIDE = 1700

    suspend fun read(context: Context, uris: List<Uri>, drugs: RxDrugs, password: String = ""): Read = withContext(Dispatchers.IO) {
        val lines = ArrayList<RxLine>(); val pages = ArrayList<Bitmap>(); var scanned = false
        for (u in uris.take(MAX_PAGES)) LabReader.mutex.withLock {
            val tmp = File.createTempFile("ordonnance", ".tmp", context.cacheDir)
            try {
                LabReader.copy(context, u, tmp)
                val head = tmp.inputStream().use { i -> ByteArray(1024).let { b -> String(b, 0, i.read(b).coerceAtLeast(0), Charsets.ISO_8859_1) } }
                if ("%PDF-" !in head) {
                    val bmp = LabReader.image(tmp) ?: throw LabException("Ce fichier n'est ni un PDF ni une photo lisible.")
                    lines += photo(context, bmp, pages); scanned = true
                } else if (pdf(context, tmp, password, lines, pages)) scanned = true
            } finally { tmp.delete() }
        }
        Read(RxParser.parse(lines, drugs), pages, scanned)
    }

    // ------------------------------------------------------------------ PDF

    /** Vrai si le PDF est une image (scan) : ses pages sont alors lues comme des photos. */
    private suspend fun pdf(context: Context, f: File, password: String, lines: MutableList<RxLine>, pages: MutableList<Bitmap>): Boolean {
        PDFBoxResourceLoader.init(context.applicationContext)
        val doc = try { PDDocument.load(f, password, MemoryUsageSetting.setupMixed(20L * 1024 * 1024).setTempDir(context.cacheDir)) }
            catch (_: InvalidPasswordException) { throw LabException(if (password.isEmpty()) "Ce PDF est protégé par un mot de passe (souvent la date de naissance)." else "Mot de passe incorrect.", needsPassword = true) }
            catch (e: Exception) { throw LabException("Ce PDF est abîmé ou d'un format inconnu.") }
        val first = pages.size
        val text = doc.use { d -> try { Rows(first).run { endPage = minOf(MAX_PAGES, d.numberOfPages); getText(d); out } } catch (e: Exception) { throw LabException("Le texte de ce PDF ne peut pas être lu.") } }
        val typed = text.sumOf { l -> l.text.count { it.isLetterOrDigit() } } >= 80
        if (password.isNotEmpty() && !typed) throw LabException("Ce PDF protégé est une image : enregistrez-le sans mot de passe, ou prenez-le en photo.")
        val fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        // Protégé par mot de passe : Android ne sait pas l'afficher, le texte exact suffit
        val r = try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); if (typed) { lines += text; return false } else throw LabException("Ce PDF ne peut pas être lu.") }
        r.use {
            for (i in 0 until minOf(r.pageCount, MAX_PAGES)) {
                currentCoroutineContext().ensureActive()
                val bmp = r.openPage(i).use { p ->
                    val k = (if (typed) SHOWN_SIDE.toFloat() else 3300f) / maxOf(p.width, p.height)
                    Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
                        b.eraseColor(Color.WHITE); p.render(b, null, Matrix().apply { setScale(k, k) }, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    }
                }
                if (typed) pages += bmp else lines += photo(context, bmp, pages)
            }
        }
        if (typed) lines += text
        return !typed
    }

    private class Rows(val first: Int) : PDFTextStripper() {
        private val page = ArrayList<TextLayout.Piece>()
        val out = ArrayList<RxLine>()
        override fun processTextPosition(t: TextPosition) {
            val s = t.unicode ?: return
            if (t.dir != 0f || s.isBlank()) return
            page += TextLayout.Piece(s, t.xDirAdj, t.yDirAdj, t.widthDirAdj, t.fontSizeInPt.takeIf { it > 1f } ?: t.heightDir.coerceAtLeast(4f))
        }
        override fun endPage(p: PDPage?) {
            val h = p?.cropBox?.let { if (p.rotation % 180 == 0) it.height else it.width }?.takeIf { it > 0 } ?: 842f
            val w = p?.cropBox?.let { if (p.rotation % 180 == 0) it.width else it.height }?.takeIf { it > 0 } ?: 595f
            TextLayout.rows(page).forEach { out += RxLine(it.text, first + currentPageNo - 1, (it.top / h).coerceIn(0f, 1f), ((it.bottom + (it.bottom - it.top) * 0.3f) / h).coerceIn(0f, 1f), true, (it.left / w).coerceIn(0f, 1f), (it.right / w).coerceIn(0f, 1f)) }
            page.clear()
        }
    }

    // ------------------------------------------------------------------ Photo

    private class Raw(val text: String, val top: Float, val bottom: Float, val confidence: Float, val left: Float, val right: Float)

    /** Deux lectures de la même page ; [bmp] est libérée. */
    private suspend fun photo(context: Context, bmp: Bitmap, pages: MutableList<Bitmap>): List<RxLine> {
        val page = pages.size
        val api = TessBaseAPI()
        try {
            val k = (SHOWN_SIDE.toFloat() / maxOf(bmp.width, bmp.height)).coerceAtMost(1f)
            // Copie en couleurs, avant tout nettoyage : c'est elle que la personne compare
            pages += Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true).let { if (it === bmp) bmp.copy(Bitmap.Config.ARGB_8888, false) else it }
            if (!api.init(LabReader.dataDir(context).path, "fra")) throw LabException("La lecture de texte n'a pas pu démarrer.")
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            api.setVariable("preserve_interword_spaces", "1")
            hideTable(bmp)
            LabReader.clean(bmp)
            val a = lines(api, bmp)
            currentCoroutineContext().ensureActive()
            val small = Bitmap.createScaledBitmap(bmp, bmp.width * 7 / 10, bmp.height * 7 / 10, true)
            val b = try { lines(api, small) } finally { small.recycle() }
            return merge(a.map { RxLine(it.text, page, it.top, it.bottom, it.confidence >= 55, it.left, it.right) }, b.map { RxLine(it.text, page, it.top, it.bottom, true, it.left, it.right) })
        } finally { api.recycle(); bmp.recycle() }
    }

    /** Blanchit ce qui entoure la feuille (table sombre) : son bord serait lu comme des « 1 » et des « | » en bout de ligne. */
    private fun hideTable(b: Bitmap) {
        val w = 300; val h = (b.height * 300L / b.width).toInt().coerceIn(1, 900)
        val s = Bitmap.createScaledBitmap(b, w, h, true)
        val px = IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) }
        if (s !== b) s.recycle()
        val mask = PageMask.outside(ByteArray(w * h) { val p = px[it]; (((p shr 16 and 255) * 77 + (p shr 8 and 255) * 151 + (p and 255) * 28) shr 8).toByte() }, w, h) ?: return
        val row = IntArray(b.width)
        for (y in 0 until b.height) {
            val my = (y * h / b.height).coerceAtMost(h - 1)
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            for (x in row.indices) if (mask[my * w + (x * w / b.width).coerceAtMost(w - 1)]) row[x] = Color.WHITE
            b.setPixels(row, 0, b.width, 0, y, b.width, 1)
        }
    }

    /** La première lecture, dont les lignes qui diffèrent de la seconde ne sont plus sûres. */
    internal fun merge(a: List<RxLine>, b: List<RxLine>): List<RxLine> {
        val out = a.map { l ->
            val twin = b.maxByOrNull { overlap(l, it) }?.takeIf { overlap(l, it) > 0 }
            l.copy(sure = l.sure && twin != null && key(twin.text) == key(l.text))
        }
        // Une ligne vue seulement à la seconde lecture n'est pas perdue : elle est ajoutée, incertaine
        val missed = b.filter { l -> a.none { overlap(it, l) > 0 } && l.text.count { it.isLetterOrDigit() } >= 4 }.map { it.copy(sure = false) }
        return if (missed.isEmpty()) out else (out + missed).sortedBy { it.top }
    }

    private fun overlap(a: RxLine, b: RxLine): Float = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).let { o -> if (o > 0.35f * minOf(a.bottom - a.top, b.bottom - b.top)) o else 0f }

    /** Ce qui doit être identique : lettres, chiffres et signes qui comptent entre deux chiffres. */
    internal fun key(s: String): String = Posology.clean(s).replace(Regex("(?<=\\d) ?([/.,x-]) ?(?=\\d)"), "$1").replace(Regex("(?<!\\d)[^a-z0-9]+|[^a-z0-9/.,-]+|[.,-](?!\\d)"), "")

    private fun lines(api: TessBaseAPI, bmp: Bitmap): List<Raw> {
        api.setImage(bmp)
        if (api.utF8Text.isNullOrBlank()) return emptyList()
        val it = api.resultIterator ?: return emptyList()
        val line = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE; val word = TessBaseAPI.PageIteratorLevel.RIL_WORD
        val out = ArrayList<Raw>()
        val h = bmp.height.toFloat(); val w0 = bmp.width.toFloat()
        try {
            it.begin()
            var words = StringBuilder(); var worst = 100f; var box: Rect? = null; var right = 0
            fun flush() { box?.let { b -> if (words.isNotBlank()) out += Raw(words.toString().trim { c -> c.isWhitespace() || c in "|;:_~‘'\"" }, b.top / h, b.bottom / h, worst, b.left / w0, b.right / w0) }; words = StringBuilder(); worst = 100f; box = null }
            do {
                if (it.isAtBeginningOf(line)) { flush(); box = it.getBoundingRect(line) }
                val w = it.getUTF8Text(word)?.trim().orEmpty()
                if (w.isEmpty()) continue
                val r = it.getBoundingRect(word)
                if (words.isNotEmpty()) words.append(if (r.left - right > r.height() * 2) "\t" else " ")
                words.append(w); right = r.right
                // Seuls les mots qui portent un chiffre, ou un nom, rendent la ligne douteuse
                if (w.any(Char::isDigit) || w.count(Char::isLetter) >= 4) worst = minOf(worst, it.confidence(word))
            } while (it.next(word))
            flush()
        } finally { it.delete() }
        return out
    }
}
