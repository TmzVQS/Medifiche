package app.medifiche

import app.medifiche.data.*
import app.medifiche.labs.BoxReader
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BoxTextTest {
    private val aug28 = LocalDate.of(2028, 8, 31)

    @Test fun fourLines() {
        val c = BoxText.parse("PC 03400949497294\nSN 4K7TX92MB1\nLot A24B17\nEXP 08/2028")!!
        assertEquals("3400949497294", c.cip13); assertEquals("03400949497294", c.gtin)
        assertEquals("4K7TX92MB1", c.serial); assertEquals("A24B17", c.lot); assertEquals(aug28, c.expiry)
    }

    @Test fun otherLayouts() {
        val c = BoxText.parse("Lot: 5F0832 EXP: 08-2028\nPC: 0 3400 949 497 294")!!
        assertEquals("5F0832", c.lot); assertEquals(aug28, c.expiry); assertEquals("3400949497294", c.cip13)
        // Étiquette seule, valeur en dessous
        val d = BoxText.parse("LOT\nA24B17\nEXP\n08 2028")!!
        assertEquals("A24B17", d.lot); assertEquals(aug28, d.expiry)
        // Étiquette sans valeur : la ligne d'après n'est pas prise pour un lot
        assertNull(BoxText.parse("LOT\nEXP"))
        assertEquals("", BoxText.parse("LOT\nSN 12345678\nEXP 08/2028")!!.lot)
    }

    @Test fun misreadDigits() {
        assertEquals("3400949497294", BoxText.parse("PC O34OO949497294")!!.cip13)
        // Un chiffre faux : la clé de contrôle ne va plus
        assertNull(BoxText.parse("PC 03400949497284"))
    }

    @Test fun manufactureDateIsNotExpiry() {
        assertEquals(aug28, BoxText.parse("FAB 08/2025\nEXP 08/2028")!!.expiry)
        assertNull(BoxText.parse("FAB 08/2025"))
    }

    @Test fun dates() {
        for (s in listOf("08/2028", "08.2028", "08 2028", "08/28", "2028-08", "31/08/2028", "2028-08-31", "AUG 2028", "AOÛ 2028", "AOUT 2028")) assertEquals(s, aug28, BoxText.date(s))
        for (s in listOf("13/2028", "08/1928", "31 08 28", "03 20", "bonjour")) assertNull(s, BoxText.date(s))
    }

    @Test fun foreignBoxOnlyAfterLabel() {
        assertTrue(BoxText.validGtin14("04006381333931"))
        assertEquals("04006381333931", BoxText.parse("PC 04006381333931")!!.gtin)
        assertNull(BoxText.parse("04006381333931"))
        assertNull(BoxText.parse("Comprimés pelliculés\nVoie orale"))
    }

    @Test fun votesNeedTwoIdenticalReads() {
        val v = BoxVotes(); val a = BoxText.parse("PC 03400949497294\nLot A24B17\nEXP 08/2028")
        assertTrue(v.add(a).isEmpty)
        val two = v.add(BoxText.parse("PC 03400949497294\nLot A24817\nEXP 08/2028"))
        assertEquals("3400949497294", two.cip13); assertEquals(aug28, two.expiry); assertEquals("", two.lot)
        assertEquals("A24B17", v.add(a).lot)
        // Une autre boîte : rien ne reste de la première
        val b = BoxText.parse("PC 03400930000007\nLot Z9999")
        assertEquals(BoxCode(), v.add(b)); assertEquals(null, v.add(b).expiry)
    }

    @Test fun oldProductNeverGoesWithNewLot() {
        val v = BoxVotes(); val a = BoxText.parse("PC 03400949497294\nLot A24B17")
        repeat(5) { v.add(a) }
        // Autre boîte dont le PC est illisible
        repeat(8) { val c = v.add(BoxText.parse("Lot Z9999")); assertEquals("", c.cip13) }
    }

    @Test fun readsOnlyWhereSomethingIsWritten() {
        val w = 800; val h = 600
        assertFalse(BoxReader.hasWriting(ByteArray(w * h) { -56 }, w, h))
        // Une table : quelques grands bords et une ombre progressive
        assertFalse(BoxReader.hasWriting(ByteArray(w * h) { i -> (if (i % w / 160 % 2 == 0) 60 + i / w / 10 else 180).toByte() }, w, h))
        // Une ligne de lettres de 40 points de haut
        assertTrue(BoxReader.hasWriting(ByteArray(w * h) { i -> (if (i / w in 280..320 && i % w in 200..600 && i % w / 8 % 2 == 0) 60 else 200).toByte() }, w, h))
    }

    @Test fun inkGetsThicker() {
        val g = ByteArray(49) { -1 }; g[24] = 0
        assertEquals(25, BoxReader.darkest(g, 7, 7).count { it.toInt() == 0 })
        assertEquals(-1, BoxReader.smooth(ByteArray(49) { -1 }, 7, 7)[24].toInt())
    }

    @Test fun uprightTurnsLikeTheCamera() {
        // 3 × 2 : 1 2 3 / 4 5 6
        val g = byteArrayOf(1, 2, 3, 4, 5, 6)
        assertArrayEquals(byteArrayOf(4, 1, 5, 2, 6, 3), BoxReader.upright(g, 3, 3, 2, 90, 2, 3))
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), BoxReader.upright(g, 3, 3, 2, 180, 3, 2))
        assertArrayEquals(byteArrayOf(3, 6, 2, 5, 1, 4), BoxReader.upright(g, 3, 3, 2, 270, 2, 3))
        assertArrayEquals(g, BoxReader.upright(g, 3, 3, 2, 0, 3, 2))
    }
}
