package app.medifiche.labs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Erreur de lecture à montrer telle quelle. */
class LabException(message: String, val needsPassword: Boolean = false) : IOException(message)

/**
 * Lit un compte rendu (PDF ou photo) entièrement sur le téléphone. Le texte d'un PDF est repris tel quel ;
 * la reconnaissance de caractères ne sert qu'aux photos et aux pages scannées. Rien ne reste en mémoire ensuite.
 */
object LabReader {
    class Read(val result: LabParser.Result, val hash: String, val name: String, /** Lu sur une image : à vérifier de plus près. */ val scanned: Boolean)

    const val MAX_BYTES = 40L * 1024 * 1024
    private const val MAX_PAGES = 30
    private const val MAX_SCANNED = 8
    /** Un seul document à la fois : la lecture d'une image occupe beaucoup de mémoire. */
    internal val mutex = Mutex()

    suspend fun read(context: Context, uri: Uri, password: String = ""): Read = withContext(Dispatchers.IO) {
        mutex.withLock {
            val tmp = File.createTempFile("analyse", ".tmp", context.cacheDir)
            try {
                val hash = copy(context, uri, tmp)
                readFile(context, tmp, password).let { (text, scanned) -> Read(LabParser.parse(text, image = scanned), hash, displayName(context, uri), scanned) }
            } finally { tmp.delete() }
        }
    }

    /** Plusieurs photos d'un même compte rendu (une par page), lues comme un seul document. */
    suspend fun readPages(context: Context, uris: List<Uri>): Read {
        if (uris.size == 1) return read(context, uris[0])
        val all = uris.map { read(context, it) }
        val md = MessageDigest.getInstance("SHA-256")
        all.forEach { md.update(it.hash.toByteArray()) }
        return Read(LabParser.parse(all.joinToString("\n") { it.result.text }, image = all.any { it.scanned }), md.digest().joinToString("") { "%02x".format(it) }, all[0].name, all.any { it.scanned })
    }

    /** Copie le document (qui peut être dans un cloud) et calcule son empreinte. */
    internal fun copy(context: Context, uri: Uri, to: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val input = try { context.contentResolver.openInputStream(uri) } catch (e: Exception) { null } ?: throw LabException("Impossible d'ouvrir ce fichier.")
        input.use { i ->
            to.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw LabException("Ce fichier est trop gros.")
                    md.update(buf, 0, n); o.write(buf, 0, n)
                }
                if (total == 0L) throw LabException("Ce fichier est vide.")
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun readFile(context: Context, f: File, password: String): Pair<String, Boolean> {
        val head = f.inputStream().use { i -> ByteArray(1024).let { b -> String(b, 0, i.read(b).coerceAtLeast(0), Charsets.ISO_8859_1) } }
        if ("%PDF-" !in head) {
            val bmp = image(f) ?: throw LabException("Ce fichier n'est ni un PDF ni une photo lisible.")
            return ocr(context, listOf { bmp }) to true
        }
        val text = pdfText(context, f, password)
        // Une vraie page de résultats a des centaines de lettres ; un scan n'en a (presque) aucune
        if (text.count { it.isLetterOrDigit() } >= 80) return text to false
        if (password.isNotEmpty()) throw LabException("Ce PDF protégé est une image : enregistrez-le sans mot de passe, ou prenez-le en photo.")
        return scannedPdf(context, f) to true
    }

    // ------------------------------------------------------------------ PDF

    private fun pdfText(context: Context, f: File, password: String): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val doc = try { PDDocument.load(f, password, MemoryUsageSetting.setupMixed(20L * 1024 * 1024).setTempDir(context.cacheDir)) }
            catch (_: InvalidPasswordException) {
                throw LabException(if (password.isEmpty()) "Ce PDF est protégé par un mot de passe (souvent la date de naissance)." else "Mot de passe incorrect.", needsPassword = true)
            } catch (e: Exception) { throw LabException("Ce PDF est abîmé ou d'un format inconnu.") }
        return doc.use { d ->
            try { Layout().run { endPage = minOf(MAX_PAGES, d.numberOfPages); getText(d); text() } }
            catch (e: Exception) { throw LabException("Le texte de ce PDF ne peut pas être lu.") }
        }
    }

    /** Récupère chaque caractère avec sa position, sans passer par la mise en page de la bibliothèque. */
    private class Layout : PDFTextStripper() {
        private val page = ArrayList<TextLayout.Piece>()
        private val out = StringBuilder()
        override fun processTextPosition(t: TextPosition) {
            val s = t.unicode ?: return
            // Texte écrit de travers (mention dans la marge, filigrane)
            if (t.dir != 0f || s.isBlank()) return
            page += TextLayout.Piece(s, t.xDirAdj, t.yDirAdj, t.widthDirAdj, t.fontSizeInPt.takeIf { it > 1f } ?: t.heightDir.coerceAtLeast(4f))
        }
        override fun endPage(p: com.tom_roush.pdfbox.pdmodel.PDPage?) {
            TextLayout.lines(page).forEach { out.append(it).append('\n') }
            out.append('\n'); page.clear()
        }
        fun text() = out.toString()
    }

