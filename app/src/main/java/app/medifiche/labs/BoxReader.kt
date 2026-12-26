package app.medifiche.labs

import android.content.Context
import app.medifiche.data.BoxCode
import app.medifiche.data.BoxText
import com.googlecode.tesseract.android.TessBaseAPI

/** Lit les écritures d'une boîte sur les images de l'appareil photo, sur le téléphone. À n'utiliser que depuis un seul fil. */
class BoxReader(private val context: Context) {
    private var api: TessBaseAPI? = null
    private var failed = false
    private var turn = 0

    /** [g] : niveaux de gris, déjà à l'endroit ; modifié sur place. */
    fun read(g: ByteArray, w: Int, h: Int): BoxCode? {
        // Un mur, une table, une image floue : aucune ligne d'écriture à lire
        if (!hasWriting(g, w, h)) return null
        val a = open() ?: return null
        ImageClean.level(g, w, h)
        // Tour à tour : telle quelle, réduite, puis encre épaissie (les points du jet d'encre se rejoignent en lettres)
        val step = turn++ % 3
        val half = step > 0
        val data = when (step) { 0 -> g; 1 -> shrink(g, w, h); else -> shrink(smooth(darkest(smooth(g, w, h), w, h), w, h), w, h) }
        val dw = if (half) w / 2 else w; val dh = if (half) h / 2 else h
        a.setImage(data, dw, dh, 1, dw)
        val text = a.utF8Text.orEmpty()
        a.clear()
        return BoxText.parse(text)
    }

    private fun open(): TessBaseAPI? {
        if (api == null && !failed) {
            val t = TessBaseAPI()
            if (runCatching { t.init(LabReader.dataDir(context).path, "fra") }.getOrDefault(false)) {
                t.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                api = t
            } else { failed = true; t.recycle() }
        }
        return api
    }

    fun close() { api?.recycle(); api = null; failed = true }

    companion object {
        /** Assez de petits contrastes nets pour qu'il y ait au moins une ligne de texte ? Bien moins cher que de lire. */
        internal fun hasWriting(g: ByteArray, w: Int, h: Int): Boolean {
            var rows = 0
            for (y in 0 until h step 6) {
                var edges = 0; var up = 0
                for (x in 3 until w) {
                    val d = (g[y * w + x].toInt() and 255) - (g[y * w + x - 3].toInt() and 255)
                    // Un trait : sombre puis clair ; un simple bord d'ombre ou d'objet ne change que dans un sens
                    if (d < -25 && up != -1) { up = -1; edges++ } else if (d > 25 && up != 1) { up = 1; edges++ }
                }
                if (edges >= 14 && ++rows >= 4) return true
            }
            return false
        }

        /** Moyenne des 3 × 3 points voisins ; le bord est laissé tel quel. */
        internal fun smooth(g: ByteArray, w: Int, h: Int): ByteArray {
            val out = g.copyOf()
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                var s = 0
                for (dy in -1..1) { val p = (y + dy) * w + x; s += (g[p - 1].toInt() and 255) + (g[p].toInt() and 255) + (g[p + 1].toInt() and 255) }
                out[y * w + x] = (s / 9).toByte()
            }
            return out
        }

        /** Le plus sombre des 5 × 5 points voisins : l'encre s'épaissit de deux points. */
        internal fun darkest(g: ByteArray, w: Int, h: Int): ByteArray {
            val row = ByteArray(w * h); val out = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) { var m = 255; for (i in maxOf(0, x - 2)..minOf(w - 1, x + 2)) m = minOf(m, g[y * w + i].toInt() and 255); row[y * w + x] = m.toByte() }
            for (y in 0 until h) for (x in 0 until w) { var m = 255; for (i in maxOf(0, y - 2)..minOf(h - 1, y + 2)) m = minOf(m, row[i * w + x].toInt() and 255); out[y * w + x] = m.toByte() }
            return out
        }

        /** Chaque point est la moyenne de quatre. */
        internal fun shrink(g: ByteArray, w: Int, h: Int): ByteArray {
            val dw = w / 2; val dh = h / 2
            return ByteArray(dw * dh) { i ->
                val p = i / dw * 2 * w + i % dw * 2
                (((g[p].toInt() and 255) + (g[p + 1].toInt() and 255) + (g[p + w].toInt() and 255) + (g[p + w + 1].toInt() and 255)) / 4).toByte()
            }
        }

        /**
         * Découpe le centre de l'image de l'appareil photo et la remet à l'endroit. [cw] et [ch] : taille voulue une fois à l'endroit.
         * [degrees] : rotation à appliquer dans le sens des aiguilles d'une montre.
         */
        internal fun upright(src: ByteArray, stride: Int, w: Int, h: Int, degrees: Int, cw: Int, ch: Int): ByteArray {
            val side = degrees % 180 != 0
            val x0 = (w - if (side) ch else cw) / 2; val y0 = (h - if (side) cw else ch) / 2
            val out = ByteArray(cw * ch)
            for (y in 0 until ch) for (x in 0 until cw) {
                val sx: Int; val sy: Int
                when (degrees) {
                    90 -> { sx = y; sy = cw - 1 - x }
                    180 -> { sx = cw - 1 - x; sy = ch - 1 - y }
                    270 -> { sx = ch - 1 - y; sy = x }
                    else -> { sx = x; sy = y }
                }
                out[y * cw + x] = src[(y0 + sy) * stride + x0 + sx]
            }
            return out
        }
    }
}
