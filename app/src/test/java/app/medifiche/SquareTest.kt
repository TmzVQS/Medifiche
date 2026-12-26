package app.medifiche

import app.medifiche.data.Gs1
import app.medifiche.labs.SquareReader
import com.google.zxing.BarcodeFormat
import com.google.zxing.datamatrix.DataMatrixWriter
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class SquareTest {
    private val gs = '\u001D'
    private val m = DataMatrixWriter().encode("0103400949497294" + "17280831" + "10AB12" + gs + "21SER1", BarcodeFormat.DATA_MATRIX, 0, 0)

    /** Photo de 1600 × 1200 : carré de [module] points par case, décalé du centre, penché, avec ombre, bruit et lignes d'écriture à droite. */
    private fun photo(dx: Int, dy: Int, module: Double, degrees: Double, dots: Boolean = false): ByteArray {
        val w = 1600; val h = 1200; val r = java.util.Random(5); val a = Math.toRadians(degrees); val n = m.width
        return ByteArray(w * h) { i ->
            var sum = 0
            // Quatre points par point : bords adoucis comme par un objectif
            for (k in 0 until 4) {
                val x = i % w + k % 2 * .5 - 800 - dx; val y = i / w + k / 2 * .5 - 600 - dy
                val u = (x * cos(a) + y * sin(a)) / module + n / 2.0; val v = (-x * sin(a) + y * cos(a)) / module + n / 2.0
                val inside = u >= 0 && v >= 0 && u < n && v < n
                val dark = if (inside) m[u.toInt(), v.toInt()] && (!dots || (u % 1 - .5) * (u % 1 - .5) + (v % 1 - .5) * (v % 1 - .5) < .2)
                    else u > n + 2.5 && u < n + 22 && v >= 0 && v < n && (v % 5) < 3 && (u * 1.7).toInt() % 3 != 0
                sum += if (dark) 40 else 215
            }
            (sum / 4 * (65 + 35 * (i % w) / w) / 100 + r.nextInt(10) - 5).coerceIn(0, 255).toByte()
        }
    }

    /** Comme la caméra : quelques images de suite, un tour complet au plus. */
    private fun cip(g: ByteArray): String? { val r = SquareReader(); return (0 until SquareReader.ROUNDS).firstNotNullOfOrNull { r.read(g, 1600, 1600, 1200, 960) }?.let { Gs1.parse(it)?.cip13 } }

    @Test fun squareAnywhereInTheFrame() {
        val missed = ArrayList<String>(); var n = 0
        for ((dx, dy) in listOf(0 to 0, -200 to 0, 120 to -150, -250 to 130)) for (module in listOf(4.0, 7.0, 10.0)) for (deg in listOf(0.0, 8.0, 90.0)) {
            n++; if (cip(photo(dx, dy, module, deg)) != "3400949497294") missed += "$dx,$dy module $module angle $deg"
        }
        assertTrue("${missed.size}/$n : $missed", missed.isEmpty())
    }

    @Test fun inkjetDots() {
        val ok = listOf(0 to 0, -200 to 60).flatMap { (x, y) -> listOf(5.0, 7.0, 9.0).map { cip(photo(x, y, it, 3.0, true)) } }
        println("pointillés : $ok")
        assertTrue("$ok", ok.count { it == "3400949497294" } >= 4)
    }

    /** Un code-barres simple (anciennes boîtes) reste lu. */
    @Test fun oldBarcode() {
        val e = com.google.zxing.oned.EAN13Writer().encode("3400949497294", BarcodeFormat.EAN_13, 0, 0)
        val g = ByteArray(1600 * 1200) { i -> val x = (i % 1600 - 500) / 5; val y = i / 1600; if (y in 500..700 && x in 0 until e.width && i % 1600 >= 500 && e[x, 0]) 40 else -40 }
        assertEquals("3400949497294", cip(g))
    }

    @Test fun plainPictureIsQuick() {
        val g = ByteArray(1600 * 1200) { (it * 31 % 7 + 200).toByte() }; val r = SquareReader(); r.read(g, 1600, 1600, 1200, 960)
        val t = System.nanoTime(); repeat(5) { assertNull(r.read(g, 1600, 1600, 1200, 960)) }
        println("image vide : ${(System.nanoTime() - t) / 5_000_000} ms")
    }
}
