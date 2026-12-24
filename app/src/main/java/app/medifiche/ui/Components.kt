package app.medifiche.ui

import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Fmt
import app.medifiche.data.Person
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@Composable
fun MvCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(color ?: c.card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp),
            color = Palette.colors.textSecondary, modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
fun ScreenTitle(text: String, sub: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.headlineSmall, color = c.text)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        trailing?.invoke()
    }
}

/** Ligne cliquable avec une icône, un titre et un sous-titre. */
@Composable
fun RowItem(
    title: String, sub: String? = null, icon: ImageVector? = null, iconTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val c = Palette.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(CircleShape).background((iconTint ?: c.accent).copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = iconTint ?: c.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing()
        else if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textSecondary)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = Palette.colors
    Row(
        modifier.clip(RoundedCornerShape(50))
            .background(if (selected) c.accent else c.field)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = if (selected) c.onAccent else c.text, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) c.onAccent else c.text, maxLines = 2)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Choix multiple dans une liste de suggestions (et ce que l'on a tapé soi-même). */
@Composable
fun MultiChips(options: List<String>, selected: MutableList<String>, allowCustom: Boolean = true, customLabel: String = "Autre…") {
    var adding by remember { mutableStateOf(false) }
    ChipFlow {
        (selected.filter { it !in options } + options).forEach { o ->
            Chip(o, o in selected, { if (o in selected) selected.remove(o) else selected.add(o) })
        }
        if (allowCustom) Chip(customLabel, false, { adding = true }, icon = Icons.Default.Add)
    }
    if (adding) TextPrompt(customLabel.removeSuffix("…"), "") { v -> adding = false; v?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it !in selected) selected.add(it) } }
}

/** Rangée de personnes : choisir pour qui on regarde ou on note. */
@Composable
fun PersonChips(persons: List<Person>, selected: Long, onSelect: (Long) -> Unit) {
    if (persons.size < 2) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        persons.forEach { p -> Chip(p.name, p.id == selected, { onSelect(p.id) }) }
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    placeholder: String? = null, number: Boolean = false, phone: Boolean = false, email: Boolean = false,
    singleLine: Boolean = true, minLines: Int = 1, suffix: String? = null, supporting: String? = null, error: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Palette.colors
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = c.textSecondary) } },
        modifier = modifier.fillMaxWidth(), singleLine = singleLine, minLines = minLines,
        suffix = suffix?.let { { Text(it, color = c.textSecondary) } },
        supportingText = supporting?.let { { Text(it) } }, isError = error,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(
            keyboardType = when { number -> KeyboardType.Decimal; phone -> KeyboardType.Phone; email -> KeyboardType.Email; else -> KeyboardType.Text },
            capitalization = if (number || phone || email) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
        ),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accent, unfocusedBorderColor = c.separator, focusedLabelColor = c.accent, cursorColor = c.accent,
        ),
    )
}

@Composable
fun SwitchRow(title: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = c.accent, checkedThumbColor = c.onAccent))
    }
}

/** Un double appui ne compte que pour un (pas deux enregistrements, pas deux PDF). */
@Composable
private fun once(onClick: () -> Unit): () -> Unit {
    val last = remember { longArrayOf(0L) }
    return {
        val t = android.os.SystemClock.uptimeMillis()
        if (t - last[0] > 400) { last[0] = t; onClick() }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val c = Palette.colors
    Button(
        once(onClick), modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color? = null) {
    val c = Palette.colors
    OutlinedButton(
        once(onClick), modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color ?: c.text),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Une tuile : icône, libellé, action. */
class Tile(val text: String, val icon: ImageVector, val tint: Color?, val onClick: () -> Unit)

class TileScope {
    val tiles = ArrayList<Tile>()
    fun tile(text: String, icon: ImageVector, tint: Color? = null, onClick: () -> Unit) { tiles.add(Tile(text, icon, tint, onClick)) }
}

/** Rangée de tuiles de même hauteur ; en gros texte, deux par ligne pour que les mots restent lisibles. */
@Composable
fun TileRow(content: TileScope.() -> Unit) {
    val tiles = TileScope().apply(content).tiles
    val per = when { androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f -> 2; tiles.size > 4 -> 3; else -> tiles.size.coerceAtLeast(1) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(per).forEach { line ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { t -> ActionTile(t.text, t.icon, Modifier.weight(1f).fillMaxHeight(), t.tint, t.onClick) }
            }
        }
    }
}

@Composable
private fun ActionTile(text: String, icon: ImageVector, modifier: Modifier, tint: Color?, onClick: () -> Unit) {
    val c = Palette.colors
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(c.card).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background((tint ?: c.accent).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint ?: c.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(8.dp))
        FitLabel(text, MaterialTheme.typography.labelMedium, c.text, androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Page de saisie : le contenu défile, le bouton d'enregistrement reste toujours visible en bas (au-dessus du clavier). */
@Composable
fun FormPage(action: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.separator))
        Column(Modifier.fillMaxWidth().background(c.background).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = action)
    }
}

/** Partie facultative d'un écran, repliée tant qu'on n'en a pas besoin. */
@Composable
fun FoldCard(title: String, sub: String, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    var open by rememberSaveable { mutableStateOf(startOpen) }
    MvCard {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Replier" else "Déplier") { open = !open },
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = c.accent, modifier = Modifier.padding(start = 8.dp))
        }
        if (open) { Spacer(Modifier.height(12.dp)); content() }
    }
}

