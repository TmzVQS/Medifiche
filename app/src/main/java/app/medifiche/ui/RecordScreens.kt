package app.medifiche.ui

import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Documents
import app.medifiche.data.Fmt
import app.medifiche.data.Person
import app.medifiche.data.Suggestions
import app.medifiche.data.Vaccine
import app.medifiche.reminders.EmergencyCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun RecordScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) {
        val me = repo.current() ?: return@load null
        Triple(db.persons(), me, db.vaccines(me.id))
    }
    val (persons, me, vaccines) = data ?: return

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Dossier", "Fiche santé de la famille") }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
                TextButton({ nav.push(Route.PersonEdit(PersonDraft(Person(name = "")))) }) {
                    Icon(Icons.Default.PersonAdd, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text("Ajouter", color = c.accent)
                }
            }
        }
        item {
            MvCard(onClick = { nav.push(Route.PersonEdit(PersonDraft(me))) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(me, 52)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(me.name, style = MaterialTheme.typography.titleLarge, color = c.text)
                        Text(listOfNotNull(
                            me.birth?.let { "${me.age} ans" }, when (me.sex) { "F" -> "femme"; "H" -> "homme"; else -> null },
                            me.bloodGroup.ifBlank { null }?.let { "groupe $it" }, me.weightKg?.let { "${Fmt.num(it, 1)} kg" },
                        ).joinToString(" · ").ifEmpty { "Touchez pour compléter la fiche" }, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    }
                    Icon(Icons.Default.Edit, "Modifier", tint = c.textSecondary)
                }
            }
        }
        item {
            MvCard(color = if (me.allergyList.isNotEmpty()) c.bad.copy(alpha = 0.10f) else null, onClick = { nav.push(Route.PersonEdit(PersonDraft(me))) }) {
                Text("Allergies et intolérances", style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(me.allergyList.joinToString(", ").ifEmpty { "Aucune notée (touchez pour en ajouter)" },
                    color = if (me.allergyList.isNotEmpty()) c.bad else c.textSecondary, fontWeight = if (me.allergyList.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        item {
            MvCard(onClick = { nav.push(Route.PersonEdit(PersonDraft(me))) }) {
                Text("Antécédents et maladies", style = MaterialTheme.typography.titleMedium, color = c.text)
                if (me.conditionList.isEmpty()) Text("Rien de noté : maladies chroniques, opérations, hospitalisations…", color = c.textSecondary)
                me.conditionList.forEach { Text("• $it", color = c.text) }
            }
        }
        item {
            MvCard {
                Text("Médecin traitant", style = MaterialTheme.typography.titleMedium, color = c.text)
                if (me.doctorName.isBlank() && me.doctorPhone.isBlank()) {
                    Text("Non renseigné.", color = c.textSecondary)
                    TextButton({ nav.push(Route.PersonEdit(PersonDraft(me))) }) { Text("Ajouter", color = c.accent) }
                } else {
                    Text(me.doctorName, color = c.text)
                    Row {
                        if (me.doctorPhone.isNotBlank()) TextButton({ dial(context, me.doctorPhone) }) { Icon(Icons.Default.Call, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text(me.doctorPhone, color = c.accent) }
                        if (me.doctorEmail.isNotBlank()) IconButton({ share(context, null, "text/plain", "", null, me.doctorEmail) }) { Icon(Icons.Default.Email, "E-mail", tint = c.accent) }
                    }
                }
            }
        }
        item { SectionTitle("Vaccins") }
        item {
            MvCard {
                val latest = vaccines.sortedByDescending { it.date }.distinctBy { it.name.lowercase() }
                if (latest.isEmpty()) Text("Aucun vaccin noté. Recopiez le carnet de santé ou de vaccination une fois : il sera toujours sur vous.", color = c.textSecondary)
                latest.take(5).forEach { v -> VaccineRow(v) }
                Row {
                    TextButton({ nav.push(Route.VaccineEdit(VaccineDraft(Vaccine(personId = me.id, name = "", date = LocalDate.now())))) }) {
                        Icon(Icons.Default.Add, null, tint = c.accent); Spacer(Modifier.width(6.dp)); Text("Ajouter", color = c.accent)
                    }
                    if (vaccines.isNotEmpty()) TextButton({ nav.push(Route.Vaccines) }) { Text("Tout voir (${vaccines.size})", color = c.accent) }
                }
            }
        }
        item { SectionTitle("Outils") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Analyses de sang", Icons.Default.Bloodtype, Modifier.weight(1f)) { nav.push(Route.Labs) }
                ActionTile("Prévention", Icons.Default.EventAvailable, Modifier.weight(1f)) { nav.push(Route.PreventionView) }
                ActionTile("Ordonnances", Icons.Default.Description, Modifier.weight(1f)) { nav.push(Route.Documents) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Fiche d'urgence", Icons.Default.WarningAmber, Modifier.weight(1f), tint = c.bad) { nav.push(Route.Emergency) }
                ActionTile("Dossier en PDF", Icons.Default.PictureAsPdf, Modifier.weight(1f)) {
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { runCatching { app.pdf.record(me, app.db.treatments(me.id), app.db.vaccines(me.id), app.db.labs(me.id)) } }
                        f.onSuccess { openPdf(context, it) }.onFailure { nav.toast = "PDF impossible : ${it.message}" }
                    }
                }
                ActionTile("Armoire à pharmacie", Icons.Default.Inventory2, Modifier.weight(1f)) { nav.push(Route.Pharmacy) }
            }
        }
        if (me.notes.isNotBlank()) item { MvCard { Text("Notes", style = MaterialTheme.typography.titleMedium, color = c.text); Text(me.notes, color = c.text) } }
    }
}

@Composable
private fun VaccineRow(v: Vaccine) {
    val c = Palette.colors
    val nav = LocalNav.current
    val due = v.nextDue
    RowItem(v.name, "Le ${Fmt.date(v.date)}" + (due?.let { " · rappel ${if (it.isBefore(LocalDate.now())) "en retard (${Fmt.date(it)})" else "le ${Fmt.date(it)}"}" } ?: ""),
        Icons.Default.Vaccines, iconTint = if (due != null && due.isBefore(LocalDate.now())) c.warn else null,
        onClick = { nav.push(Route.VaccineEdit(VaccineDraft(v))) })
}

@Composable
fun VaccinesScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val personId by app.prefs.person.collectAsState()
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, db.vaccines(me.id)) }
    val (persons, me, list) = data ?: return
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PersonChips(persons, me.id) { app.prefs.setPerson(it) } }
        item { PrimaryButton("Ajouter un vaccin", { nav.push(Route.VaccineEdit(VaccineDraft(Vaccine(personId = me.id, name = "", date = LocalDate.now())))) }, icon = Icons.Default.Add) }
        if (list.isEmpty()) item { EmptyHint("Aucun vaccin", "Les dates et numéros de lot sont dans le carnet de santé.", Icons.Default.Vaccines) }
        else item { MvCard { list.forEach { VaccineRow(it) } } }
    }
}

