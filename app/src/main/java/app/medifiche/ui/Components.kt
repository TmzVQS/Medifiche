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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Fmt
import app.medifiche.data.Person
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** Carte arrondie, sans contour ; cliquable si [onClick]. */
@Composable
fun MvCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (c.isDark) c.card else Color.Transparent) // sur le noir, une teinte légère disparaîtrait
            .background(color ?: c.card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
    ) { CompositionLocalProvider(LocalInCard provides true, LocalInList provides false) { content() } }
}

/** Carte dont chaque ligne est séparée par un trait fin. Les lignes règlent elles-mêmes leur marge avec [rowPad]. */
@Composable
fun MvList(modifier: Modifier = Modifier, inset: Dp = 62.dp, content: @Composable () -> Unit) =
    Grouped(modifier.clip(RoundedCornerShape(22.dp)).background(Palette.colors.card), inset) {
        CompositionLocalProvider(LocalInCard provides true, LocalInList provides true) { content() }
    }

/** Marge d'une ligne : celle de la carte dans une [MvList], rien de plus dans une [MvCard] qui a déjà la sienne. */
@Composable
fun Modifier.rowPad(vertical: Dp = 10.dp): Modifier = padding(horizontal = if (LocalInList.current) 16.dp else 0.dp, vertical = vertical)

/** Titre de section. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = Palette.colors.text, modifier = Modifier.weight(1f).semantics { heading() })
        trailing?.invoke()
    }
}

/** Grand titre d'un onglet. [eyebrow] : petite ligne au-dessus (la date) ; [sub] : explication dessous ; [trailing] : boutons ronds. */
@Composable
fun ScreenTitle(text: String, sub: String? = null, eyebrow: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) Text(eyebrow.uppercase(java.util.Locale.FRENCH), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = c.textSecondary)
            Text(text, style = MaterialTheme.typography.displaySmall, color = c.text, modifier = Modifier.semantics { heading() })
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        if (trailing != null) CompositionLocalProvider(LocalInBar provides true) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { trailing() } }
    }
}

/** Liste d'un onglet : son grand titre, en tête, devient une petite barre quand on descend. */
@Composable
fun TitledList(title: String, padding: PaddingValues, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    val far by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 130 } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        MiniBar(title, far)
    }
}

/** Pastille : icône blanche sur un carré arrondi de couleur. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 34.dp) {
    // Teintes claires (thème sombre, intensités) : foncées pour que le dessin blanc reste lisible
    var base = mark(tint)
    while (base.luminance() > .30f) base = lerp(base, Color.Black, .12f)
    Box(Modifier.size(size).clip(RoundedCornerShape(26)).background(Brush.verticalGradient(listOf(lerp(base, Color.White, .14f), base))), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.6f))
    }
}

/** Ligne avec une pastille, un titre et un sous-titre. Aucun texte n'est coupé : doses et dates restent entières. */
@Composable
fun RowItem(
    title: String, sub: String? = null, icon: ImageVector? = null, iconTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val c = Palette.colors
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 54.dp).rowPad(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon, iconTint ?: c.accent); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (!sub.isNullOrBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        else if (onClick != null) { Spacer(Modifier.width(4.dp)); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline) }
    }
}

