package app.medifiche.labs

import com.google.zxing.BarcodeFormat
import com.google.zxing.Binarizer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * Lit le Datamatrix ou le code-barres d'une image en niveaux de gris. ZXing ne trouve un Datamatrix que s'il est au centre exact
 * de l'image : les zones carrées et très contrastées sont donc repérées d'abord, puis lues une par une.
 */
class SquareReader {
    private val any = reader(listOf(BarcodeFormat.DATA_MATRIX, BarcodeFormat.EAN_13, BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE))
    /** Sur une zone carrée, chercher aussi des codes-barres dans tous les sens coûterait bien plus que le carré lui-même. */
    private val square = reader(listOf(BarcodeFormat.DATA_MATRIX, BarcodeFormat.QR_CODE))
    private var turn = 0

    private fun reader(formats: List<BarcodeFormat>) = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to formats, DecodeHintType.TRY_HARDER to true)) }

    /**
     * Une image de l'appareil photo. [side] : côté du carré central à regarder. L'essai le plus sûr est fait à chaque image, les autres
     * tour à tour : [ROUNDS] images les font tous, et chacune coûte peu (tout refaire à chaque image vidait la batterie).
     */
    fun read(data: ByteArray, stride: Int, w: Int, h: Int, side: Int): String? {
        val round = turn++ % ROUNDS
        val s = minOf(side, w, h) / 2 * 2
        val g = ByteArray(s * s)
        for (y in 0 until s) System.arraycopy(data, ((h - s) / 2 + y) * stride + (w - s) / 2, g, y * s, s)
        for (q in squares(g, s, s)) {
            // Un peu de blanc autour, sans atteindre les écritures voisines
            val m = q.size / 16 + 4
            val x = (q.x - m).coerceAtLeast(0); val y = (q.y - m).coerceAtLeast(0)
            val cw = minOf(s, q.x + q.w + m) - x; val ch = minOf(s, q.y + q.h + m) - y
            val part = PlanarYUVLuminanceSource(g, s, s, x, y, cw, ch, false)
            attempt(square, HybridBinarizer(part))?.let { return it }
            // Remis à une taille connue : trop petit, il est agrandi ; en pointillés (jet d'encre), les points se rejoignent
            val size = SIZES[round % SIZES.size]
            val k = size.toFloat() / q.size
            val rw = (cw * k).toInt(); val rh = (ch * k).toInt()
            val cut = ByteArray(cw * ch) { g[(y + it / cw) * s + x + it % cw] }
            val r = PlanarYUVLuminanceSource(resize(if (k > 1) cut else BoxReader.smooth(cut, cw, ch), cw, ch, rw, rh), rw, rh, 0, 0, rw, rh, false)
            attempt(square, if (round < SIZES.size) GlobalHistogramBinarizer(r) else HybridBinarizer(r))?.let { return it }
            when (round) {
                0 -> attempt(square, GlobalHistogramBinarizer(part))?.let { return it }
                // Carré clair sur fond sombre
                3 -> attempt(square, HybridBinarizer(part.invert()))?.let { return it }
            }
        }
        // Code-barres, ou carré que le repérage a manqué : l'image entière, réduite de moitié sauf une fois par tour
        return when (round) {
            0 -> attempt(any, HybridBinarizer(PlanarYUVLuminanceSource(BoxReader.shrink(g, s, s), s / 2, s / 2, 0, 0, s / 2, s / 2, false)))
            3 -> attempt(any, HybridBinarizer(PlanarYUVLuminanceSource(g, s, s, 0, 0, s, s, false)))
            else -> null
        }
    }

    private fun attempt(reader: MultiFormatReader, b: Binarizer): String? = try { reader.decodeWithState(BinaryBitmap(b)).text } catch (_: Exception) { null } finally { reader.reset() }

    internal class Square(val x: Int, val y: Int, val w: Int, val h: Int) { val size get() = maxOf(w, h) }

    companion object {
        /** Tailles essayées pour un carré d'une vingtaine de cases. */
        private val SIZES = listOf(220, 110, 80)
        /** Nombre d'images pour faire tous les essais. */
        internal const val ROUNDS = 6

        /** Agrandit en adoucissant, ou réduit en faisant la moyenne de chaque zone. */
        internal fun resize(g: ByteArray, w: Int, h: Int, nw: Int, nh: Int): ByteArray = ByteArray(nw * nh) { i ->
            val fx = (i % nw + .5f) * w / nw; val fy = (i / nw + .5f) * h / nh
            if (nw >= w) {
                val x = (fx - .5f).coerceIn(0f, w - 1.001f); val y = (fy - .5f).coerceIn(0f, h - 1.001f)
                val a = x.toInt(); val b = y.toInt(); val u = x - a; val v = y - b
                fun p(px: Int, py: Int) = (g[minOf(py, h - 1) * w + minOf(px, w - 1)].toInt() and 255)
                ((p(a, b) * (1 - u) + p(a + 1, b) * u) * (1 - v) + (p(a, b + 1) * (1 - u) + p(a + 1, b + 1) * u) * v).toInt().toByte()
            } else {
                val rx = w / 2f / nw; val ry = h / 2f / nh; var sum = 0; var n = 0
                for (y in (fy - ry).toInt().coerceAtLeast(0)..(fy + ry).toInt().coerceAtMost(h - 1)) for (x in (fx - rx).toInt().coerceAtLeast(0)..(fx + rx).toInt().coerceAtMost(w - 1)) { sum += g[y * w + x].toInt() and 255; n++ }
                (sum / n).toByte()
            }
        }

        /** Zones à peu près carrées et pleines de contrastes, les plus proches du centre d'abord ; quatre au plus. */
        internal fun squares(g: ByteArray, w: Int, h: Int): List<Square> {
            // Maille large, puis fine : la fine sépare un petit carré des écritures toutes proches
            val all = zones(g, w, h, 8)
            for (z in zones(g, w, h, 4)) if (all.none { kotlin.math.abs(it.x - z.x) < 12 && kotlin.math.abs(it.y - z.y) < 12 && kotlin.math.abs(it.size - z.size) < 20 }) all += z
            return all.sortedBy { val dx = it.x + it.w / 2 - w / 2; val dy = it.y + it.h / 2 - h / 2; dx * dx + dy * dy }.take(4)
        }

        private fun zones(g: ByteArray, w: Int, h: Int, cell: Int): ArrayList<Square> {
            val cw = w / cell; val ch = h / cell
            val busy = BooleanArray(cw * ch) { i ->
                var lo = 255; var hi = 0
                val px = i % cw * cell; val py = i / cw * cell
                for (y in py until py + cell) for (x in px until px + cell) { val v = g[y * w + x].toInt() and 255; if (v < lo) lo = v; if (v > hi) hi = v }
                hi - lo > 45
            }
            val out = ArrayList<Square>(); val stack = IntArray(cw * ch)
            for (start in busy.indices) {
                if (!busy[start]) continue
                var top = 0; var n = 0; var x0 = cw; var x1 = 0; var y0 = ch; var y1 = 0
                stack[top++] = start; busy[start] = false
                while (top > 0) {
                    val i = stack[--top]; val x = i % cw; val y = i / cw; n++
                    if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = x + dx; val ny = y + dy
                        if (nx in 0 until cw && ny in 0 until ch && busy[ny * cw + nx]) { busy[ny * cw + nx] = false; stack[top++] = ny * cw + nx }
                    }
                }
                val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
                // Penché, un carré remplit au moins la moitié de son cadre
                if (minOf(bw, bh) * cell >= 40 && maxOf(bw, bh) * 10 <= minOf(bw, bh) * 15 && n * 100 >= bw * bh * 45) out += Square(x0 * cell, y0 * cell, bw * cell, bh * cell)
            }
            return out
        }
    }
}
