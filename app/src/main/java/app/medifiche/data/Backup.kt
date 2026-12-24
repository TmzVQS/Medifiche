package app.medifiche.data

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import app.medifiche.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Erreur de sauvegarde à montrer telle quelle (déjà en français). */
class BackupException(message: String) : IOException(message)

/**
 * Chiffrement d'une sauvegarde par mot de passe : PBKDF2-SHA256 → AES-256-GCM.
 * Format : « MEDIFIC1 » | itérations (4 octets) | sel (16) | IV (12) | données chiffrées.
 */
object BackupCrypto {
    private val MAGIC = "MEDIFIC1".toByteArray()
    const val ITERATIONS = 210_000
    const val MIN_PASSWORD = 8

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        val ct = c.doFinal(plain)
        return ByteBuffer.allocate(MAGIC.size + 4 + 16 + 12 + ct.size).put(MAGIC).putInt(iterations).put(salt).put(iv).put(ct).array()
    }

    fun isBackup(data: ByteArray) = data.size > MAGIC.size + 32 && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        if (!isBackup(data)) throw BackupException("Ce fichier n'est pas une sauvegarde Médifiche.")
        val b = ByteBuffer.wrap(data, MAGIC.size, data.size - MAGIC.size)
        val iterations = b.int
        if (iterations !in 1_000..10_000_000) throw BackupException("Sauvegarde abîmée ou d'un format inconnu.")
        val salt = ByteArray(16).also { b.get(it) }
        val iv = ByteArray(12).also { b.get(it) }
        val ct = ByteArray(b.remaining()).also { b.get(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(MAGIC)
        return try { c.doFinal(ct) } catch (_: AEADBadTagException) {
            throw BackupException("Mot de passe incorrect (ou fichier abîmé).")
        }
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }
}

/** Contenu d'une sauvegarde (avant chiffrement) : un zip avec la base, les réglages et une fiche. */
object BackupArchive {
    const val FORMAT = 1

    /** [docs] : photos d'ordonnances (nom de fichier → contenu). */
    fun pack(db: ByteArray, prefsJson: String, created: Long, appVersion: String, docs: Map<String, ByteArray> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("info.json", JSONObject().put("format", FORMAT).put("created", created).put("app", appVersion).toString().toByteArray())
            put("prefs.json", prefsJson.toByteArray())
            put("medifiche.db", db)
            docs.forEach { (name, bytes) -> put(DOCS + name, bytes) }
        }
        return out.toByteArray()
    }

    class Content(val db: ByteArray, val prefsJson: String?, val created: Long, val appVersion: String, val docs: Map<String, ByteArray> = emptyMap())

    private const val DOCS = "documents/"

    fun unpack(zip: ByteArray): Content {
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) { val e = z.nextEntry ?: break; files[e.name] = z.readBytes() }
        }
        val info = files["info.json"]?.let { JSONObject(String(it)) } ?: throw BackupException("Sauvegarde incomplète.")
        if (info.optInt("format") > FORMAT) throw BackupException("Sauvegarde faite par une version plus récente de Médifiche : mettez l'appli à jour.")
        val db = files["medifiche.db"] ?: throw BackupException("Sauvegarde incomplète.")
        return Content(db, files["prefs.json"]?.let { String(it) }, info.optLong("created"), info.optString("app"),
            // Un nom de fichier venu d'ailleurs ne doit jamais pouvoir sortir du dossier
            files.filterKeys { it.startsWith(DOCS) }.mapKeys { it.key.removePrefix(DOCS) }.filterKeys { Documents.validName(it) })
    }

    /** Nom de fichier d'une sauvegarde : trié par date dans n'importe quel explorateur. */
    fun fileName(time: LocalDateTime): String = "Medifiche-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH'h'mm")) + ".medifiche"

    fun isBackupName(name: String) = name.startsWith("Medifiche-") && name.endsWith(".medifiche")

    /** Sauvegardes à effacer pour n'en garder que [keep] (les plus récentes, d'après le nom). */
    fun toPrune(names: Collection<String>, keep: Int): List<String> =
        names.filter(::isBackupName).sortedDescending().drop(keep)
}