/** Lien d'action dans une carte, aligné sur le texte. */
@Composable
fun LinkButton(text: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val c = Palette.colors
    TextButton(onClick, contentPadding = PaddingValues(end = 12.dp)) {
        if (icon != null) { Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = c.accent)
    }
}

/** Champ de date (ouvre un calendrier). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: LocalDate?, onChange: (LocalDate?) -> Unit, modifier: Modifier = Modifier, clearable: Boolean = false, placeholder: String = "Choisir") {
    var open by remember { mutableStateOf(false) }
    PickerBox(label, value?.let { Fmt.date(it) } ?: placeholder, value != null, modifier, onClear = if (clearable && value != null) ({ onChange(null) }) else null) { open = true }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (value ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ open = false }) { Text("Annuler") } },
        ) { DatePicker(state) }
    }
}

/** Champ d'heure (ouvre une horloge). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String, value: LocalTime, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    PickerBox(label, Fmt.time(value), true, modifier) { open = true }
    if (open) {
        val state = rememberTimePickerState(value.hour, value.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ onChange(LocalTime.of(state.hour, state.minute)); open = false }) { Text("OK") } },
            dismissButton = { TextButton({ open = false }) { Text("Annuler") } },
            text = { TimePicker(state) },
        )
    }
}

@Composable
private fun PickerBox(label: String, text: String, set: Boolean, modifier: Modifier, onClear: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Palette.colors
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, c.separator, RoundedCornerShape(14.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (set) c.text else c.textSecondary, maxLines = 1)
        }
        if (onClear != null) Icon(Icons.Default.Close, "Effacer", tint = c.textSecondary, modifier = Modifier.size(20.dp).clickable(onClick = onClear))
    }
}

/** Boîte de dialogue « Êtes-vous sûr ? ». */
@Composable
fun Confirm(title: String, text: String, confirm: String, danger: Boolean = true, onResult: (Boolean) -> Unit) {
    val c = Palette.colors
    AlertDialog(
        onDismissRequest = { onResult(false) },
        title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ onResult(true) }) { Text(confirm, color = if (danger) c.bad else c.accent, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton({ onResult(false) }) { Text("Annuler") } },
    )
}

/** Petite saisie de texte dans une boîte de dialogue. */
@Composable
fun TextPrompt(title: String, initial: String, number: Boolean = false, hint: String? = null, onResult: (String?) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(title) },
        text = { Column { if (hint != null) { Text(hint, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.height(8.dp)) }; Field(v, { v = it }, title, number = number) } },
        confirmButton = { TextButton({ onResult(v) }) { Text("OK") } },
        dismissButton = { TextButton({ onResult(null) }) { Text("Annuler") } },
    )
}

@Composable
fun EmptyHint(title: String, text: String, icon: ImageVector? = null) {
    val c = Palette.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) { Icon(icon, null, tint = c.textSecondary, modifier = Modifier.size(40.dp)); Spacer(Modifier.height(10.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Pastille ronde avec l'initiale d'une personne. */
@Composable
fun Avatar(p: Person, size: Int = 40) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(personColor(p)), contentAlignment = Alignment.Center) {
        Text(p.initial, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size * 0.42f).sp)
    }
}

private val personColors = listOf(0xFF0F7F73, 0xFF6B5BE0, 0xFFD8343A, 0xFF1F6FC0, 0xFFB86E00, 0xFF248A3D, 0xFFAD3D8C, 0xFF4F6470)
fun personColor(p: Person) = Color(personColors[((if (p.color != 0) p.color else p.id.toInt()) and 0x7fffffff) % personColors.size])

/** Bouton rond « coché » pour une prise. */
@Composable
fun CheckCircle(checked: Boolean, color: Color, onClick: () -> Unit) {
    val c = Palette.colors
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (checked) color else Color.Transparent)
            .border(2.dp, if (checked) color else c.textSecondary, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (checked) Icon(Icons.Default.Check, "Pris", tint = Color.White, modifier = Modifier.size(22.dp)) }
}

val ScreenPadding = PaddingValues(horizontal = 16.dp)

/**
 * Libellé court qui rapetisse au lieu de couper un mot (« Sympto-me ») : sur une ligne s'il n'a qu'un mot,
 * sur deux au plus sinon. Gros texte, écran étroit, pliant fermé.
 */
@Composable
fun FitLabel(text: String, style: androidx.compose.ui.text.TextStyle, color: androidx.compose.ui.graphics.Color,
             textAlign: androidx.compose.ui.text.style.TextAlign? = null, modifier: Modifier = Modifier) {
    val oneWord = !text.trim().contains(' ')
    androidx.compose.foundation.text.BasicText(text, modifier, maxLines = if (oneWord) 1 else 2, softWrap = !oneWord,
        style = style.copy(color = color, textAlign = textAlign ?: style.textAlign),
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = androidx.compose.ui.unit.TextUnit(8f, androidx.compose.ui.unit.TextUnitType.Sp),
            maxFontSize = style.fontSize, stepSize = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Sp)))
}
