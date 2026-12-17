package app.medifiche.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

fun uriFor(context: Context, f: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)

/** Partage un fichier (et un texte) avec une autre appli ; [email] pré-remplit le destinataire si l'appli le gère. */
fun share(context: Context, f: File?, mime: String, text: String? = null, subject: String? = null, email: String? = null) {
    val i = Intent(Intent.ACTION_SEND).setType(if (f != null) mime else "text/plain")
    if (f != null) {
        val u = uriFor(context, f)
        i.putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(f.name, u)
    }
    if (text != null) i.putExtra(Intent.EXTRA_TEXT, text)
    if (subject != null) i.putExtra(Intent.EXTRA_SUBJECT, subject)
    if (!email.isNullOrBlank()) i.putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
    runCatching { context.startActivity(Intent.createChooser(i, "Envoyer avec…")) }
}

/** Ouvre un PDF dans le lecteur du téléphone (ou propose de le partager). */
fun openPdf(context: Context, f: File) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(context, f), "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { context.startActivity(i) } catch (_: ActivityNotFoundException) { share(context, f, "application/pdf") }
}

/** Page de Médifiche dans les réglages d'Android (autorisation refusée pour de bon). */
fun openAppSettings(context: Context) {
    runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
}

fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

fun dial(context: Context, phone: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' }))) }
}

fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}