/** Capsule à toucher : pleine si elle est choisie, blanche sur le fond, grise dans une carte. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val c = Palette.colors
    val fg = if (selected) c.onAccent else c.text
    Row(
        modifier.clip(RoundedCornerShape(50))
            .background(if (selected) c.accent else if (LocalInCard.current) c.field else c.card)
            .selectable(selected, role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 15.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium), color = fg)
    }
}

/** Sélecteur à quelques choix courts : capsule grise, pastille qui glisse, texte qui rapetisse au lieu d'être coupé. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val c = Palette.colors
    val at by androidx.compose.animation.core.animateFloatAsState(options.indexOfFirst { it.first == selected }.coerceAtLeast(0).toFloat(),
        androidx.compose.animation.core.tween(280, easing = SoftCurve), label = "choix")
    val none = options.none { it.first == selected }
    Row(modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).clip(RoundedCornerShape(50))
        .background(if (c.isDark) c.field else MaterialTheme.colorScheme.surfaceVariant).padding(3.dp).drawBehind {
            // Rien de choisi encore : aucune case ne doit paraître cochée
            if (none) return@drawBehind
            val w = size.width / options.size
            val r = CornerRadius(size.height / 2)
            if (!c.isDark) drawRoundRect(Color.Black.copy(alpha = .07f), Offset(w * at, 1.5.dp.toPx()), Size(w, size.height), r)
            drawRoundRect(if (c.isDark) Color(0xFF636366) else Color.White, Offset(w * at, 0f), Size(w, size.height), r)
        }) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 42.dp).clip(RoundedCornerShape(50))
                .selectable(on, role = Role.Tab) { onSelect(value) }.padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.text.BasicText(label, maxLines = 1, softWrap = false,
                    style = androidx.compose.ui.text.TextStyle(color = c.text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center),
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 15.sp, stepSize = 0.5.sp))
            }
        }
    }
}

/** Curseur d'intensité de 0 à 10 : rail épais coloré, gros bouton blanc. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntensitySlider(value: Int, onChange: (Int) -> Unit) {
    val c = Palette.colors
    val col = intensityColor(value.coerceAtLeast(2))
    val state = remember { androidx.compose.material3.SliderState(value.toFloat(), steps = 9, trackRange = 0f..10f) }
    androidx.compose.runtime.LaunchedEffect(value) { state.value = value.toFloat() }
    Slider(state, { v: Float -> state.value = v; onChange(Math.round(v)) },
        thumb = { Box(Modifier.size(30.dp).shadow(4.dp, CircleShape).background(Color.White, CircleShape).border(3.dp, col, CircleShape)) },
        track = {
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(c.field)) {
                Box(Modifier.fillMaxWidth(value / 10f).height(10.dp).clip(CircleShape).background(col))
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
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
        suffix = suffix?.let { { Text(it, color = c.textSecondary, modifier = Modifier.padding(start = 6.dp)) } },
        supportingText = supporting?.let { { Text(it) } }, isError = error,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(
            keyboardType = when { number -> KeyboardType.Decimal; phone -> KeyboardType.Phone; email -> KeyboardType.Email; else -> KeyboardType.Text },
            capitalization = if (number || phone || email) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
        ),
    )
}

/** Réglage : nom, explication, interrupteur ; toute la ligne se touche. */
@Composable
fun SwitchRow(title: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Palette.colors
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 54.dp).rowPad(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, null)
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
    Button(once(onClick), modifier.fillMaxWidth().heightIn(min = 52.dp), enabled) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text)
    }
}

/** Bouton secondaire teinté ; [color] : rouge pour ce qui efface. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color? = null) {
    val tint = color ?: Palette.colors.accent
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(modifier.fillMaxWidth().press(src).clip(RoundedCornerShape(50)).background(tint.copy(alpha = .12f))
        .clickable(src, androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = once(onClick)).heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = tint); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = tint, textAlign = TextAlign.Center)
    }
}

/** Une tuile : icône, libellé, action. */
class Tile(val text: String, val icon: ImageVector, val tint: Color?, val onClick: () -> Unit)

class TileScope {
    val tiles = ArrayList<Tile>()
    fun tile(text: String, icon: ImageVector, tint: Color? = null, onClick: () -> Unit) { tiles.add(Tile(text, icon, tint, onClick)) }
}

