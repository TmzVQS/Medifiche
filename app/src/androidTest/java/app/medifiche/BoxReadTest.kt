package app.medifiche

import android.graphics.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.medifiche.data.BoxVotes
import app.medifiche.labs.BoxReader
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Étiquettes dessinées comme sur une boîte, à la taille que voit l'appareil photo, puis lues par Tesseract. */
@RunWith(AndroidJUnit4::class)
class BoxReadTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun label(tilt: Float, dots: Boolean): ByteArray {
        val b = Bitmap.createBitmap(840, 600, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(Color.rgb(215, 215, 215)); c.rotate(tilt, 420f, 300f)
        val r = java.util.Random(3); p.color = Color.rgb(40, 40, 40)
        for (i in 0 until 22) for (j in 0 until 22) if (i == 21 || j == 0 || r.nextBoolean()) c.drawRect(40f + j * 9, 190f + i * 9, 49f + j * 9, 199f + i * 9, p)
        p.textSize = 42f; p.typeface = Typeface.SANS_SERIF
        listOf("PC 03400949497294", "SN 4K7TX92MB1", "Lot A24B17", "EXP 08/2028").forEachIndexed { i, t -> c.drawText(t, 290f, 220f + i * 58, p) }
        val px = IntArray(840 * 600).also { b.getPixels(it, 0, 840, 0, 0, 840, 600) }
        return ByteArray(px.size) { i ->
            val x = i % 840; val y = i / 840
            // Ombre d'un côté, bruit, et trame de points de l'impression à jet d'encre
            var v = px[i] and 255
            if (dots && x > 270 && (x % 5 == 4 || y % 5 == 4)) v = maxOf(v, 160)
            (v * (60 + 40 * x / 840) / 100 + r.nextInt(12) - 6).coerceIn(0, 255).toByte()
        }
    }

    @Test fun readsPrintedLines() {
        val log = StringBuilder(); var clean = 0; val reader = BoxReader(ctx)
        try {
            for (dots in listOf(false, true)) for (tilt in listOf(0f, 3f, -3f)) {
                val votes = BoxVotes(); var got = votes.add(null); val t = System.currentTimeMillis()
                repeat(9) { got = votes.add(reader.read(label(tilt, dots), 840, 600)) }
                log.append("pointillés=$dots inclinaison=$tilt ${(System.currentTimeMillis() - t) / 9} ms : $got\n")
                if (got.cip13.isNotEmpty()) assertEquals("3400949497294", got.cip13)
                got.expiry?.let { assertEquals(LocalDate.of(2028, 8, 31), it) }
                if (!dots && got.lot == "A24B17" && got.expiry != null && got.cip13.isNotEmpty()) clean++
            }
        } finally { reader.close() }
        android.util.Log.i("BoxReadTest", log.toString())
        assertTrue(log.toString(), clean == 3)
    }
}
