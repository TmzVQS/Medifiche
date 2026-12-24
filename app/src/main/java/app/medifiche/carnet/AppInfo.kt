package app.medifiche.carnet

import androidx.compose.runtime.Composable
import app.medifiche.data.ConsultSummary
import app.medifiche.data.EntryKind
import app.medifiche.data.Measure
import app.medifiche.labs.LabCompare
import app.medifiche.ui.MedificheTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Ce qui est propre à Médifiche dans l'envoi à Carnet (le reste est commun aux trois applis). */
object AppInfo {
    const val NAME = "Médifiche"
    const val TU = false
    const val WHERE = "Médecin › Fiche 7 jours ou 30 jours"

    /** Courbes envoyées avec la fiche : mesures (moyenne du jour) et symptômes (intensité la plus forte du jour). */
    fun series(s: ConsultSummary, zone: ZoneId = ZoneId.systemDefault()): List<Carnet.Serie> {
        fun day(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val out = mutableListOf<Carnet.Serie>()
        val measures = s.entries.filter { it.kind == EntryKind.MEASURE }
        for (m in Measure.entries) {
            val list = measures.filter { it.name == m.key && it.value != null }
            if (list.isEmpty()) continue
            val byDay = list.groupBy { day(it.time) }
            val trend = if (m == Measure.WEIGHT || m == Measure.BP || m == Measure.GLUCOSE || m == Measure.TEMP) "courbe" else "barres"
            if (m.twoValues) {
                out += Carnet.Serie("${m.key}_haute", "${m.label} (haute)", m.unit, 0, "courbe", null, byDay.mapValues { (_, l) -> l.map { it.value!! }.average() })
                out += Carnet.Serie("${m.key}_basse", "${m.label} (basse)", m.unit, 0, "courbe", null,
                    byDay.mapValues { (_, l) -> l.mapNotNull { it.value2 }.average() }.filterValues { !it.isNaN() })
            } else {
                out += Carnet.Serie(m.key, m.label, m.unit, m.decimals, trend, null, byDay.mapValues { (_, l) -> l.map { it.value!! }.average() })
            }
        }
        val symptoms = s.entries.filter { it.kind == EntryKind.SYMPTOM && it.intensity != null }
        for ((name, list) in symptoms.groupBy { it.name.trim() }.toList().sortedByDescending { it.second.size }) {
            out += Carnet.Serie("symptome_" + name.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), "_"), name, "/10", 0, "barres", null,
                list.groupBy { day(it.time) }.mapValues { (_, l) -> l.maxOf { it.intensity!! }.toDouble() })
        }
        // Prises de sang : seulement celles qui figurent dans la fiche (la dernière et celle à laquelle elle est comparée)
        val shown = if (s.showLab) listOfNotNull(s.lastLab, s.labBefore) else emptyList()
        for (code in shown.flatMap { l -> l.values.map { it.code } }.distinct()) {
            val h = LabCompare.history(shown, code)
            if (h.isEmpty()) continue
            val label = h.last().first.values.first { it.code == code }.label
            out += Carnet.Serie("analyse_" + code.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), "_"), label, h.last().second.unit, 2, "courbe", null, h.associate { (l, v) -> l.date to v.value })
        }
        return out
    }
}

@Composable
fun CarnetTheme(content: @Composable () -> Unit) = MedificheTheme(content = content)