/** Petits secrets (mots de passe) chiffrés par une clé qui ne quitte pas le téléphone. */
object SecretBox {
    private const val ALIAS = "medifiche_secrets"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun seal(text: String): String {
        if (text.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun open(sealed: String): String? = runCatching {
        if (sealed.isEmpty()) return null
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()
}

/**
 * Sauvegardes chiffrées de Médifiche : vers un dossier choisi (téléphone, carte, cloud qui s'y affiche)
 * ou à partager (Proton Drive…). Automatique au plus une fois par jour, à l'ouverture de l'appli.
 */
class Backup(
    private val context: Context,
    private val prefs: Prefs,
    private val db: Db,
    private val afterRestore: () -> Unit,
) {
    data class State(val running: Boolean = false, val last: Long = 0, val where: String = "", val error: String = "")

    private val _state = MutableStateFlow(State(last = prefs.backupLast, where = prefs.backupLastWhere, error = prefs.backupError))
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    val hasPassword: Boolean get() = SecretBox.open(prefs.backupSecret) != null
    val hasDestination: Boolean get() = prefs.backupFolder.isNotEmpty()

    fun setPassword(pw: String) { prefs.backupSecret = SecretBox.seal(pw) }

    fun setFolder(uri: Uri?, name: String) {
        prefs.backupFolder.takeIf { it.isNotEmpty() }?.let { old ->
            // Le même dossier peut aussi être celui des analyses : son accès est alors gardé
            if (old != prefs.labFolder) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), FLAGS) }
        }
        if (uri != null) context.contentResolver.takePersistableUriPermission(uri, FLAGS)
        prefs.backupFolder = uri?.toString().orEmpty()
        prefs.backupFolderName = if (uri == null) "" else name
    }

    /** Fabrique une sauvegarde chiffrée (en mémoire) et son nom de fichier. */
    private fun build(): Pair<String, ByteArray> {
        val pw = SecretBox.open(prefs.backupSecret) ?: throw BackupException("Choisissez d'abord un mot de passe de sauvegarde.")
        val tmp = File(context.cacheDir, "backup-db.tmp")
        try {
            db.exportTo(tmp)
            val zip = BackupArchive.pack(tmp.readBytes(), prefs.exportJson(), System.currentTimeMillis(), BuildConfig.VERSION_NAME, Documents.all(context, db))
            return BackupArchive.fileName(LocalDateTime.now()) to BackupCrypto.encrypt(zip, pw.toCharArray())
        } finally { tmp.delete() }
    }

