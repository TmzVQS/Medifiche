package app.medifiche.carnet

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Envoi à Carnet (appli d'ordinateur, TmzVQS/Carnet) : relevé PDF + données, chiffrés pour un seul ordinateur.
 * Fichier identique dans Nutrifood, Moni-vie et Médifiche ; format décrit dans Carnet/docs/FORMAT.md.
 */
object Carnet {
    /** Un ordinateur Carnet relié, pour une personne (donné par le QR code « carnet://lier?… »). */
    data class Link(
        val computer: String,
        val person: String,
        val personId: String,
        val token: String,
        /** Clé publique P-256 de l'ordinateur (65 octets, base64url). */
        val key: String,
        val ip: String?,
        val port: Int?,
    ) {
        val id get() = "$personId@${key.take(16)}"

        fun toJson() = JSONObject().put("o", computer).put("n", person).put("id", personId).put("t", token).put("k", key)
            .put("ip", ip ?: "").put("p", port ?: 0)

        companion object {
            fun fromJson(o: JSONObject) = Link(o.getString("o"), o.getString("n"), o.getString("id"), o.getString("t"), o.getString("k"),
                o.optString("ip").ifBlank { null }, o.optInt("p").takeIf { it > 0 })
        }
    }

    /** Lit le lien du QR code ; null s'il est incomplet. */
    fun parse(uri: Uri?): Link? {
        if (uri == null || uri.scheme != "carnet" || uri.host != "lier") return null
        fun q(k: String) = uri.getQueryParameter(k)?.takeIf { it.isNotBlank() }
        val key = q("k") ?: return null
        if (runCatching { b64d(key).size }.getOrNull() != 65) return null
        return Link(q("o") ?: "Carnet", q("n") ?: return null, q("id") ?: return null, q("t") ?: return null, key,
            q("ip"), q("p")?.toIntOrNull())
    }

    // ------------------------------------------------------------------ liens enregistrés

    private fun prefs(c: Context) = c.getSharedPreferences("carnet", Context.MODE_PRIVATE)

    fun links(c: Context): List<Link> = runCatching {
        val a = JSONArray(prefs(c).getString("liens", "[]"))
        (0 until a.length()).map { Link.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun save(c: Context, list: List<Link>) {
        prefs(c).edit().putString("liens", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    /** Ajoute (ou met à jour : nouveau jeton, nouvelle adresse) un lien. */
    fun add(c: Context, l: Link) = save(c, links(c).filterNot { it.id == l.id } + l)

    fun remove(c: Context, l: Link) = save(c, links(c).filterNot { it.id == l.id })

    // ------------------------------------------------------------------ données (courbes)

    /** Une mesure jour par jour. [dessin] : « barres » (quantité par jour) ou « courbe » (évolution : poids…). */
    class Serie(val id: String, val nom: String, val unite: String, val decimales: Int = 0, val dessin: String = "barres",
                val objectif: Double? = null, val points: Map<LocalDate, Double>)

    fun dataJson(series: List<Serie>): String = JSONObject().put("v", 1).put("series", JSONArray(series.filter { it.points.isNotEmpty() }.map { s ->
        JSONObject().put("id", s.id).put("nom", s.nom).put("unite", s.unite).put("decimales", s.decimales).put("dessin", s.dessin)
            .apply { s.objectif?.let { put("objectif", it) } }
            .put("points", JSONObject().apply { s.points.toSortedMap().forEach { (d, v) -> if (v.isFinite()) put(d.toString(), v) } })
    })).toString()

    private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")

    /** « du 1er au 7 décembre 2026 », « du 28 novembre au 4 décembre 2026 », « du 20 décembre 2026 au 3 janvier 2027 ». */
    fun period(from: LocalDate, to: LocalDate): String {
        fun d(x: LocalDate) = if (x.dayOfMonth == 1) "1er" else x.dayOfMonth.toString()
        val m = { x: LocalDate -> MONTHS[x.monthValue - 1] }
        return when {
            from == to -> "le ${d(from)} ${m(from)} ${from.year}"
            from.year != to.year -> "du ${d(from)} ${m(from)} ${from.year} au ${d(to)} ${m(to)} ${to.year}"
            from.month != to.month -> "du ${d(from)} ${m(from)} au ${d(to)} ${m(to)} ${to.year}"
            else -> "du ${d(from)} au ${d(to)} ${m(to)} ${to.year}"
        }
    }

    // ------------------------------------------------------------------ chiffrement

    /** Ce qu'on envoie : un document (facultatif) et des données (facultatives). */
    class Outgoing(val app: String, val title: String, val from: LocalDate?, val to: LocalDate?,
                   val pdfName: String?, val pdf: ByteArray?, val data: String?)

    private val MAGIC = "CARNET01".toByteArray()

    fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun b64d(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trim().trimEnd('='))

    private fun p256(): ECParameterSpec {
        val g = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        return (g.generateKeyPair().public as ECPublicKey).params
    }

    private fun fixed(n: BigInteger): ByteArray {
        val b = n.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    fun encode(p: ECPublicKey): ByteArray = byteArrayOf(4) + fixed(p.w.affineX) + fixed(p.w.affineY)

    fun decode(b: ByteArray, params: ECParameterSpec = p256()): java.security.PublicKey {
        require(b.size == 65 && b[0] == 4.toByte()) { "clé de l'ordinateur invalide" }
        val point = ECPoint(BigInteger(1, b.copyOfRange(1, 33)), BigInteger(1, b.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, params))
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** HKDF-SHA256, 32 octets. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray = hmac(hmac(salt, ikm), info + byteArrayOf(1)).copyOf(32)

    /** Le colis chiffré pour l'ordinateur de [link]. */
    fun seal(link: Link, out: Outgoing, now: LocalDateTime = LocalDateTime.now(), random: SecureRandom = SecureRandom()): ByteArray {
        val recipientBytes = b64d(link.key)
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }
        val eph = gen.generateKeyPair()
        val ephBytes = encode(eph.public as ECPublicKey)
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(eph.private); doPhase(decode(recipientBytes, (eph.public as ECPublicKey).params), true); generateSecret()
        }
        val key = hkdf(shared, ephBytes + recipientBytes, "carnet 1".toByteArray())
        val files = buildList {
            if (out.pdf != null) add(Triple(out.pdfName ?: "document.pdf", out.pdf, false))
            if (out.data != null) add(Triple("donnees.json", out.data.toByteArray(), true))
        }
        val header = JSONObject().put("v", 1).put("personne", link.personId).put("jeton", link.token).put("appli", out.app)
            .put("titre", out.title).put("envoye", now.withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            .apply { out.from?.let { put("du", it.toString()) }; out.to?.let { put("au", it.toString()) } }
            .put("fichiers", JSONArray(files.map { (n, b, d) -> JSONObject().put("nom", n).put("taille", b.size).put("donnees", d) }))
            .toString().toByteArray()
        val plain = ByteArrayOutputStream().apply {
            write(java.nio.ByteBuffer.allocate(4).putInt(header.size).array()); write(header); files.forEach { write(it.second) }
        }.toByteArray()
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
        return MAGIC + ephBytes + iv + c.doFinal(plain)
    }

    // ------------------------------------------------------------------ envoi

    sealed interface Result {
        /** Reçu par l'ordinateur sur le Wi-Fi. */
        data class Delivered(val message: String) : Result
        /** Refusé par l'ordinateur (téléphone délié, personne retirée…). */
        data class Refused(val message: String) : Result
        /** Ordinateur injoignable : le fichier est prêt à être envoyé autrement. */
        data class File(val file: java.io.File) : Result
    }

    /**
     * Essaie le Wi-Fi (ordinateur allumé, Carnet ouvert, même réseau), sinon prépare le fichier `.carnet`
     * dans [dir] (partagé ensuite par mail ou messagerie). À appeler hors du fil principal.
     */
    fun send(c: Context, link: Link, out: Outgoing, dir: java.io.File): Result {
        val bytes = seal(link, out)
        if (link.ip != null && link.port != null) {
            runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(link.ip, link.port), 2500)
                    s.soTimeout = 30000
                    s.getOutputStream().apply { write(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array()); write(bytes); flush() }
                    JSONObject(s.getInputStream().bufferedReader().readLine())
                }
            }.getOrNull()?.let { r ->
                return if (r.optBoolean("ok")) Result.Delivered(r.optString("message")) else Result.Refused(r.optString("message"))
            }
        }
        dir.mkdirs()
        dir.listFiles { f -> f.name.endsWith(".carnet") }?.forEach { it.delete() }
        val name = "${out.app}-${link.person}-${LocalDate.now()}".replace(Regex("""[^\p{L}\p{N}._-]"""), "_") + ".carnet"
        return Result.File(java.io.File(dir, name).apply { writeBytes(bytes) })
    }
}
