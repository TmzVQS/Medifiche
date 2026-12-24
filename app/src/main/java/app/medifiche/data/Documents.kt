package app.medifiche.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Photos d'ordonnances : réduites, sans position GPS ni autre trace de l'appareil photo, dans l'espace privé de l'appli. */
object Documents {
    private const val MAX_SIDE = 2000
    private val NAME = Regex("[A-Za-z0-9-]{8,64}\\.jpg")

    fun validName(n: String) = NAME.matches(n)
    fun dir(context: Context) = File(context.filesDir, "documents").apply { mkdirs() }
    fun file(context: Context, name: String): File = File(dir(context), if (validName(name)) name else "inconnu.jpg")

    /** Enregistre une photo ; renvoie son nom de fichier, ou null si ce n'est pas une image. */
    fun import(context: Context, uri: Uri): String? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val deg = runCatching { when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }.getOrDefault(0f)
        val k = (MAX_SIDE.toFloat() / maxOf(src.width, src.height)).coerceAtMost(1f)
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(deg); postScale(k, k) }, true)
        val name = UUID.randomUUID().toString() + ".jpg"
        val jpg = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        if (out !== src) out.recycle()
        src.recycle()
        write(context, name, jpg)
        return name
    }

    fun write(context: Context, name: String, bytes: ByteArray) {
        if (!validName(name)) return
        val tmp = File(dir(context), "$name.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(file(context, name))
    }

    /** Fichiers à mettre dans une sauvegarde. */
    fun all(context: Context, db: Db): Map<String, ByteArray> =
        db.documents().map { it.file }.distinct().mapNotNull { n -> file(context, n).takeIf { it.exists() }?.let { n to it.readBytes() } }.toMap()

    /** Efface les photos dont plus aucun document ne parle. */
    fun prune(context: Context, db: Db, now: Boolean = false) {
        val keep = db.documents().map { it.file }.toSet()
        dir(context).listFiles()?.filter { it.name !in keep && (now || System.currentTimeMillis() - it.lastModified() > 60_000) }?.forEach { it.delete() }
    }
}