    private suspend fun scannedPdf(context: Context, f: File): String {
        val fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw LabException("Ce PDF ne peut pas être lu.") }
        return renderer.use { r ->
            ocr(context, (0 until minOf(r.pageCount, MAX_SCANNED)).map { i ->
                {
                    r.openPage(i).use { p ->
                        // 300 points par pouce : en dessous, les petits caractères sont mal lus
                        val k = (3500f / maxOf(p.width, p.height)).coerceAtMost(4.2f)
                        Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(Color.WHITE)
                            p.render(b, null, Matrix().apply { setScale(k, k) }, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        }
                    }
                }
            })
        }
    }

    // ------------------------------------------------------------------ Images

    internal fun dataDir(context: Context): File {
        val dir = File(context.filesDir, "ocr")
        val file = File(dir, "tessdata/fra.traineddata")
        if (!file.exists() || file.length() == 0L) {
            file.parentFile!!.mkdirs()
            val tmp = File(file.parentFile, "fra.tmp")
            context.assets.open("tessdata/fra.traineddata").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(file)
        }
        return dir
    }

    private suspend fun ocr(context: Context, pages: List<() -> Bitmap>): String {
        val api = TessBaseAPI()
        try {
            if (!api.init(dataDir(context).path, "fra")) throw LabException("La lecture de texte n'a pas pu démarrer.")
            // Un seul bloc : les colonnes d'un tableau restent sur la même ligne
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            api.setVariable("preserve_interword_spaces", "1")
            val out = StringBuilder()
            for (page in pages) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val bmp = page()
                try {
                    clean(bmp)
                    api.setImage(bmp)
                    val text = api.utF8Text.orEmpty()
                    // Plusieurs espaces de suite : un changement de colonne
                    text.lines().forEach { out.append(it.trim().replace(Regex(" {3,}"), "\t")).append('\n') }
                } finally { bmp.recycle() }
            }
            return out.toString()
        } finally { api.recycle() }
    }

    internal fun clean(b: Bitmap) {
        val w = b.width; val h = b.height
        val g = ByteArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            b.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) { val p = row[x]; g[y * w + x] = (((p shr 16 and 255) * 77 + (p shr 8 and 255) * 151 + (p and 255) * 28) shr 8).toByte() }
        }
        ImageClean.clean(g, w, h)
        for (y in 0 until h) {
            for (x in 0 until w) { val v = g[y * w + x].toInt() and 255; row[x] = (255 shl 24) or (v shl 16) or (v shl 8) or v }
            b.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    /** Photo redressée, à la bonne taille. */
    internal fun image(f: File): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 2400) sample *= 2
        val src = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val deg = runCatching { when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }.getOrDefault(0f)
        val m = Matrix().apply {
            postRotate(deg)
            val k = 3200f / maxOf(src.width, src.height)
            // Une petite photo est agrandie : les lettres doivent faire une trentaine de points de haut
            if (k < 1f || k > 1.15f) postScale(k.coerceAtMost(2f), k.coerceAtMost(2f))
        }
        val turned = if (m.isIdentity) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (turned !== src) src.recycle()
        if (turned.isMutable && turned.config == Bitmap.Config.ARGB_8888) return turned
        val out = turned.copy(Bitmap.Config.ARGB_8888, true)
        turned.recycle()
        return out
    }

    // ------------------------------------------------------------------ Fichiers

    fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()

    /** Un document du dossier d'analyses. [stamp] change quand le fichier est modifié. */
    data class FolderFile(val uri: Uri, val name: String, val stamp: String, val modified: Long)

    /** PDF et photos du dossier (4 niveaux de sous-dossiers) ; null si le dossier n'est plus accessible. Lecture seule. */
    fun list(context: Context, tree: Uri): List<FolderFile>? {
        val out = ArrayList<FolderFile>()
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE)
        fun walk(id: String, depth: Int): Boolean {
            val dirs = ArrayList<String>()
            val c = runCatching { context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), cols, null, null, null) }.getOrNull() ?: return false
            c.use {
                while (it.moveToNext()) {
                    val name = it.getString(1) ?: continue
                    val mime = it.getString(2).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { if (depth < 4 && !name.startsWith(".")) dirs += it.getString(0) }
                    else if (mime == "application/pdf" || name.endsWith(".pdf", true) || mime == "image/jpeg" || mime == "image/png" || mime == "image/webp" || mime == "image/heic" || mime == "image/heif") {
                        if (it.getLong(4) <= MAX_BYTES && out.size < 2000)
                            out += FolderFile(DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)), name, "${it.getString(0)}|${it.getLong(3)}|${it.getLong(4)}", it.getLong(3))
                    }
                }
            }
            dirs.forEach { walk(it, depth + 1) }
            return true
        }
        return if (walk(DocumentsContract.getTreeDocumentId(tree), 0)) out.sortedByDescending { it.modified } else null
    }
}
