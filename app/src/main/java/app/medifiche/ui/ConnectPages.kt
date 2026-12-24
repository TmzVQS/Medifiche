package app.medifiche.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.medifiche.data.Fmt
import app.medifiche.reminders.Moments
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime

/** Prévenir un proche par SMS quand une prise importante n'est pas notée. */
@Composable
fun CarePage() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val p = app.prefs
    var on by remember { mutableStateOf(p.careOn) }
    var name by remember { mutableStateOf(p.careName) }
    var phone by remember { mutableStateOf(p.carePhone) }
    var minutes by remember { mutableStateOf(p.careDelay) }
    var drug by remember { mutableStateOf(p.careDrug) }
    var confirmTest by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(p.careLast) }
    LaunchedEffect(Unit) { while (true) { last = p.careLast; delay(1500) } }
    val data by load { Triple(db.persons(), db.treatments(withArchived = false).filter { !it.asNeeded && it.end?.isBefore(java.time.LocalDate.now()) != true }, db.important()) }
    // Après chaque changement, seules les prises à venir comptent : pas de SMS pour une prise déjà passée
    fun touched() { p.careSince = System.currentTimeMillis(); app.repo.changed() }
    fun enable(v: Boolean) { on = v; p.careOn = v; touched() }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) enable(true) else if ((context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.SEND_SMS) == false) openAppSettings(context)
    }
    if (!Moments.canSms(context)) { MvCard { Text("Cet appareil ne peut pas envoyer de SMS.", color = c.text) }; return }
    MvCard {
        Text("Si une prise importante n'est pas notée à temps, Médifiche envoie un SMS à la personne de votre choix. Le SMS part de ce téléphone, avec votre forfait.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Field(name, { name = it; p.careName = it.trim() }, "Qui prévenir ?", placeholder = "Ma fille")
        Spacer(Modifier.height(8.dp))
        Field(phone, { phone = it; p.carePhone = it.trim(); if (on) enable(false) }, "Son numéro", phone = true)
        Spacer(Modifier.height(8.dp))
        val valid = phone.count { it.isDigit() } >= 8
        SwitchRow("Prévenir par SMS", if (!valid) "Indiquez d'abord un numéro" else null, on) { v ->
            if (!v) enable(false) else if (!valid) nav.toast = "Indiquez d'abord un numéro" else if (Moments.smsAllowed(context)) enable(true) else perm.launch(Manifest.permission.SEND_SMS)
        }
        if (on && !Moments.smsAllowed(context)) Text("L'autorisation d'envoyer des SMS a été retirée : rien ne partira.", color = c.bad)
        if (last.isNotEmpty()) Text(last, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        if (valid && Moments.smsAllowed(context)) TextButton({ confirmTest = true }) { Text("Envoyer un SMS d'essai", color = c.accent) }
    }
    MvCard {
        Text("Combien de temps attendre ?", style = MaterialTheme.typography.titleMedium, color = c.text)
        Spacer(Modifier.height(6.dp))
        ChipFlow { listOf(30 to "30 min", 60 to "1 h", 120 to "2 h", 180 to "3 h").forEach { (m, l) -> Chip(l, minutes == m, { minutes = m; p.careDelay = m; touched() }) } }
        SwitchRow("Citer le médicament dans le SMS", "Un SMS n'est pas chiffré : sans cela, seule l'heure est indiquée", drug) { drug = it; p.careDrug = it }
        Text("Exemple : « " + Moments.smsText(data?.first?.firstOrNull()?.name ?: "Camille", LocalTime.of(8, 0), if (drug) data?.second?.firstOrNull()?.name ?: "Lévothyrox" else null) + " »", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
    MvCard {
        Text("Prises importantes", style = MaterialTheme.typography.titleMedium, color = c.text)
        val (persons, list, important) = data ?: return@MvCard
        if (list.isEmpty()) Text("Aucun traitement régulier en cours.", color = c.textSecondary)
        list.forEach { t -> SwitchRow(t.name + if (persons.size > 1) " · ${persons.firstOrNull { it.id == t.personId }?.name.orEmpty()}" else "", t.scheduleText(), t.id in important) { v -> p.careSince = System.currentTimeMillis(); app.repo.write { setImportant(t.id, v) } } }
    }
    Text("Un SMS peut ne pas partir (pas de réseau, téléphone éteint, batterie vide). Ce n'est pas un service de téléassistance : ne comptez pas dessus pour une urgence.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
    if (confirmTest) Confirm("Envoyer un SMS d'essai ?", "À $phone${if (name.isNotBlank()) " ($name)" else ""}, au tarif de votre forfait.", "Envoyer", danger = false) { ok ->
        confirmTest = false
        if (ok) Moments.send(context, phone, "Médifiche : ceci est un essai. Vous recevrez un message comme celui-ci si une prise importante n'est pas notée.")
    }
}

@Composable
fun HealthPage() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val scope = rememberCoroutineScope()
    val p = app.prefs
    var on by remember { mutableStateOf(p.healthOn) }
    var person by remember { mutableStateOf(p.healthPerson) }
    var granted by remember { mutableStateOf<Set<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val persons by load { db.persons() }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(tick) { granted = app.health.granted() }
    fun run() { scope.launch { busy = true; val n = runCatching { app.health.run() }.getOrNull(); busy = false; nav.toast = when (n) { null -> "Rien n'a pu être lu"; 0 -> "Rien de nouveau"; 1 -> "1 mesure ajoutée au journal"; else -> "$n mesures ajoutées au journal" } } }
    fun enable() { if (repoPerson(app, person) == null) { person = app.repo.current()?.id ?: 0L; p.healthPerson = person }; on = true; p.healthOn = true; run() }
    val ask = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { got -> tick++; if (got.isNotEmpty()) enable() else nav.toast = "Aucune autorisation donnée" }
    MvCard {
        Text("Reprendre vos mesures", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Health Connect est l'espace d'Android où les applis de montre, de balance ou de tensiomètre rangent leurs mesures. Médifiche peut y lire la tension, le poids, le sommeil, le pouls au repos et la température. Elle n'y écrit rien.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        if (!app.health.available) { Text("Health Connect n'est pas disponible sur ce téléphone.", color = c.text); return@MvCard }
        SwitchRow("Importer dans le journal", "À l'ouverture de Médifiche", on) { v ->
            if (!v) { on = false; p.healthOn = false } else if (granted.isNullOrEmpty()) ask.launch(app.health.permissions) else enable()
        }
        if (on && granted?.isEmpty() == true) Text("Les autorisations ont été retirées : rien n'est lu.", color = c.bad)
        persons?.let { ps -> if (ps.size > 1) { Text("Ces mesures sont celles de", style = MaterialTheme.typography.labelLarge, color = c.textSecondary); PersonChips(ps, person) { person = it; p.healthPerson = it } } }
        if (on) { SecondaryButton(if (busy) "Lecture…" else "Importer maintenant", { if (!busy) run() }); granted?.let { g -> if (g.size < app.health.permissions.size) TextButton({ ask.launch(app.health.permissions) }) { Text("Autoriser d'autres mesures", color = c.accent) } } }
    }
    Text("Une ligne importée puis effacée du journal ne revient pas. Les mesures déjà notées à la main ne sont pas doublées.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
}

private fun repoPerson(app: app.medifiche.MedificheApp, id: Long) = app.repo.person(id)
