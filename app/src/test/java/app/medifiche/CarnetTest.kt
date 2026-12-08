package app.medifiche

import app.medifiche.carnet.Carnet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.LocalDate

class CarnetTest {
    @Test fun periods() {
        val d = { m: Int, j: Int -> LocalDate.of(2026, m, j) }
        assertEquals("du 1er au 7 décembre 2026", Carnet.period(d(12, 1), d(12, 7)))
        assertEquals("du 28 novembre au 4 décembre 2026", Carnet.period(d(11, 28), d(12, 4)))
        assertEquals("du 20 décembre 2026 au 3 janvier 2027", Carnet.period(d(12, 20), LocalDate.of(2027, 1, 3)))
    }

    @Test fun hkdfVector() {
        // RFC 5869, cas 1
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val okm = Carnet.hkdf(hex("0b".repeat(22)), hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"))
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf", okm.joinToString("") { "%02x".format(it) })
    }

    /** Écrit un colis que le test Rust de Carnet (`opens_android_parcel`) ouvre : build/carnet-test/. */
    @Test fun sealForDesktop() {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = Carnet.encode(kp.public as ECPublicKey)
        assertEquals(65, pub.size)
        val link = Carnet.Link("Mac", "Max", "p1", "jeton", Carnet.b64(pub), null, null)
        val data = Carnet.dataJson(listOf(Carnet.Serie("kcal", "Calories", "kcal", points = mapOf(LocalDate.of(2026, 12, 1) to 1850.0))))
        assertTrue(data.contains("\"2026-12-01\":1850"))
        val bytes = Carnet.seal(link, Carnet.Outgoing("Test", "Relevé", null, null, "r.pdf", "%PDF-1.4 é".toByteArray(), data))
        assertEquals("CARNET01", String(bytes, 0, 8))
        val s = (kp.private as ECPrivateKey).s.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }
        val dir = File("build/carnet-test").apply { mkdirs() }
        File(dir, "android.carnet").writeBytes(bytes)
        File(dir, "android.cle").writeText(Carnet.b64(s))
    }
}
