package app.medifiche.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.medifiche.data.Document
import app.medifiche.data.Documents
import app.medifiche.data.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Ajouter une photo de document : [add] prend une photo, [pick] ouvre la galerie. */
@Composable
private fun rememberAddDocument(personId: Long, treatmentId: Long): Pair<() -> Unit, () -> Unit> {
    val app = LocalApp.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun import(uri: Uri) {
        scope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { Documents.import(context, uri) }.getOrNull() }
            if (name == null) { nav.toast = "Cette photo n'a pas pu être lue"; return@launch }
            val id = app.repo.write { save(Document(personId = personId, treatmentId = treatmentId, name = "Ordonnance", date = LocalDate.now(), file = name)) }
            nav.push(Route.DocumentView(id))
        }
    }
    val camera = rememberCamera { import(it) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) import(u) }
    return camera to { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Ordonnances liées à un traitement. */
@Composable
fun DocumentsCard(personId: Long, treatmentId: Long) {
    val nav = LocalNav.current
    val c = Palette.colors
    val docs by load(personId, treatmentId) { db.documents(personId).filter { it.treatmentId == treatmentId } }
    val (camera, gallery) = rememberAddDocument(personId, treatmentId)
    MvCard {
        Text("Ordonnance", style = MaterialTheme.typography.titleMedium, color = c.text)
        docs?.forEach { d -> RowItem(d.name, Fmt.date(d.date), Icons.Default.Description, onClick = { nav.push(Route.DocumentView(d.id)) }) }
        if (docs?.isEmpty() == true) Text("Photographiez-la : elle sera toujours sur vous.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        ChipFlow { Chip("Photographier", false, camera, icon = Icons.Default.PhotoCamera); Chip("Galerie", false, gallery, icon = Icons.Default.PhotoLibrary) }
    }
}

@Composable
fun DocumentsScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, db.documents(me.id)) to db.treatments(me.id).associate { it.id to it.name } }
    val (d, names) = data ?: return
    val (persons, me, docs) = d
    val (camera, gallery) = rememberAddDocument(me.id, 0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonChips(persons, me.id) { app.prefs.setPerson(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionTile("Photographier", Icons.Default.PhotoCamera, Modifier.weight(1f)) { camera() }
            ActionTile("Galerie", Icons.Default.PhotoLibrary, Modifier.weight(1f)) { gallery() }
        }
        MvCard {
            if (docs.isEmpty()) EmptyHint("Aucune photo", "Ordonnances, comptes rendus, carte de groupe sanguin…", Icons.Default.Description)
            docs.forEach { x -> RowItem(x.name, listOfNotNull(Fmt.date(x.date), names[x.treatmentId], x.note.ifBlank { null }).joinToString(" · "), Icons.Default.Description, onClick = { nav.push(Route.DocumentView(x.id)) }) }
        }
        Text("Les photos restent dans l'espace privé de Médifiche (pas dans la galerie) et sont comprises dans la sauvegarde chiffrée. La position GPS est retirée.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
fun DocumentScreen(id: Long, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val doc by load(id) { db.documents().firstOrNull { it.id == id } }
    val d = doc ?: return
    val image by produceState<ImageBitmap?>(null, d.file) { value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(Documents.file(context, d.file).path)?.asImageBitmap() }.getOrNull() } }
    var name by remember(d.id) { mutableStateOf(d.name) }
    var note by remember(d.id) { mutableStateOf(d.note) }
    var date by remember(d.id) { mutableStateOf(d.date) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        image?.let { img ->
            var zoom by remember { mutableFloatStateOf(1f) }
            var shift by remember { mutableStateOf(Offset.Zero) }
            // Hors zoom, le doigt fait défiler l'écran ; zoomé, il déplace la photo
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).pointerInput(zoom > 1f) {
                if (zoom > 1f) detectTransformGestures { _, pan, z, _ ->
                    zoom = (zoom * z).coerceIn(1f, 6f)
                    val mx = size.width * (zoom - 1) / 2; val my = size.height * (zoom - 1) / 2
                    shift = if (zoom == 1f) Offset.Zero else Offset((shift.x + pan.x * zoom).coerceIn(-mx, mx), (shift.y + pan.y * zoom).coerceIn(-my, my))
                }
            }) { Image(img, d.name, Modifier.fillMaxWidth().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }, contentScale = ContentScale.FillWidth) }
            ChipFlow { listOf(1f to "Entière", 2f to "Agrandir", 4f to "Agrandir plus").forEach { (z, l) -> Chip(l, zoom == z, { zoom = z; shift = Offset.Zero }) } }
        }
        MvCard {
            Field(name, { name = it }, "Nom")
            Spacer(Modifier.height(8.dp))
            DateField("Date", date, { it?.let { v -> date = v } }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Field(note, { note = it }, "Notes", singleLine = false)
        }
        PrimaryButton("Enregistrer", { app.repo.write { save(d.copy(name = name.trim().ifEmpty { "Document" }, note = note.trim(), date = date)) }; nav.toast = "Enregistré"; nav.pop() },)
        SecondaryButton("Envoyer", {
            // Copie temporaire effacée avec les autres : le dossier privé n'est jamais exposé
            val out = java.io.File(app.pdf.exportDir(), "document-${d.id}.jpg")
            runCatching { Documents.file(context, d.file).copyTo(out, overwrite = true); share(context, out, "image/jpeg") }.onFailure { nav.toast = "Photo introuvable" }
        }, icon = Icons.AutoMirrored.Filled.Send)
        SecondaryButton("Supprimer", { confirm = true }, icon = Icons.Default.Delete, color = c.bad)
    }
    if (confirm) Confirm("Supprimer cette photo ?", "", "Supprimer") { ok -> confirm = false; if (ok) { app.repo.write { deleteDocument(d.id) }; Documents.file(context, d.file).delete(); nav.pop() } }
}
