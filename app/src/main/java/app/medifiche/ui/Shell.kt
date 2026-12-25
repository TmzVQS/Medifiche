package app.medifiche.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Today
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* La barre d'onglets flottante (téléphone), la colonne de gauche (grand écran), et le verre dépoli qui va avec. */

private val canBlur = android.os.Build.VERSION.SDK_INT >= 31

/** Ce qui se voit à travers le verre. */
fun Modifier.glassSource(layer: GraphicsLayer): Modifier = if (!canBlur) this else drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** Verre dépoli : le contenu derrière, flouté (Android 12 et plus), sous un voile de la couleur des cartes. */
@Composable
fun Modifier.glass(source: GraphicsLayer, shape: Shape): Modifier {
    val dark = Palette.colors.isDark
    val veil = if (dark) Color(0xFF28282B) else Color.White
    val blur = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Zero) }
    return shadow(14.dp, shape, ambientColor = Color.Black.copy(.35f), spotColor = Color.Black.copy(.35f)).clip(shape)
        .onGloballyPositioned { at = it.positionInRoot() }
        .drawBehind {
            if (canBlur) {
                val r = 18.dp.toPx()
                blur.renderEffect = BlurEffect(r, r, TileMode.Clamp)
                blur.record { translate(-at.x, -at.y) { drawLayer(source) } }
                drawRect(if (dark) Color.Black else Color.White); drawLayer(blur)
            }
            drawRect(veil.copy(alpha = if (canBlur) .82f else .97f))
        }
        .border(.5.dp, if (dark) Color.White.copy(alpha = .14f) else Color.Black.copy(alpha = .06f), shape)
}

private val Tab.icon: ImageVector get() = when (this) {
    Tab.HOME -> Icons.Default.Today; Tab.MEDS -> Icons.Default.Medication; Tab.JOURNAL -> Icons.AutoMirrored.Filled.EventNote
    Tab.DOCTOR -> Icons.Default.MedicalServices; Tab.RECORD -> Icons.Default.Folder
}

/** Hauteur de la barre flottante. */
val TabBarHeight = 62.dp

/** Barre flottante : les cinq onglets dans une capsule. */
@Composable
fun FloatingTabs(current: Tab, source: GraphicsLayer, modifier: Modifier = Modifier, onTab: (Tab) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth().height(TabBarHeight).glass(source, RoundedCornerShape(50)).padding(4.dp)) {
        Tab.entries.forEach { t ->
            val on = t == current
            val src = remember { MutableInteractionSource() }
            val bg by animateColorAsState(if (on) Color(0xFF767680).copy(alpha = if (Palette.colors.isDark) .30f else .13f) else Color.Transparent, label = "onglet")
            val fg = if (on) c.primary else c.onSurface
            Column(Modifier.weight(1f).fillMaxHeight().press(src).clip(RoundedCornerShape(50)).background(bg).selectable(on, src, null, role = Role.Tab) { onTab(t) }.padding(horizontal = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(t.icon, null, Modifier.size(24.dp), tint = fg)
                BasicText(t.label, Modifier.height(15.dp), maxLines = 1, softWrap = false, style = TextStyle(color = fg, fontWeight = FontWeight.SemiBold),
                    autoSize = TextAutoSize.StepBased(minFontSize = (7f / LocalDensity.current.fontScale.coerceAtLeast(1f)).sp, maxFontSize = 11.sp, stepSize = .5.sp))
            }
        }
    }
}

/** Grand écran (tablette, pliant ouvert) : les onglets dans une colonne à gauche. */
@Composable
fun SideTabs(current: Tab, onTab: (Tab) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxHeight().width(232.dp).background(c.surfaceContainerLow).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Médifiche", fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
        Tab.entries.forEach { t ->
            val on = t == current
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) c.surfaceContainerHigh else Color.Transparent)
                .selectable(on, role = Role.Tab) { onTab(t) }.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(t.icon, null, Modifier.size(23.dp), tint = c.primary); Spacer(Modifier.width(12.dp))
                Text(t.label, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/** Message court : une capsule posée au-dessus de la barre. */
@Composable
fun Messages(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    SnackbarHost(state, modifier) { data ->
        val v = data.visuals
        Row(Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp).shadow(12.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(if (Palette.colors.isDark) c.surfaceContainerHighest else Color.White)
            .heightIn(min = 52.dp).padding(start = 20.dp, end = if (v.actionLabel != null) 8.dp else 20.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(v.message, color = c.onSurface, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f, fill = false))
            v.actionLabel?.let { a ->
                Spacer(Modifier.width(12.dp))
                Box(Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { data.performAction() }.background(c.primary.copy(alpha = .12f)).heightIn(min = 40.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text(a, color = c.primary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
        }
    }
}
