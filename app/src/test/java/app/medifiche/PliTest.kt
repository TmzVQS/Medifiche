package app.medifiche

import app.medifiche.data.Pli
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

class PliTest {
    @Test fun roundTripAndLink() {
        val content = "%PDF-1.4 relevé".toByteArray()
        val s = Pli.seal("Relevé é.pdf", content)
        assertTrue(s.link.startsWith("https://tmzvqs.github.io/Pli/#"))
        assertArrayEquals(s.key, Base64.getUrlDecoder().decode(s.link.substringAfter('#')))
        val (name, back) = Pli.open(s.bytes, s.key)
        assertEquals("Relevé é.pdf", name)
        assertArrayEquals(content, back)
        // Fichier d'exemple pour vérifier la page web (scripts de test hors dépôt)
        System.getProperty("pli.out")?.let { File(it).writeBytes(s.bytes); File("$it.lien").writeText(s.link) }
    }

    @Test(expected = Exception::class) fun wrongKeyFails() {
        val s = Pli.seal("a.pdf", byteArrayOf(1, 2, 3))
        Pli.open(s.bytes, ByteArray(32))
    }
}