/** Rangée de tuiles de même hauteur ; en gros texte, deux par ligne pour que les mots restent lisibles. [wide] : deux par ligne, avec une pastille. */
@Composable
fun TileRow(wide: Boolean = false, content: TileScope.() -> Unit) {
    val tiles = TileScope().apply(content).tiles
    val per = when { wide || androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f -> 2; tiles.size > 4 -> 3; else -> tiles.size.coerceAtLeast(1) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(per).forEach { line ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                line.forEach { t -> ActionTile(t, wide, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

@Composable
private fun ActionTile(t: Tile, wide: Boolean, modifier: Modifier) {
    val c = Palette.colors
    val box = modifier.clip(RoundedCornerShape(22.dp)).background(c.card).clickable(role = Role.Button, onClick = t.onClick)
    if (wide) Column(box.padding(14.dp)) {
        IconBadge(t.icon, t.tint ?: c.accent, 36.dp)
        Spacer(Modifier.height(10.dp))
        FitLabel(t.text, MaterialTheme.typography.labelLarge, c.text)
    } else Column(box.padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(t.icon, null, tint = t.tint ?: c.accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(8.dp))
        FitLabel(t.text, MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), t.tint ?: c.accent, TextAlign.Center)
    }
}

/** Page de saisie : le contenu défile, le bouton d'enregistrement reste toujours visible en bas (au-dessus du clavier). */
@Composable
fun FormPage(action: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        Column(Modifier.fillMaxWidth().background(c.background).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = action)
    }
}

/** Partie facultative d'un écran, repliée tant qu'on n'en a pas besoin. */
@Composable
fun FoldCard(title: String, sub: String, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Palette.colors
    var open by rememberSaveable { mutableStateOf(startOpen) }
    MvCard {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Replier" else "Déplier", role = Role.Button) { open = !open },
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(start = 8.dp))
        }
        if (open) { Spacer(Modifier.height(12.dp)); content() }
    }
}

/** Action dans une carte : petit bouton teinté. */
@Composable
fun LinkButton(text: String, icon: ImageVector? = null, onClick: () -> Unit) {
    TextButton(onClick, Modifier.padding(top = 6.dp)) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text)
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
            shape = RoundedCornerShape(30.dp), colors = DatePickerDefaults.colors(containerColor = Palette.colors.card),
        ) { DatePicker(state, colors = DatePickerDefaults.colors(containerColor = Palette.colors.card)) }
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
            onDismissRequest = { open = false }, title = { Text(label) },
            confirmButton = { TextButton({ onChange(LocalTime.of(state.hour, state.minute)); open = false }) { Text("OK") } },
            dismissButton = { TextButton({ open = false }) { Text("Annuler") } },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state) } },
        )
    }
}

/** Même allure que [Field] : nom au-dessus, valeur dans un champ arrondi. */
@Composable
private fun PickerBox(label: String, text: String, set: Boolean, modifier: Modifier, onClear: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Palette.colors
    Column(modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)) {
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = c.textSecondary, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (LocalInCard.current) c.field else c.card).clickable(onClick = onClick).heightIn(min = 48.dp)
            .padding(start = 16.dp, end = if (onClear != null) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (set) c.text else c.textSecondary, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
            if (onClear != null) IconButton(onClear) { Icon(Icons.Default.Close, "Effacer", tint = c.textSecondary, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Petite question « Êtes-vous sûr ? » au milieu de l'écran. */
@Composable
fun Confirm(title: String, text: String, confirm: String, danger: Boolean = true, onResult: (Boolean) -> Unit) = Ask(
    onDismissRequest = { onResult(false) },
    title = { Text(title) }, text = if (text.isBlank()) null else ({ Text(text) }),
    confirmButton = { TextButton({ onResult(true) }) { Text(confirm) } },
    dismissButton = { TextButton({ onResult(false) }) { Text("Annuler") } },
    danger = danger,
)

/** Petite saisie de texte dans une feuille. */
@Composable
fun TextPrompt(title: String, initial: String, number: Boolean = false, hint: String? = null, label: String = title, ok: String = "OK", onResult: (String?) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(title) },
        text = { Column { if (hint != null) { Text(hint, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(8.dp)) }; Field(v, { v = it }, label, number = number) } },
        confirmButton = { TextButton({ onResult(v) }) { Text(ok) } },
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
    // Taille liée au rond, pas au réglage de texte : l'initiale doit rester entière (elle dit de qui il s'agit)
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.42f).dp.toSp() }
    Box(Modifier.size(size.dp).clip(CircleShape).background(personColor(p)), contentAlignment = Alignment.Center) {
        Text(p.initial, color = Color.White, fontWeight = FontWeight.Bold, fontSize = px, lineHeight = px * 1.2f)
    }
}

private val personColors = listOf(0xFF0F7F73, 0xFF6B5BE0, 0xFFD8343A, 0xFF1F6FC0, 0xFFB86E00, 0xFF248A3D, 0xFFAD3D8C, 0xFF4F6470)
fun personColor(p: Person) = Color(personColors[((if (p.color != 0) p.color else p.id.toInt()) and 0x7fffffff) % personColors.size])

/** Bouton rond « coché » pour une prise (48 dp à toucher). */
@Composable
fun CheckCircle(checked: Boolean, color: Color, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(if (checked) color else Color.Transparent).border(2.dp, if (checked) color else MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center) { if (checked) Icon(Icons.Default.Check, null, tint = if (Palette.colors.isDark) Color.Black else Color.White, modifier = Modifier.size(22.dp)) }
    }
}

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
