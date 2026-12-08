package app.medifiche.carnet

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Texte au vouvoiement ou au tutoiement, comme le reste de l'appli. */
private fun v(vous: String, tu: String) = if (AppInfo.TU) tu else vous

/** Les trois applis qui savent envoyer à Carnet (pour proposer de les relier d'un coup). */
private val SIBLINGS = listOf("Nutrifood" to "app.nutrifood", "Moni-vie" to "app.monivie", "Médifiche" to "app.medifiche")

/** Ouverte par le QR code de Carnet (« carnet://lier?… ») : relie cette appli à l'ordinateur, pour une personne. */
class LinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = Carnet.parse(intent?.data)
        setContent { CarnetTheme { LinkDialog(link, intent?.data) { finish() } } }
    }

    @Composable
    private fun LinkDialog(link: Carnet.Link?, uri: android.net.Uri?, close: () -> Unit) {
        val context = LocalContext.current
        var done by remember { mutableStateOf(false) }
        if (link == null) {
            AlertDialog(onDismissRequest = close, title = { Text("Lien Carnet incomplet") },
                text = { Text(v("Ce QR code ne peut pas être lu. Sur l'ordinateur, ouvrez de nouveau la page « Relier son téléphone » de la personne et scannez le code affiché.", "Ce QR code ne peut pas être lu. Sur l'ordinateur, ouvre de nouveau la page « Relier son téléphone » de la personne et scanne le code affiché.")) },
                confirmButton = { TextButton(onClick = close) { Text("Fermer") } })
            return
        }
        val already = remember { Carnet.links(context).any { it.id == link.id } }
        // Autres applis installées (version normale, ou de test si celle-ci en est une)
        val debug = context.packageName.endsWith(".debug")
        val others = remember {
            SIBLINGS.mapNotNull { (name, pkg) ->
                val p = if (debug) "$pkg.debug" else pkg
                if (p == context.packageName) null
                else runCatching { context.packageManager.getPackageInfo(p, 0); name to p }.getOrNull()?.let { Triple(it.first, it.second, pkg) }
            }
        }
        AlertDialog(onDismissRequest = close,
            title = { Text(if (done) "C'est relié" else "Relier à Carnet") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!done) {
                        Text("${AppInfo.NAME} pourra envoyer ses relevés et ses données à « ${link.computer} », dans le dossier de ${link.person}.", fontSize = 15.sp)
                        Text(v("Tout est chiffré sur ce téléphone : seul cet ordinateur peut les lire. Rien ne part sans que vous le demandiez.", "Tout est chiffré sur ce téléphone : seul cet ordinateur peut les lire. Rien ne part sans que tu le demandes."),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (already) Text("Ce lien existe déjà : il sera mis à jour.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("Pour envoyer : ${AppInfo.WHERE}, puis « Envoyer à ${link.person} ».", fontSize = 15.sp)
                        if (others.isNotEmpty()) {
                            Text("Relier aussi :", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            others.forEach { (name, p, base) ->
                                OutlinedButton(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).setComponent(ComponentName(p, "$base.carnet.LinkActivity")))
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text(name) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (!done) TextButton(onClick = { Carnet.add(context, link); done = true }) { Text("Relier") }
                else TextButton(onClick = close) { Text("Terminé") }
            },
            dismissButton = { if (!done) TextButton(onClick = close) { Text("Annuler") } })
    }
}

/**
 * Boutons « Envoyer à … » pour chaque Carnet relié. [build] prépare le relevé (hors du fil principal) ;
 * [dir] est un dossier du cache partagé par le FileProvider de l'appli (« <id>.files »).
 */
@Composable
fun CarnetSend(build: suspend () -> Carnet.Outgoing?, dir: java.io.File, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var links by remember { mutableStateOf(Carnet.links(context)) }
    var busy by remember { mutableStateOf<Carnet.Link?>(null) }
    var result by remember { mutableStateOf<Pair<Carnet.Link, Carnet.Result>?>(null) }
    var managing by remember { mutableStateOf(false) }
    if (links.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        links.forEach { l ->
            OutlinedButton(enabled = enabled && busy == null, onClick = {
                busy = l
                scope.launch {
                    val r = withContext(Dispatchers.IO) {
                        runCatching { build()?.let { Carnet.send(context, l, it, dir) } }.getOrElse { Carnet.Result.Refused(it.message ?: "erreur") }
                    }
                    busy = null
                    if (r != null) result = l to r
                }
            }, modifier = Modifier.fillMaxWidth()) {
                if (busy == l) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("  Envoi…") }
                else Text("Envoyer à ${l.person} · ${l.computer}")
            }
        }
        TextButton(onClick = { managing = true }) { Text("Ordinateurs Carnet reliés…", fontSize = 13.sp) }
    }
    result?.let { (l, r) ->
        AlertDialog(onDismissRequest = { result = null },
            title = { Text(when (r) { is Carnet.Result.Delivered -> "Envoyé"; is Carnet.Result.Refused -> "Refusé par l'ordinateur"; is Carnet.Result.File -> "Envoyer le fichier" }) },
            text = {
                Text(when (r) {
                    is Carnet.Result.Delivered -> "Reçu par « ${l.computer} » : ${r.message.ifBlank { "rangé dans le dossier de ${l.person}" }}."
                    is Carnet.Result.Refused -> "${r.message}. " + v("Sur l'ordinateur, page « Relier son téléphone » de ${l.person}, scannez de nouveau le QR code.", "Sur l'ordinateur, page « Relier son téléphone » de ${l.person}, scanne de nouveau le QR code.")
                    is Carnet.Result.File -> "« ${l.computer} » n'est pas joignable sur ce Wi-Fi (ordinateur éteint, Carnet fermé, ou autre réseau). " +
                        v("Envoyez-lui ce fichier chiffré par mail ou messagerie : seul Carnet sur cet ordinateur peut l'ouvrir, il le rangera tout seul.", "Envoie-lui ce fichier chiffré par mail ou messagerie : seul Carnet sur cet ordinateur peut l'ouvrir, il le rangera tout seul.")
                }, fontSize = 15.sp)
            },
            confirmButton = {
                if (r is Carnet.Result.File) TextButton(onClick = {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", r.file)
                    val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri)
                        .putExtra(Intent.EXTRA_SUBJECT, "Envoi chiffré pour Carnet (${l.person})")
                        .putExtra(Intent.EXTRA_TEXT, "Envoi chiffré de ${AppInfo.NAME} pour ${l.person}, à ouvrir avec Carnet.")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "Envoyer le fichier chiffré")) }
                    result = null
                }) { Text("Envoyer le fichier") }
                else TextButton(onClick = { result = null }) { Text("OK") }
            },
            dismissButton = { if (r is Carnet.Result.File) TextButton(onClick = { result = null }) { Text("Annuler") } })
    }
    if (managing) {
        AlertDialog(onDismissRequest = { managing = false }, title = { Text("Ordinateurs Carnet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(v("Pour en ajouter un : scannez avec l'appareil photo le QR code affiché par Carnet sur l'ordinateur.", "Pour en ajouter un : scanne avec l'appareil photo le QR code affiché par Carnet sur l'ordinateur."),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    links.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(l.person, fontWeight = FontWeight.SemiBold)
                                Text(l.computer, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { Carnet.remove(context, l); links = Carnet.links(context); if (links.isEmpty()) managing = false }) { Text("Délier") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { managing = false }) { Text("Fermer") } })
    }
}
