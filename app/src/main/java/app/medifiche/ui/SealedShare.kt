package app.medifiche.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR code noir sur blanc, un pixel par module (agrandi sans flou à l'affichage). */
fun qrBitmap(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
    val b = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
    for (y in 0 until m.height) for (x in 0 until m.width) b.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    return b
}

/**
 * Après le chiffrement : envoyer le fichier d'un côté, donner le lien (ou le QR code) de l'autre.
 * L'un sans l'autre ne permet pas de lire le document.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SealedDialog(file: Uri, link: String, subject: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val qr = remember(link) { qrBitmap(link).asImageBitmap() }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Envoi chiffré") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Envoyez le fichier chiffré au soignant (mail, messagerie). Seul, il est illisible.", fontSize = 15.sp)
                Button(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, file)
                        .putExtra(Intent.EXTRA_SUBJECT, subject)
                        .putExtra(Intent.EXTRA_TEXT, "Document chiffré. Je vous donne à part le lien pour l'ouvrir.")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "Envoyer le fichier chiffré")) }
                }) { Text("Envoyer le fichier") }
                Text("2. Donnez-lui la clé par un autre chemin : faites-lui scanner ce QR code, ou envoyez-lui le lien par SMS. Il ouvrira le document dans son navigateur, sans rien installer.",
                    fontSize = 15.sp)
                Image(qr, "QR code du lien d'ouverture", filterQuality = FilterQuality.None,
                    modifier = Modifier.align(Alignment.CenterHorizontally).size(220.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Lien", link))
                        Toast.makeText(context, "Lien copié", Toast.LENGTH_SHORT).show()
                    }) { Text("Copier le lien") }
                    OutlinedButton(onClick = {
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Lien pour ouvrir le document chiffré : $link")
                        runCatching { context.startActivity(Intent.createChooser(i, "Envoyer le lien")) }
                    }) { Text("Envoyer le lien") }
                }
                Text("Le lien ne s'affichera plus : gardez cette fenêtre ouverte jusqu'à ce que les deux soient partis.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Terminé") } })
}