@Composable
fun VaccineEditScreen(d: VaccineDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Field(d.name, { d.name = it }, "Vaccin")
            Spacer(Modifier.height(8.dp))
            ChipFlow { Suggestions.vaccines.forEach { v -> Chip(v, d.name == v, { d.name = v }) } }
        }
        MvCard {
            DateField("Date de l'injection", d.date, { it?.let { v -> d.date = v } }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Field(d.lot, { d.lot = it }, "Numéro de lot (facultatif)")
            Spacer(Modifier.height(8.dp))
            DateField("Prochain rappel", d.nextDue, { d.nextDue = it }, Modifier.fillMaxWidth(), clearable = true, placeholder = "Aucun")
            Spacer(Modifier.height(6.dp))
            ChipFlow {
                listOf(1 to "Dans 1 an", 5 to "5 ans", 10 to "10 ans", 20 to "20 ans").forEach { (y, l) ->
                    Chip(l, d.nextDue == d.date.plusYears(y.toLong()), { d.nextDue = d.date.plusYears(y.toLong()) })
                }
            }
            Text("Le calendrier des rappels est indiqué par votre médecin ou pharmacien (par exemple DTP : 25, 45, 65 ans puis tous les 10 ans).",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(8.dp))
            Field(d.notes, { d.notes = it }, "Notes (lieu, réaction…)", singleLine = false)
        }
        PrimaryButton("Enregistrer", {
            if (d.name.isBlank()) { nav.toast = "Indiquez le nom du vaccin"; return@PrimaryButton }
            app.repo.write { save(d.build()) }; nav.pop()
        })
        if (d.id != 0L) SecondaryButton("Supprimer", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
    }
    if (confirmDelete) Confirm("Supprimer ce vaccin ?", "", "Supprimer") { ok -> confirmDelete = false; if (ok) { app.repo.write { deleteVaccine(d.id) }; nav.pop() } }
}

