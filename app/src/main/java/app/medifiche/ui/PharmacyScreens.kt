package app.medifiche.ui

import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.medifiche.data.Fmt
import app.medifiche.data.PharmacyItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private enum class PharmaFilter(val label: String) { ALL("Tout"), SOON("À vérifier"), BUY("À racheter") }

fun pharmacyFrom(pick: DrugPick) = PharmacyItem(
    name = pick.drug?.shortName ?: pick.name,
    cis = pick.drug?.cis.orEmpty(),
    cip13 = pick.drug?.cip13?.ifEmpty { null } ?: pick.code?.cip13.orEmpty(),
    lot = pick.code?.lot.orEmpty(),
    expiry = pick.code?.expiry,
)

@Composable
fun PharmacyScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    val items by load { db.pharmacy() }
    var filter by rememberSaveable { mutableStateOf(PharmaFilter.ALL) }
    val list = items ?: return
    val today = LocalDate.now()
    fun soon(p: PharmacyItem) = p.expiry != null && ChronoUnit.DAYS.between(today, p.expiry) <= 60
    val shown = when (filter) {
        PharmaFilter.ALL -> list
        PharmaFilter.SOON -> list.filter(::soon).sortedBy { it.expiry }
        PharmaFilter.BUY -> list.filter { it.toBuy || it.qty == 0 }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Les médicaments de la maison, pour toute la famille. Scannez chaque boîte : la date de péremption et le lot sont lus dans le code.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile("Scanner une boîte", Icons.Default.QrCodeScanner, Modifier.weight(1f)) {
                    nav.push(Route.Scan { code ->
                        val drug = app.bdpm.byBox(code)
                        nav.replace(Route.PharmacyEdit(PharmacyDraft(pharmacyFrom(DrugPick(drug, code, drug?.shortName.orEmpty())))))
                    })
                }
                ActionTile("Chercher par nom", Icons.Default.Search, Modifier.weight(1f)) {
                    nav.push(Route.FindDrug(PickFor.PHARMACY) { pick -> nav.replace(Route.PharmacyEdit(PharmacyDraft(pharmacyFrom(pick)))) })
                }
                ActionTile("Liste de courses", Icons.Default.ShoppingCart, Modifier.weight(1f)) {
                    val buy = list.filter { it.toBuy || it.qty == 0 }
                    if (buy.isEmpty()) nav.toast = "Rien à racheter"
                    else share(context, null, "text/plain", "À racheter en pharmacie :\n" + buy.joinToString("\n") { "- ${it.name}" })
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PharmaFilter.entries.forEach { f ->
                    val n = when (f) { PharmaFilter.ALL -> list.size; PharmaFilter.SOON -> list.count(::soon); PharmaFilter.BUY -> list.count { it.toBuy || it.qty == 0 } }
                    Chip("${f.label} ($n)", filter == f, { filter = f })
                }
            }
        }
        if (shown.isEmpty()) item { EmptyHint(if (list.isEmpty()) "Armoire vide" else "Rien ici", if (list.isEmpty()) "Ajoutez les boîtes que vous avez à la maison." else "", Icons.Default.Inventory2) }
        else item {
            MvCard {
                shown.forEach { p ->
                    val days = p.expiry?.let { ChronoUnit.DAYS.between(today, it) }
                    RowItem(
                        p.name,
                        listOfNotNull(
                            p.expiry?.let { e -> if (days!! < 0) "Périmé depuis le ${Fmt.date(e)}" else "Périme le ${Fmt.date(e)}" },
                            if (p.qty != 1) "${p.qty} boîtes" else null,
                            p.location.ifBlank { null },
                            if (p.toBuy) "à racheter" else null,
                        ).joinToString(" · "),
                        Icons.Default.Inventory2,
                        iconTint = when { days == null -> null; days < 0 -> c.bad; days <= 60 -> c.warn; else -> c.good },
                        onClick = { nav.push(Route.PharmacyEdit(PharmacyDraft(p))) },
                    )
                }
            }
        }
    }
}

@Composable
fun PharmacyEditScreen(d: PharmacyDraft, padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            Field(d.name, { d.name = it }, "Médicament", trailing = {
                IconButton({ nav.push(Route.FindDrug(PickFor.PHARMACY) { pick ->
                    nav.pop()
                    val p = pharmacyFrom(pick)
                    d.name = p.name; d.cis = p.cis; d.cip13 = p.cip13
                    if (p.lot.isNotEmpty()) d.lot = p.lot
                    if (p.expiry != null) d.expiry = p.expiry
                }) }) { Icon(Icons.Default.Search, "Chercher", tint = c.accent) }
            })
            if (d.cis.isNotEmpty()) androidx.compose.material3.TextButton({ nav.push(Route.DrugInfo(d.cis)) }) { Text("Voir la fiche du médicament", color = c.accent) }
        }
        MvCard {
            DateField("Date de péremption", d.expiry, { d.expiry = it }, Modifier.fillMaxWidth(), clearable = true)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(d.qty, { d.qty = it.filter(Char::isDigit) }, "Boîtes", number = true, modifier = Modifier.weight(1f))
                Field(d.lot, { d.lot = it }, "Lot", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            DateField("Ouvert le (collyres, sirops…)", d.opened, { d.opened = it }, Modifier.fillMaxWidth(), clearable = true, placeholder = "Pas ouvert")
            Spacer(Modifier.height(8.dp))
            Field(d.location, { d.location = it }, "Rangé où ?", placeholder = "Salle de bain, trousse de voyage…")
            Spacer(Modifier.height(6.dp))
            Field(d.notes, { d.notes = it }, "Notes", singleLine = false)
            SwitchRow("À racheter", "Ajouté à la liste de courses", d.toBuy) { d.toBuy = it }
        }
        PrimaryButton("Enregistrer", {
            if (d.name.isBlank()) { nav.toast = "Indiquez le nom du médicament"; return@PrimaryButton }
            app.repo.write { save(d.build()) }
            nav.toast = "Rangé dans l'armoire"
            nav.pop()
        })
        if (d.id != 0L) SecondaryButton("Retirer de l'armoire", { confirmDelete = true }, icon = Icons.Default.Delete, color = c.bad)
        Text("Les médicaments périmés ou inutilisés se rapportent en pharmacie (Cyclamed), pas à la poubelle.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary, modifier = Modifier.padding(4.dp))
    }
    if (confirmDelete) Confirm("Retirer ${d.name} ?", "", "Retirer") { ok -> confirmDelete = false; if (ok) { app.repo.write { deleteItem(d.id) }; nav.pop() } }
}
