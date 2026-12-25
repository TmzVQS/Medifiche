package app.medifiche.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.medifiche.data.Fmt
import app.medifiche.data.Travel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs

@Composable
fun TravelScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = app.prefs
    val personId by p.person.collectAsState()
    fun saved(s: String) = runCatching { LocalDate.parse(s) }.getOrNull()
    var from by remember { mutableStateOf(saved(p.travelFrom)?.takeIf { saved(p.travelTo)?.isBefore(nav.today) == false } ?: nav.today.plusDays(7)) }
    var to by remember { mutableStateOf(saved(p.travelTo)?.takeIf { !it.isBefore(nav.today) } ?: nav.today.plusDays(14)) }
    var shift by remember { mutableStateOf(p.travelShift) }
    var checks by remember { mutableStateOf(p.travelChecks) }
    val data by load(personId) { val me = repo.current() ?: return@load null; Triple(db.persons(), me, db.treatments(me.id, withArchived = false)) }
    val (persons, me, list) = data ?: return
    fun dates(a: LocalDate, b: LocalDate) { from = a; to = maxOf(a, b); p.travelFrom = from.toString(); p.travelTo = to.toString() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PersonChips(persons, me.id) { p.setPerson(it) }
        MvCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Départ", from, { it?.let { v -> dates(v, to) } }, Modifier.weight(1f))
                DateField("Retour", to, { it?.let { v -> dates(minOf(from, v), v) } }, Modifier.weight(1f))
            }
        }
        val needs = remember(list, from, to) { Travel.needs(list, from, to, nav.today) }
        MvCard {
            Text("À emporter", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Pour tout le séjour, avec ${Travel.MARGIN} jours de réserve.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            if (needs.isEmpty()) Text("Aucun traitement régulier pendant ces dates.", color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            needs.forEach { n ->
                Column(Modifier.padding(top = 8.dp)) {
                    Text("${n.treatment.name} : ${Fmt.units(n.units, n.treatment.unit)}", color = c.text)
                    Text(when {
                        n.missing == null -> "Stock non suivi : comptez ce qu'il vous reste."
                        n.missing == 0.0 -> "Vous en avez assez."
                        n.boxes != null -> "Il en manque ${Fmt.units(n.missing, n.treatment.unit)} : ${n.boxes} boîte${if (n.boxes > 1) "s" else ""} à prendre avant le départ."
                        else -> "Il en manque ${Fmt.units(n.missing, n.treatment.unit)}."
                    }, style = MaterialTheme.typography.bodySmall, color = if ((n.missing ?: 0.0) > 0) c.warn else c.textSecondary)
                    n.treatment.prescriptionEnd?.takeIf { it.isBefore(to) }?.let { Text("L'ordonnance se termine le ${Fmt.date(it)}, avant le retour.", style = MaterialTheme.typography.bodySmall, color = c.warn) }
                }
            }
            val need = list.filter { it.asNeeded && it.activeOn(nav.today) }
            if (need.isNotEmpty()) Text("Et si besoin : ${need.joinToString(", ") { it.name }}.", color = c.text, modifier = Modifier.padding(top = 8.dp))
        }
        MvCard {
            Text("Décalage horaire", style = MaterialTheme.typography.titleMedium, color = c.text)
            fun set(v: Int) { shift = v.coerceIn(-12 * 60, 14 * 60); p.travelShift = shift }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ set(shift - 30) }) { Icon(Icons.Default.Remove, "Moins", tint = c.accent) }
                Text(if (shift == 0) "Aucun" else (if (shift > 0) "+" else "−") + Fmt.duration(abs(shift)), style = MaterialTheme.typography.titleMedium, color = c.text)
                IconButton({ set(shift + 30) }) { Icon(Icons.Default.Add, "Plus", tint = c.accent) }
            }
            if (shift != 0) needs.forEach { n ->
                Text("${n.treatment.name} : " + n.treatment.doses.sortedBy { it.time }.joinToString(", ") { "${Fmt.time(it.time)} ici = ${Fmt.time(Travel.there(it.time, shift))} là-bas" }, color = c.text, style = MaterialTheme.typography.bodyMedium)
            }
            Text("Les rappels suivent l'heure du téléphone : une prise de 8h00 sonnera à 8h00 sur place. Pour un traitement où l'écart entre deux prises compte (contraception, anticoagulant, insuline, épilepsie…), demandez avant de partir comment décaler.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(top = 6.dp))
            if (shift != 0) { Spacer(Modifier.height(8.dp)); AskButton(me.id, "Je pars du ${Fmt.date(from)} au ${Fmt.date(to)} avec ${Fmt.duration(abs(shift))} de décalage : comment adapter l'heure de mes traitements ?") }
        }
        MvCard {
            Text("Avant de partir", style = MaterialTheme.typography.titleMedium, color = c.text)
            Travel.checklist.forEach { item ->
                fun toggle() { checks = if (item in checks) checks - item else checks + item; p.travelChecks = checks }
                Row(Modifier.fillMaxWidth().clickable { toggle() }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(item in checks, { toggle() }); Spacer(Modifier.width(6.dp)); Text(item, color = c.text, modifier = Modifier.weight(1f)) }
            }
            if (checks.isNotEmpty()) Chip("Tout décocher", false, { checks = emptySet(); p.travelChecks = checks })
        }
        PrimaryButton("Liste de mes traitements en PDF", {
            scope.launch { withContext(Dispatchers.IO) { runCatching { app.pdf.travel(me, needs, list.filter { it.asNeeded && it.activeOn(nav.today) }, from, to) } }.onSuccess { openPdf(context, it) }.onFailure { nav.toast = "PDF impossible : ${it.message}" } }
        }, icon = Icons.Default.PictureAsPdf)
        SecondaryButton("Conseils aux voyageurs (site officiel)", { openUrl(context, "https://www.diplomatie.gouv.fr/fr/conseils-aux-voyageurs/") }, icon = Icons.AutoMirrored.Filled.OpenInNew)
    }
}