// ====================================================================== Fiche santé

@Composable
fun PersonEditScreen(d: PersonDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var confirmDelete by remember { mutableStateOf(false) }
    var newAllergy by remember { mutableStateOf("") }
    var newCond by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Text("Identité", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(6.dp))
            Field(d.name, { d.name = it }, "Prénom (et nom)", error = error && d.name.isBlank())
            Spacer(Modifier.height(8.dp))
            DateField("Date de naissance", d.birth, { d.birth = it }, Modifier.fillMaxWidth(), clearable = true)
            Spacer(Modifier.height(8.dp))
            ChipFlow { listOf("F" to "Femme", "H" to "Homme").forEach { (k, l) -> Chip(l, d.sex == k, { d.sex = if (d.sex == k) "" else k }) } }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(d.weight, { d.weight = it }, "Poids", number = true, suffix = "kg", modifier = Modifier.weight(1f))
                Field(d.height, { d.height = it }, "Taille", number = true, suffix = "cm", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text("Groupe sanguin", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            Spacer(Modifier.height(4.dp))
            ChipFlow { Suggestions.bloodGroups.forEach { g -> Chip(g, d.blood == g, { d.blood = if (d.blood == g) "" else g }) } }
        }
        MvCard {
            Text("Allergies et intolérances", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Médicaments (pénicilline…), aliments, latex, piqûres… C'est l'information la plus importante en urgence.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            EditableList(d.allergies, newAllergy, { newAllergy = it }, "Ajouter une allergie",
                listOf("Pénicilline", "Aspirine", "Ibuprofène (AINS)", "Arachide", "Latex", "Pollen", "Iode", "Lactose", "Gluten"))
        }
        MvCard {
            Text("Antécédents et maladies", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Maladies chroniques, opérations, hospitalisations, avec l'année si possible.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            EditableList(d.conditions, newCond, { newCond = it }, "Ajouter",
                listOf("Asthme", "Diabète", "Hypertension", "Migraine", "Appendicectomie", "Hypothyroïdie", "Eczéma"))
        }
        MvCard {
            Text("Contacts", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(6.dp))
            Field(d.doctorName, { d.doctorName = it }, "Médecin traitant")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(d.doctorPhone, { d.doctorPhone = it }, "Téléphone", phone = true, modifier = Modifier.weight(1f))
                Field(d.doctorEmail, { d.doctorEmail = it }, "E-mail", email = true, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Field(d.emergencyName, { d.emergencyName = it }, "Personne à prévenir en cas d'urgence")
            Spacer(Modifier.height(6.dp))
            Field(d.emergencyPhone, { d.emergencyPhone = it }, "Son téléphone", phone = true)
        }
        MvCard {
            Text("Autres informations", style = MaterialTheme.typography.titleMedium, color = c.text)
            Spacer(Modifier.height(6.dp))
            Text("Don d'organes", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
            ChipFlow { listOf(0 to "Non précisé", 1 to "Oui", 2 to "Non").forEach { (k, l) -> Chip(l, d.organDonor == k, { d.organDonor = k }) } }
            Spacer(Modifier.height(8.dp))
            Field(d.ssn, { d.ssn = it }, "Numéro de sécurité sociale (facultatif)", number = true, supporting = "Seulement dans le dossier PDF, jamais sur la fiche d'urgence.")
            Spacer(Modifier.height(6.dp))
            Field(d.notes, { d.notes = it }, "Notes", singleLine = false, minLines = 2)
        }
        PrimaryButton(if (d.id == 0L) "Ajouter" else "Enregistrer", {
            if (newAllergy.isNotBlank()) { d.allergies.add(newAllergy.trim()); newAllergy = "" }
            if (newCond.isNotBlank()) { d.conditions.add(newCond.trim()); newCond = "" }
            if (d.name.isBlank()) { error = true; return@PrimaryButton }
            val id = app.repo.write { save(d.build()) }
            if (d.id == 0L) app.prefs.setPerson(id)
            nav.toast = "Fiche enregistrée"
            nav.pop()
        })
        if (d.id != 0L) SecondaryButton("Supprimer ${d.name.ifBlank { "cette personne" }}", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
    }
    if (confirmDelete) Confirm("Supprimer ${d.name} ?", "Sa fiche, ses traitements, son journal, ses prises de sang, ses vaccins, ses photos d'ordonnances et ses rendez-vous seront effacés de ce téléphone.", "Supprimer") { ok ->
        confirmDelete = false
        if (ok) {
            if (app.db.persons().size <= 1) { nav.toast = "Il faut garder au moins une personne"; return@Confirm }
            app.repo.write { deletePerson(d.id) }
            if (app.prefs.healthPerson == d.id) app.prefs.healthOn = false
            Documents.prune(app, app.db, now = true)
            app.prefs.setPerson(app.db.persons().first().id)
            nav.pop()
        }
    }
}

@Composable
private fun EditableList(list: MutableList<String>, text: String, onText: (String) -> Unit, label: String, suggestions: List<String>) {
    val c = Palette.colors
    list.forEachIndexed { i, a ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("• $a", color = c.text, modifier = Modifier.weight(1f))
            IconButton({ list.removeAt(i) }) { Icon(Icons.Default.Close, "Retirer", tint = c.textSecondary) }
        }
    }
    Spacer(Modifier.height(6.dp))
    Field(text, onText, label, trailing = {
        IconButton({ if (text.isNotBlank()) { list.add(text.trim()); onText("") } }) { Icon(Icons.Default.Add, "Ajouter", tint = c.accent) }
    })
    Spacer(Modifier.height(6.dp))
    ChipFlow { suggestions.filter { it !in list }.forEach { s -> Chip(s, false, { list.add(s) }) } }
}

// ====================================================================== Fiche d'urgence

@Composable
fun EmergencyScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val c = Palette.colors
    val context = LocalContext.current
    val personId by app.prefs.person.collectAsState()
    var onLock by remember { mutableStateOf(app.prefs.emergencyOnLock) }
    val data by load(personId) {
        val me = repo.current() ?: return@load null
        val ts = db.treatments(me.id, withArchived = false)
        Triple(db.persons(), me, EmergencyCard.lines(me, ts) to EmergencyCard.qr(EmergencyCard.text(me, ts)))
    }
    val (persons, me, card) = data ?: return
    val (lines, qr) = card
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonChips(persons, me.id) { app.prefs.setPerson(it) }
        EmergencyCardView(lines)
        MvCard {
            Text("QR code", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Les secours (ou n'importe qui) peuvent le lire avec l'appareil photo d'un téléphone, sans connexion ni appli.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Spacer(Modifier.height(10.dp))
            Image(qr.asImageBitmap(), "QR code de la fiche d'urgence", Modifier.fillMaxWidth().padding(horizontal = 40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White))
        }
        MvCard {
            SwitchRow("Sur l'écran verrouillé", "Une notification discrète, lisible sans déverrouiller le téléphone", onLock) {
                onLock = it; app.prefs.emergencyOnLock = it
                if (it) { app.prefs.emergencyPerson = me.id; EmergencyCard.show(context) } else EmergencyCard.hide(context)
            }
            if (onLock && persons.size > 1) Text("Fiche affichée : ${persons.firstOrNull { it.id == app.prefs.emergencyPerson }?.name ?: me.name}. " +
                "Choisissez une autre personne ci-dessus puis réactivez l'option pour changer.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Text("Sur GrapheneOS et Android, vous pouvez aussi remplir « Informations d'urgence » dans Paramètres › Sécurité et urgences.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
        }
        SecondaryButton("Partager la fiche (texte)", { share(context, null, "text/plain", EmergencyCard.text(me, app.db.treatments(me.id, false))) })
    }
}

@Composable
fun EmergencyCardView(lines: List<Pair<String, String>>, big: Boolean = false) {
    val c = Palette.colors
    MvCard(color = c.bad.copy(alpha = 0.10f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WarningAmber, null, tint = c.bad)
            Spacer(Modifier.width(8.dp))
            Text("URGENCE MÉDICALE", fontWeight = FontWeight.Bold, color = c.bad, fontSize = if (big) 22.sp else 16.sp)
        }
        Spacer(Modifier.height(8.dp))
        lines.forEach { (k, v) ->
            Text(k, fontSize = if (big) 15.sp else 12.sp, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            Text(v, fontSize = if (big) 22.sp else 16.sp, color = c.text, fontWeight = if (k == "Allergies") FontWeight.Bold else FontWeight.Medium)
        }
    }
}

// ====================================================================== Premier lancement

@Composable
fun Onboarding(onDone: () -> Unit) {
    val app = LocalApp.current
    val c = Palette.colors
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(c.background).statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("Médifiche", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = c.accent)
        Text("Arriver chez le médecin avec tout ce qu'il faut savoir, en une page.", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(4.dp))
        listOf(
            Icons.Default.Medication to ("Pilulier" to "Rappels de prise, stock qui se termine, ordonnance à renouveler. Scannez la boîte : tout se remplit seul."),
            Icons.Default.Bloodtype to ("Analyses de sang" to "Un PDF, une photo ou tout un dossier : Médifiche lit, explique et compare d'une année à l'autre."),
            Icons.Default.Edit to ("Journal" to "Notez symptômes et mesures quand ils arrivent, en quelques touches."),
            Icons.Default.PictureAsPdf to ("Fiche pour le médecin" to "Un résumé clair à envoyer avant le rendez-vous ou à montrer pendant."),
            Icons.Default.WarningAmber to ("Dossier et urgence" to "Allergies, antécédents, vaccins de toute la famille, et une fiche d'urgence."),
            Icons.Default.Inventory2 to ("Armoire à pharmacie" to "Ce que vous avez à la maison et quand ça se périme."),
        ).forEach { (icon, tx) ->
            Row(verticalAlignment = Alignment.Top) {
                Icon(icon, null, tint = c.accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(tx.first, style = MaterialTheme.typography.titleMedium, color = c.text)
                    Text(tx.second, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("Tout reste sur ce téléphone : pas de compte, pas de cloud, rien n'est envoyé sans que vous le demandiez.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Field(name, { name = it }, "Votre prénom", placeholder = "Pour personnaliser vos fiches")
        PrimaryButton("Commencer", {
            val id = app.repo.write { save(Person(name = name.trim().ifEmpty { "Moi" })) }
            app.prefs.setPerson(id)
            app.prefs.onboarded = true
            onDone()
        })
        Text("Vous pourrez compléter votre fiche santé et ajouter vos proches dans l'onglet Dossier.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        // Rien sous la barre de navigation du téléphone
        androidx.compose.foundation.layout.Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}
