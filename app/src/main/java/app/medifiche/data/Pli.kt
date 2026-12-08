package app.medifiche.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Envoi chiffré d'un document à un soignant, sans serveur (format « .pli », page https://tmzvqs.github.io/Pli/).
 * Fichier : « PLI1 » + IV (12 octets) + AES-256-GCM de [longueur du nom (2 octets) + nom UTF-8 + contenu].
 * La clé (32 octets) part à part, dans la partie « # » du lien : elle n'est jamais envoyée au serveur de la page.
 */
object Pli {
    const val PAGE = "https://tmzvqs.github.io/Pli/"
    private val MAGIC = "PLI1".toByteArray()

    class Sealed(val bytes: ByteArray, val key: ByteArray) {
        val link: String get() = PAGE + "#" + Base64.getUrlEncoder().withoutPadding().encodeToString(key)
    }

    fun seal(name: String, content: ByteArray, random: SecureRandom = SecureRandom()): Sealed {
        val key = ByteArray(32).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val n = name.toByteArray(Charsets.UTF_8).take(4000).toByteArray()
        val plain = byteArrayOf((n.size shr 8).toByte(), n.size.toByte()) + n + content
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return Sealed(MAGIC + iv + c.doFinal(plain), key)
    }

    /** Pour les tests : le chemin inverse, comme la page web. */
    fun open(bytes: ByteArray, key: ByteArray): Pair<String, ByteArray> {
        require(bytes.size > 16 && bytes.copyOfRange(0, 4).contentEquals(MAGIC)) { "Pas un fichier .pli" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes.copyOfRange(4, 16)))
        val p = c.doFinal(bytes, 16, bytes.size - 16)
        val n = ((p[0].toInt() and 0xFF) shl 8) or (p[1].toInt() and 0xFF)
        return String(p, 2, n, Charsets.UTF_8) to p.copyOfRange(2 + n, p.size)
    }
}