    /** Sauvegarde dans un fichier temporaire, à partager (Proton Drive, e-mail…). */
    suspend fun buildForSharing(): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            val (name, bytes) = build()
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.filter { BackupArchive.isBackupName(it.name) }?.forEach { it.delete() }
            File(dir, name).apply { writeBytes(bytes) }
        }
    }

    /** Envoie une sauvegarde vers le dossier réglé. */
    suspend fun runNow(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            _state.value = _state.value.copy(running = true)
            val done = mutableListOf<String>()
            val errors = mutableListOf<String>()
            try {
                if (!hasDestination) throw BackupException("Choisissez un dossier.")
                val (name, bytes) = build()
                if (prefs.backupFolder.isNotEmpty()) try {
                    toFolder(Uri.parse(prefs.backupFolder), name, bytes); done += prefs.backupFolderName.ifEmpty { "dossier" }
                } catch (t: Throwable) { Log.w(TAG, "dossier", t); errors += "Dossier : " + message(t) }
            } catch (t: Throwable) { errors += message(t) }
            if (done.isNotEmpty()) { prefs.backupLast = System.currentTimeMillis(); prefs.backupLastWhere = done.joinToString(" et ") }
            // Entrepôt (s'il est installé) envoie tout de suite la sauvegarde du dossier vers l'ordinateur
            if (prefs.backupFolder.isNotEmpty() && done.isNotEmpty())
                runCatching { context.sendBroadcast(android.content.Intent("app.entrepot.SAUVEGARDE_PRETE").setPackage("app.entrepot")) }
            prefs.backupError = errors.joinToString("\n")
            _state.value = State(false, prefs.backupLast, prefs.backupLastWhere, prefs.backupError)
            errors.isEmpty()
        }
    }

    /** Sauvegarde automatique : au plus une par jour, si elle est réglée. */
    suspend fun autoIfDue() {
        if (!prefs.backupAuto || !hasDestination || !hasPassword) return
        if (System.currentTimeMillis() - prefs.backupLast in 0 until DAY_MS) return
        // Tout vient d'être effacé : des sauvegardes vides finiraient par remplacer les bonnes
        if (db.persons().isEmpty()) return
        // Après un échec, pas plus d'un essai toutes les 6 h
        if (prefs.backupError.isNotEmpty() && System.currentTimeMillis() - lastAttempt < 6 * 3600_000L) return
        if (!trying.compareAndSet(false, true)) return
        lastAttempt = System.currentTimeMillis()
        try { runNow() } finally { trying.set(false) }
    }
    @Volatile private var lastAttempt = 0L
    private val trying = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Écrit la sauvegarde dans le dossier, rangée par année / mois / semaine, et ne garde que les [KEEP] plus récentes. */
    private fun toFolder(tree: Uri, name: String, bytes: ByteArray) {
        val folder = CalendarFolder(context.contentResolver, tree)
        if (!folder.accessible()) throw BackupException("Ce dossier n'est plus accessible : choisissez-le à nouveau.")
        val accept = BackupArchive::isBackupName
        folder.tidy(accept)
        try { folder.write(name, "application/octet-stream", bytes, accept) }
        catch (e: IllegalStateException) { throw BackupException("Impossible d'écrire dans ce dossier.") }
        folder.prune(accept, KEEP)
    }

    data class Restored(val rows: Int, val created: Long)

    /** Lit une sauvegarde et remplace les données et réglages de Médifiche par les siens. */
    suspend fun restore(uri: Uri, password: String): Restored = withContext(Dispatchers.IO) {
        mutex.withLock {
            val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw BackupException("Impossible d'ouvrir ce fichier.")
            restoreBytes(data, password)
        }
    }

    fun restoreBytes(data: ByteArray, password: String): Restored {
        val content = BackupArchive.unpack(BackupCrypto.decrypt(data, password.toCharArray()))
        val tmp = File(context.cacheDir, "restore-db.tmp")
        try {
            tmp.writeBytes(content.db)
            // Les photos d'abord : une base restaurée ne doit pas montrer des documents absents
            content.docs.forEach { (name, bytes) -> Documents.write(context, name, bytes) }
            val rows = db.restoreFrom(tmp)
            Documents.prune(context, db)
            content.prefsJson?.let { prefs.importJson(it) }
            // Le mot de passe de la sauvegarde devient celui des prochaines (s'il n'y en avait pas)
            if (!hasPassword) setPassword(password)
            afterRestore()
            return Restored(rows, content.created)
        } finally { tmp.delete(); File(tmp.path + "-journal").delete() }
    }

    private fun message(t: Throwable) = when (t) {
        is BackupException -> t.message.orEmpty()
        is SecurityException -> "Ce dossier n'est plus accessible : choisissez-le à nouveau."
        else -> t.message ?: t.javaClass.simpleName
    }

    companion object {
        private const val TAG = "Medifiche"
        const val KEEP = 7
        const val DAY_MS = 24 * 3600_000L
        private const val FLAGS = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
