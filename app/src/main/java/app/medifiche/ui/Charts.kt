package app.medifiche.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.data.Change
import app.medifiche.data.ChangeKind
import app.medifiche.data.Fmt
import app.medifiche.labs.num
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Un point d'une courbe ; [out] : hors des valeurs de référence du jour. */
data class ChartPoint(val day: LocalDate, val value: Double, val out: Boolean = false)

/**
 * Courbe dans le temps. Bande verte : valeurs de référence ; traits verticaux : changements de traitement ([marks]).
 * [second] : deuxième série (tension basse).
 */
@Composable
fun TimeChart(points: List<ChartPoint>, label: String, unit: String, low: Double? = null, high: Double? = null,
              second: List<ChartPoint> = emptyList(), marks: List<LocalDate> = emptyList(), height: Int = 180) {
    if (points.isEmpty()) return
    val c = Palette.colors
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 10.sp, color = c.textSecondary)
    val sorted = remember(points) { points.sortedBy { it.day } }
    val sorted2 = remember(second) { second.sortedBy { it.day } }
    val desc = "Courbe $label : de ${num(sorted.first().value)} le ${Fmt.date(sorted.first().day)} à ${num(sorted.last().value)} $unit le ${Fmt.date(sorted.last().day)}"
    Canvas(Modifier.fillMaxWidth().height(height.dp).semantics { contentDescription = desc }) {
        val values = (sorted + sorted2).map { it.value }
        var min = values.min(); var max = values.max()
        // Les valeurs de référence restent visibles quand elles ne sont pas démesurées par rapport aux résultats
        val span0 = (max - min).coerceAtLeast(max * 0.05).coerceAtLeast(1e-6)
        low?.let { if (min - it < span0 * 6) min = minOf(min, it) }
        high?.let { if (it - max < span0 * 6) max = maxOf(max, it) }
        val span = (max - min).coerceAtLeast(max * 0.05).coerceAtLeast(1e-6)
        min -= span * 0.12; max += span * 0.12
        if (values.min() >= 0) min = min.coerceAtLeast(0.0)
        val left = 40.dp.toPx(); val right = 10.dp.toPx(); val top = 8.dp.toPx(); val bottom = 20.dp.toPx()
        val w = size.width - left - right; val h = size.height - top - bottom
        val d0 = sorted.first().day; val d1 = sorted.last().day
        val days = ChronoUnit.DAYS.between(d0, d1).coerceAtLeast(1)
        fun x(d: LocalDate) = if (d0 == d1) left + w / 2 else left + w * ChronoUnit.DAYS.between(d0, d) / days.toFloat()
        fun y(v: Double) = (top + h * (1 - (v - min) / (max - min))).toFloat().coerceIn(top, top + h)
        if (low != null || high != null) {
            val yt = high?.let { y(it) } ?: top; val yb = low?.let { y(it) } ?: (top + h)
            if (yb > yt) drawRoundRect(c.good.copy(alpha = 0.14f), Offset(left, yt), Size(w, yb - yt), CornerRadius(4.dp.toPx()))
        }
        // Graduations rondes : 10, 12, 14… plutôt que 10,62
        val raw = (max - min) / 3
        val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
        val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw * 0.999 }
        var tick = Math.ceil(min / step) * step
        while (tick <= max) {
            drawLine(c.separator, Offset(left, y(tick)), Offset(left + w, y(tick)), 1.dp.toPx())
            val t = measurer.measure(num(tick), style)
            drawText(t, topLeft = Offset((left - t.size.width - 6.dp.toPx()).coerceAtLeast(0f), (y(tick) - t.size.height / 2).coerceIn(0f, size.height - t.size.height)))
            tick += step
        }
        for (m in marks) if (!m.isBefore(d0) && !m.isAfter(d1)) drawLine(c.accent, Offset(x(m), top), Offset(x(m), top + h), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f)))
        fun series(l: List<ChartPoint>, color: androidx.compose.ui.graphics.Color) {
            if (l.size > 1) drawPath(Path().apply { l.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.day), y(p.value)) else lineTo(x(p.day), y(p.value)) } }, color,
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // Beaucoup de points : seulement la ligne, et ceux qui sortent des valeurs
            for (p in l) if (l.size <= 60 || p.out) { drawCircle(c.card, 5.5.dp.toPx(), Offset(x(p.day), y(p.value))); drawCircle(if (p.out) c.warn else color, 4.dp.toPx(), Offset(x(p.day), y(p.value))) }
        }
        series(sorted2, c.textSecondary); series(sorted, c.accent)
        val a = measurer.measure(Fmt.date(d0), style); val b = measurer.measure(Fmt.date(d1), style)
        drawText(a, topLeft = Offset(left, size.height - a.size.height))
        if (d1 != d0) drawText(b, topLeft = Offset(size.width - b.size.width, size.height - b.size.height))
    }
    val legend = buildList {
        if (low != null || high != null) add("bande verte : valeurs de référence")
        if (marks.any { !it.isBefore(sorted.first().day) && !it.isAfter(sorted.last().day) }) add("trait : changement de traitement")
        if (second.isNotEmpty()) add("gris : tension basse")
    }
    if (legend.isNotEmpty()) Row(Modifier.padding(top = 4.dp)) { Text(legend.joinToString(" · ").replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall, color = c.textSecondary) }
}

/** Dates à marquer sur une courbe : débuts, doses changées, arrêts et reprises. */
fun marksOf(changes: List<Change>): List<LocalDate> = changes.filter { it.kind != ChangeKind.FEEDBACK }.map { it.date }.distinct()
