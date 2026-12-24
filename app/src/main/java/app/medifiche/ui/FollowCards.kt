package app.medifiche.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.medifiche.data.Change
import app.medifiche.data.ChangeKind
import app.medifiche.data.Effect
import app.medifiche.data.Fmt
import app.medifiche.data.Generics
import app.medifiche.data.SafetyInfo
import app.medifiche.data.Shortage
import app.medifiche.data.Treatment

/** Portail officiel pour déclarer un effet indésirable. */
const val SIDE_EFFECT_URL = "https://signalement.social-sante.gouv.fr/"

/** Historique d'un traitement, ressenti, et comparaison avant / après. */
@Composable
fun FollowCards(t: Treatment) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val data by load(t) {
        val mine = db.changesOf(t.id)
        val all = db.changes(t.personId)
        val entries = db.entries(t.personId)
        Triple(mine, Effect.toAsk(mine, java.time.LocalDate.now()),
            mine.filter { it.kind != ChangeKind.FEEDBACK }.firstNotNullOfOrNull { Effect.compute(it, entries, all, java.time.LocalDate.now()) })
    }
    var asking by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Change?>(null) }
    var bother by remember { mutableStateOf<Change?>(null) }
    val (mine, ask, effect) = data ?: return

    // Rien à répondre le jour où l'on commence
    if (!t.archived && (ask != null || t.start.isBefore(nav.today))) MvCard(color = if (ask != null) c.accent.copy(alpha = 0.10f) else null) {
        Text("Comment ça va avec ce traitement ?", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(if (ask != null) "${if (ask.kind == ChangeKind.DOSE) "Dose changée" else "Commencé"} ${Fmt.ago(ask.date)} : votre réponse aidera votre médecin."
            else "Votre réponse est datée et ajoutée à la fiche pour le médecin.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        if (ask != null) PrimaryButton("Répondre", { asking = true }) else LinkButton("Répondre") { asking = true }
    }

    effect?.let { e ->
        MvCard {
            Text("Avant et après", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("${e.change.kind.label} le ${Fmt.date(e.change.date)} : ${e.days} jours avant, ${e.days} jours après, d'après votre journal.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            e.lines.take(6).forEach { l ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (l.way) { 1 -> Icons.Default.ArrowUpward; -1 -> Icons.Default.ArrowDownward; else -> Icons.Default.DragHandle },
                        when (l.way) { 1 -> "En hausse"; -1 -> "En baisse"; else -> "Sans vrai changement" },
                        // Une mesure en hausse n'est ni bonne ni mauvaise en soi : pas de couleur
                        tint = if (!l.symptom || l.way == 0) c.textSecondary else if (l.way < 0) c.good else c.warn, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(l.label, color = c.text, fontWeight = FontWeight.Medium)
                        Text("Avant : ${l.before}\nAprès : ${l.after}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    }
                }
            }
            if (e.others.isNotEmpty()) Text("Pendant cette période, d'autres traitements ont aussi changé : ${e.others.joinToString(", ")}.", style = MaterialTheme.typography.bodySmall, color = c.warn, modifier = Modifier.padding(top = 8.dp))
            Text("Ce rapprochement ne prouve pas que le traitement en est la cause. Ne changez rien sans avis.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 8.dp))
        }
    }

    if (mine.isNotEmpty()) MvCard {
        Text("Historique du traitement", style = MaterialTheme.typography.titleMedium, color = c.text)
        mine.take(20).forEach { ch ->
            Column(Modifier.fillMaxWidth().clickable { opened = ch }.padding(vertical = 6.dp)) {
                Text("${Fmt.date(ch.date)} · ${ch.kind.label}", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                if (ch.text.isNotBlank()) Text(ch.text, color = c.text, style = MaterialTheme.typography.bodyMedium)
                if (ch.note.isNotBlank()) Text(ch.note, color = c.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    if (asking) FeedbackDialog({ asking = false }) { feeling, note ->
        asking = false
        val ch = Change(personId = t.personId, treatmentId = t.id, name = t.name, date = nav.today, kind = ChangeKind.FEEDBACK, feeling = feeling, note = note)
        app.repo.write { save(ch) }
        if (note.isNotBlank() || feeling == 3) bother = ch else nav.toast = "Réponse enregistrée"
    }
    bother?.let { ch ->
        AlertDialog(onDismissRequest = { bother = null }, title = { Text("C'est noté") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("N'arrêtez pas un traitement seul : parlez-en à votre médecin ou à votre pharmacien. En cas de gêne pour respirer, de gonflement du visage ou de malaise, appelez le 15 ou le 112.")
                TextButton({ app.repo.ask(t.personId, "${t.name} : ${ch.note.ifBlank { "je me sens moins bien depuis que je le prends" }}. Que faire ?"); nav.toast = "Question ajoutée au prochain rendez-vous"; bother = null }) { Text("Ajouter à mes questions", color = c.accent) }
                TextButton({ openUrl(context, SIDE_EFFECT_URL); bother = null }) { Text("Signaler un effet indésirable (site officiel)", color = c.accent) }
            }
        }, confirmButton = { TextButton({ bother = null }) { Text("Fermer") } })
    }
    opened?.let { ch ->
        var note by remember(ch) { mutableStateOf(ch.note) }
        AlertDialog(onDismissRequest = { opened = null }, title = { Text("${ch.kind.label}, ${Fmt.date(ch.date)}") }, text = {
            Column { if (ch.text.isNotBlank()) Text(ch.text); Spacer(Modifier.height(8.dp)); Field(note, { note = it }, if (ch.kind == ChangeKind.FEEDBACK) "Effet gênant, remarque" else "Pourquoi ?", singleLine = false) }
        }, confirmButton = { TextButton({ app.repo.write { save(ch.copy(note = note.trim())) }; opened = null }) { Text("Enregistrer") } },
            dismissButton = { TextButton({ app.repo.write { deleteChange(ch.id) }; opened = null }) { Text("Effacer", color = c.bad) } })
    }
}

@Composable
private fun FeedbackDialog(onClose: () -> Unit, onSave: (Int, String) -> Unit) {
    var feeling by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Depuis ce traitement…") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ChipFlow { Change.FEELINGS.forEach { (k, l) -> Chip(l, feeling == k, { feeling = k }) } }
            Field(note, { note = it }, "Un effet gênant ? (facultatif)", placeholder = "Nausées le matin, bouche sèche…", singleLine = false)
        }
    }, confirmButton = { TextButton({ onSave(feeling, note.trim()) }, enabled = feeling != 0) { Text("Enregistrer") } }, dismissButton = { TextButton(onClose) { Text("Plus tard") } })
}

private data class Official(val shortage: Shortage?, val safety: List<SafetyInfo>, val generics: Generics?, val conditions: List<String>)

/** Ce que disent les fichiers officiels de l'ANSM sur un médicament. Rien n'est déduit de la situation de la personne. */
@Composable
fun OfficialCards(cis: String, cip13: String, name: String, personId: Long?, /** Boîte cherchée ou scannée : dire si elle correspond à un traitement en cours. */ compare: Boolean = false) {
    val c = Palette.colors
    val context = LocalContext.current
    val data by load(cis, cip13) {
        if (cis.isEmpty() || !bdpm.installed) null
        else Official(bdpm.shortage(cis, cip13), bdpm.safety(cis), bdpm.generics(cis), bdpm.conditions(cis)) to
            if (compare && personId != null) db.treatments(personId, withArchived = false).filter { it.activeOn(java.time.LocalDate.now()) && (it.cis == cis || bdpm.sameGroup(it.cis, cis)) } else emptyList()
    }
    val (o, same) = data ?: return
    var all by remember(cis) { mutableStateOf(false) }

    same.firstOrNull()?.let { t ->
        MvCard(color = c.accent.copy(alpha = 0.12f)) {
            Text(if (t.cis == cis) "C'est votre ${t.name}" else "Équivalent officiel de votre ${t.name}", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text(if (t.cis == cis) "Ce médicament est déjà dans vos traitements : ${t.scheduleText()}."
                else "Même groupe générique : même substance active et même dosage, la marque et la boîte changent. L'un remplace l'autre, ils ne s'ajoutent pas. En cas de doute, demandez à votre pharmacien.", style = MaterialTheme.typography.bodyMedium, color = c.text)
        }
    }
    o.shortage?.let { s ->
        MvCard(color = c.warn.copy(alpha = 0.13f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.WarningAmber, null, tint = c.warn); Spacer(Modifier.width(8.dp)); Text(s.label, style = MaterialTheme.typography.titleMedium, color = c.text) }
            Text(listOfNotNull(s.since?.let { "Depuis le ${Fmt.date(it)}" }, s.back?.let { "remise à disposition prévue le ${Fmt.date(it)}" }).joinToString(", ").ifEmpty { "Signalé par l'ANSM" } + ".", color = c.text)
            Text("Prévoyez votre renouvellement plus tôt et demandez à votre pharmacien ce qu'il a en stock.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            Row {
                if (s.url.isNotEmpty()) TextButton({ openUrl(context, s.url) }) { Text("Fiche de l'ANSM", color = c.accent) }
            }
            if (personId != null && !compare) AskButton(personId, "$name est signalé en « ${s.label.lowercase()} » : que faire si la pharmacie n'en a plus ?", "Ajouter à mes questions")
        }
    }
    if (o.safety.isNotEmpty()) MvCard {
        Text("Informations de sécurité", style = MaterialTheme.typography.titleMedium, color = c.text)
        o.safety.take(if (all) 20 else 2).forEach { i ->
            Row(Modifier.fillMaxWidth().clickable { openUrl(context, i.url) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(i.title, color = c.text, style = MaterialTheme.typography.bodyMedium); Text("Depuis le ${Fmt.date(i.start)}", color = c.textSecondary, style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.width(8.dp)); Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = c.accent, modifier = Modifier.size(18.dp))
            }
        }
        if (o.safety.size > 2) TextButton({ all = !all }) { Text(if (all) "Réduire" else "Voir les ${o.safety.size}", color = c.accent) }
    }
    val g = o.generics
    if (g != null && g.drugs.isNotEmpty() || o.conditions.isNotEmpty()) MvCard {
        Text("Selon l'ANSM", style = MaterialTheme.typography.titleMedium, color = c.text)
        if (o.conditions.isNotEmpty()) {
            Text("Conditions de prescription", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 4.dp))
            o.conditions.forEach { Text("• ${it.replaceFirstChar { x -> x.uppercase() }}", color = c.text, style = MaterialTheme.typography.bodyMedium) }
        }
        if (g != null && g.drugs.isNotEmpty()) {
            Text("Équivalents (même groupe générique)", style = MaterialTheme.typography.labelLarge, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            Text(g.drugs.map { it.shortName }.distinct().let { l -> l.take(4).joinToString(", ") + if (l.size > 4) "… (${l.size} en tout)" else "" }, color = c.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
