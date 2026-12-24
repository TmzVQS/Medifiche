package app.medifiche.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.medifiche.BuildConfig
import app.medifiche.data.ConsultSummary
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Fmt
import app.medifiche.data.Follow
import app.medifiche.data.Guide
import app.medifiche.data.GuideStats
import app.medifiche.data.Travel
import app.medifiche.labs.Lab
import app.medifiche.labs.LabCompare
import app.medifiche.labs.State
import app.medifiche.data.Person
import app.medifiche.data.Treatment
import app.medifiche.data.Vaccine
import app.medifiche.reminders.EmergencyCard
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Documents PDF (A4) : fiche de consultation et dossier médical complet. */
class Pdf(private val context: Context) {
    private val zone = ZoneId.systemDefault()

    fun exportDir() = File(context.cacheDir, "exports").apply {
        mkdirs()
        listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3_600_000) it.delete() }
    }

    private fun fileName(prefix: String, p: Person) =
        "$prefix-${p.name.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')}-${LocalDate.now()}.pdf"

    // ================================================================== Fiche de consultation

    fun consultation(s: ConsultSummary): File = write(fileName("Consultation", s.person), "fiche de consultation") { w ->
        val p = s.person
        w.header("Fiche de consultation", buildString {
            s.visit?.date?.let { append("Rendez-vous ${Fmt.dateTime(it)}") }
            s.visit?.doctor?.takeIf { it.isNotBlank() }?.let { append(if (isEmpty()) it else " · $it") }
            s.visit?.specialty?.takeIf { it.isNotBlank() }?.let { append(if (isEmpty()) it else " ($it)") }
            if (isEmpty()) append("Établie le ${Fmt.date(LocalDate.now())}")
        })
        w.identity(p)
        w.allergies(p)

        s.visit?.reason?.takeIf { it.isNotBlank() }?.let { w.section("Motif de la consultation", 30f); w.paragraph(it, Styles.bodyBig) }

        val h = s.highlights()
        w.section("En bref (du ${Fmt.date(s.from)} au ${Fmt.date(s.to)}, ${s.days} jours)", 30f)
        if (h.isEmpty()) w.paragraph("Rien de noté sur cette période.", Styles.muted)
        else h.forEach { w.bullet(it) }

        if (s.symptoms.isNotEmpty()) {
            w.section("Symptômes", 80f)
            val widths = floatArrayOf(120f, 38f, 34f, 50f, 34f, 54f, 185f)
            w.row(listOf("Symptôme", "Jours", "Fois", "Moyenne", "Max", "Évolution", "Zones et circonstances"), widths, header = true)
            s.symptoms.forEachIndexed { i, st ->
                val trend = st.trend?.let { t -> when { t >= 1 -> "en hausse"; t <= -1 -> "en baisse"; else -> "stable" } } ?: "–"
                w.row(listOf(st.name, "${st.days}", "${st.count}", st.avg?.let { Fmt.num(it, 1) + "/10" } ?: "–",
                    st.max?.let { "$it/10" } ?: "–", trend, (st.areas + st.triggers).joinToString(", ").ifEmpty { "–" }), widths, shaded = i % 2 == 1)
            }
            w.space(8f)
            w.heatmap(s)
        }

        if (s.measures.isNotEmpty()) {
            w.section("Mesures", 50f)
            val widths = floatArrayOf(110f, 110f, 70f, 70f, 85f, 70f)
            w.row(listOf("Mesure", "Dernière", "Min", "Max", "Moyenne", "Nombre"), widths, header = true)
            s.measures.forEachIndexed { i, m ->
                val d = m.measure.decimals
                w.row(listOf(m.measure.label, m.measure.format(m.last.value!!, m.last.value2), Fmt.num(m.min, d), Fmt.num(m.max, d),
                    Fmt.num(m.avg, d) + (m.avg2?.let { "/" + Fmt.num(it, 0) } ?: ""), "${m.count}"), widths, shaded = i % 2 == 1)
            }
        }

        val current = s.treatments.filter { !it.treatment.archived }
        if (current.isNotEmpty()) {
            w.section("Traitements en cours", 50f)
            val widths = floatArrayOf(150f, 175f, 60f, 130f)
            w.row(listOf("Médicament", "Posologie", "Depuis", "Sur la période"), widths, header = true)
            current.forEachIndexed { i, a ->
                val t = a.treatment
                val period = when {
                    t.asNeeded -> if (a.asNeededCount > 0) "pris ${a.asNeededCount} fois (${a.asNeededDays} j)" else "pas pris"
                    a.percent != null -> "${a.percent} % des prises" + if (a.missed > 0) ", ${a.missed} oubli${if (a.missed > 1) "s" else ""}" else ""
                    else -> "–"
                }
                w.row(listOf(t.name + if (t.substances.isNotBlank()) " – ${t.substances}" else "", t.scheduleText(), Fmt.monthYear(t.start), period),
                    widths, shaded = i % 2 == 1)
            }
        }

        if (s.recentChanges.isNotEmpty()) {
            w.section("Changements de traitement", 50f)
            val widths = floatArrayOf(66f, 120f, 84f, 245f)
            w.row(listOf("Date", "Médicament", "Quoi", "Détail"), widths, header = true)
            s.recentChanges.take(15).forEachIndexed { i, ch -> w.row(listOf(Fmt.date(ch.date), ch.name, ch.kind.label, listOf(ch.text, ch.note).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "–" }), widths, shaded = i % 2 == 1) }
        }

        if (s.showLab) s.lastLab?.let { l -> w.lab(l, s.labBefore) }

        if (p.conditionList.isNotEmpty()) { w.section("Antécédents", 30f); p.conditionList.forEach { w.bullet(it) } }

        val recentVacc = s.vaccines.sortedByDescending { it.date }.distinctBy { it.name.lowercase() }.take(6)
        if (recentVacc.isNotEmpty()) {
            w.section("Derniers vaccins", 30f)
            w.paragraph(recentVacc.joinToString(" · ") { "${it.name} (${Fmt.monthYear(it.date)})" }, Styles.body)
        }

        s.visit?.questionList?.takeIf { it.isNotEmpty() }?.let { q ->
            w.section("Mes questions", 30f)
            q.forEachIndexed { i, it -> w.bullet(it, "${i + 1}.") }
        }

        val log = s.entries.filter { it.kind != EntryKind.MEASURE || it.value != null }.take(MAX_LOG)
        if (log.isNotEmpty()) {
            w.section("Journal détaillé" + if (s.entries.size > MAX_LOG) " (les $MAX_LOG plus récents sur ${s.entries.size})" else "", 50f)
            val widths = floatArrayOf(92f, 112f, 78f, 233f)
            w.row(listOf("Quand", "Quoi", "Valeur", "Détails"), widths, header = true)
            log.forEachIndexed { i, e -> w.row(logRow(e), widths, shaded = i % 2 == 1) }
        }

        w.section("Notes du médecin", 90f)
        repeat(5) { w.line() }

        w.space(10f)
        w.paragraph("Document préparé par le patient avec Médifiche ${BuildConfig.VERSION_NAME}. Les informations ont été saisies par le patient " +
            "ou ses proches ; elles ne constituent pas un diagnostic.", Styles.small)
    }

    private fun logRow(e: Entry): List<String> {
        val t = Instant.ofEpochMilli(e.time).atZone(zone)
        val `when` = "${Fmt.dayShort(t.toLocalDate())} ${Fmt.time(t.toLocalTime())}"
        val value = when (e.kind) {
            EntryKind.SYMPTOM -> e.intensity?.let { "$it/10" } ?: ""
            EntryKind.MEASURE -> e.measure?.let { m -> e.value?.let { m.format(it, e.value2) } } ?: ""
            EntryKind.NOTE -> ""
        }
        val details = listOfNotNull(
            e.durationMin?.let { "durée ${Fmt.duration(it)}" }, e.areas.ifBlank { null }, e.triggers.ifBlank { null }, e.note.ifBlank { null },
        ).joinToString(" · ")
        return listOf(`when`, e.title, value, details)
    }

    // ================================================================== Suivi guidé et voyage

    fun guide(p: Person, g: Guide, all: List<Entry>, follows: List<Follow>, needed: List<Pair<String, LocalDate>> = emptyList()): File = write(fileName("Suivi-${g.key}", p), "suivi ${g.label.lowercase()}") { w ->
        w.header("Suivi : ${g.label.lowercase()}", "Établi le ${Fmt.date(LocalDate.now())}")
        w.identity(p)
        if (g == Guide.BP) for (f in follows.take(3)) {
            val r = GuideStats.bp(all, f.start)
            if (r.done == 0) continue
            w.section("Automesure du ${Fmt.date(f.start)} au ${Fmt.date(f.start.plusDays(2))}", 120f)
            val widths = floatArrayOf(95f, 210f, 210f)
            w.row(listOf("Jour", "Matin (haute/basse)", "Soir (haute/basse)"), widths, header = true)
            r.slots.groupBy { it.day }.toList().forEachIndexed { i, (d, s) ->
                fun t(ev: Boolean) = s.first { it.evening == ev }.readings.joinToString("     ") { "${Fmt.num(it.value!!, 0)}/${Fmt.num(it.value2!!, 0)}" }.ifEmpty { "–" }
                w.row(listOf(Fmt.dayShort(d), t(false), t(true)), widths, shaded = i % 2 == 1)
            }
            w.space(6f)
            w.paragraph("Moyenne des ${r.done} mesures : ${Fmt.num(r.sys!!, 0)}/${Fmt.num(r.dia!!, 0)} mmHg" + if (r.complete) "" else " (relevé incomplet, 18 mesures prévues)", Styles.bodyBig)
        }
        val now = java.time.YearMonth.now()
        w.section("Mois par mois", 60f)
        var any = false
        for (k in 0L..5L) {
            val ym = now.minusMonths(k)
            val rows = GuideStats.month(g, all, ym, needed = needed)
            if (rows.isEmpty()) continue
            any = true
            w.paragraph(Fmt.monthYear(ym.atDay(1)), Styles.bodyBold)
            rows.forEach { (a, b) -> w.keyValue(a, b, 230f) }
            w.space(6f)
        }
        if (!any) w.paragraph("Rien de noté ces six derniers mois.", Styles.muted)
        val log = GuideStats.mine(g, all).sortedByDescending { it.time }.take(MAX_LOG)
        if (log.isNotEmpty()) {
            w.section("Détail", 50f)
            val widths = floatArrayOf(92f, 112f, 78f, 233f)
            w.row(listOf("Quand", "Quoi", "Valeur", "Détails"), widths, header = true)
            log.forEachIndexed { i, e -> w.row(logRow(e), widths, shaded = i % 2 == 1) }
        }
        w.space(10f)
        w.paragraph("Document préparé par le patient avec Médifiche ${BuildConfig.VERSION_NAME} à partir de ses propres mesures ; il ne constitue pas un diagnostic.", Styles.small)
    }

    fun travel(p: Person, needs: List<Travel.Need>, asNeeded: List<Treatment>, from: LocalDate, to: LocalDate): File = write(fileName("Voyage", p), "liste de traitements") { w ->
        w.header("Traitements en voyage", "Du ${Fmt.date(from)} au ${Fmt.date(to)}")
        w.identity(p)
        w.allergies(p)
        w.section("Traitements", 50f)
        val widths = floatArrayOf(140f, 150f, 145f, 80f)
        w.row(listOf("Médicament", "Substance active (DCI)", "Posologie", "Quantité"), widths, header = true)
        (needs.map { it.treatment to Fmt.units(it.units, it.treatment.unit) } + asNeeded.map { it to "si besoin" }).forEachIndexed { i, (t, q) ->
            w.row(listOf(t.name, t.substances.ifBlank { "–" }, t.scheduleText(), q), widths, shaded = i % 2 == 1)
        }
        if (p.conditionList.isNotEmpty()) { w.section("Antécédents", 30f); p.conditionList.forEach { w.bullet(it) } }
        w.space(10f)
        w.paragraph("Liste établie par le patient avec Médifiche ${BuildConfig.VERSION_NAME}. Elle ne remplace pas l'ordonnance, à emporter avec les médicaments dans leur boîte d'origine.", Styles.small)
    }

    // ================================================================== Dossier complet

    fun record(p: Person, treatments: List<Treatment>, vaccines: List<Vaccine>, labs: List<Lab> = emptyList()): File = write(fileName("Dossier", p), "dossier médical") { w ->
        w.header("Dossier médical", "À jour le ${Fmt.date(LocalDate.now())}")
        w.identity(p)
        w.allergies(p)
        val contacts = buildList {
            if (p.doctorName.isNotBlank() || p.doctorPhone.isNotBlank() || p.doctorEmail.isNotBlank())
                add("Médecin traitant" to listOf(p.doctorName, p.doctorPhone, p.doctorEmail).filter { it.isNotBlank() }.joinToString(" · "))
            if (p.emergencyName.isNotBlank() || p.emergencyPhone.isNotBlank())
                add("Contact d'urgence" to listOf(p.emergencyName, p.emergencyPhone).filter { it.isNotBlank() }.joinToString(" · "))
            if (p.ssn.isNotBlank()) add("N° de sécurité sociale" to p.ssn)
            when (p.organDonor) { 1 -> add("Don d'organes" to "Oui"); 2 -> add("Don d'organes" to "Non") }
        }
        if (contacts.isNotEmpty()) { w.section("Contacts", 30f); contacts.forEach { (k, v) -> w.keyValue(k, v) } }
        if (p.conditionList.isNotEmpty()) { w.section("Antécédents et maladies", 30f); p.conditionList.forEach { w.bullet(it) } }
        val today = LocalDate.now()
        val (cur, past) = treatments.partition { !it.archived && (it.end == null || !it.end.isBefore(today)) }
        if (cur.isNotEmpty()) {
            w.section("Traitements en cours", 50f)
            val widths = floatArrayOf(175f, 190f, 60f, 90f)
            w.row(listOf("Médicament", "Posologie", "Depuis", "Prescrit par"), widths, header = true)
            cur.forEachIndexed { i, t ->
                w.row(listOf(t.name + if (t.substances.isNotBlank()) " – ${t.substances}" else "", t.scheduleText(), Fmt.monthYear(t.start),
                    t.prescriber.ifBlank { "–" }), widths, shaded = i % 2 == 1)
            }
        }
        if (past.isNotEmpty()) {
            w.section("Anciens traitements", 50f)
            val widths = floatArrayOf(220f, 145f, 150f)
            w.row(listOf("Médicament", "Période", "Pour"), widths, header = true)
            past.forEachIndexed { i, t ->
                w.row(listOf(t.name, "${Fmt.monthYear(t.start)} – ${t.end?.let { Fmt.monthYear(it) } ?: "?"}", t.reason.ifBlank { "–" }), widths, shaded = i % 2 == 1)
            }
        }
        val byDay = LabCompare.byDay(labs)
        byDay.firstOrNull()?.let { l -> w.lab(l, LabCompare.yearBefore(byDay, l) ?: LabCompare.previous(byDay, l)) }
        if (vaccines.isNotEmpty()) {
            w.section("Vaccinations", 50f)
            val widths = floatArrayOf(200f, 80f, 110f, 125f)
            w.row(listOf("Vaccin", "Date", "Lot", "Prochain rappel"), widths, header = true)
            vaccines.sortedByDescending { it.date }.forEachIndexed { i, v ->
                w.row(listOf(v.name, Fmt.date(v.date), v.lot.ifBlank { "–" }, v.nextDue?.let { Fmt.date(it) } ?: "–"), widths, shaded = i % 2 == 1)
            }
        }
        if (p.notes.isNotBlank()) { w.section("Notes", 30f); w.paragraph(p.notes, Styles.body) }

        // Carte d'urgence à découper (format carte bancaire) avec QR code
        w.section("Carte d'urgence à découper", 180f)
        w.emergencyCard(p, treatments)
    }

    // ================================================================== Écriture

    private fun write(name: String, footer: String, block: (Writer) -> Unit): File {
        val doc = PdfDocument()
        try {
            val w = Writer(doc, footer)
            block(w)
            w.finish()
            val file = File(exportDir(), name)
            file.outputStream().use { doc.writeTo(it) }
            return file
        } finally { doc.close() }
    }

    private inner class Writer(private val doc: PdfDocument, private val footer: String) {
        private var page: PdfDocument.Page? = null
        private var number = 0
        var y = M
        val canvas: Canvas get() = (page ?: newPage()).canvas

        private fun newPage(): PdfDocument.Page {
            page?.let { finishPage(it) }
            number++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), number).create())
            page = p
            y = M
            return p
        }

        private fun finishPage(p: PdfDocument.Page) {
            val c = p.canvas
            c.drawLine(M, H - 32f, W - M, H - 32f, Styles.grid)
            c.drawText("Médifiche · $footer", M, H - 20f, Styles.small)
            c.drawText("Page $number", W - M, H - 20f, Styles.smallRight)
            doc.finishPage(p)
        }

        fun ensure(h: Float) { if (page == null || y + h > BOTTOM) newPage() }
        fun space(h: Float) { y += h }

        fun header(title: String, sub: String) {
            ensure(70f)
            val c = canvas
            c.drawRect(M, y, W - M, y + 4f, Styles.fill(Styles.ACCENT))
            y += 28f
            c.drawText(title, M, y, Styles.title)
            y += 17f
            c.drawText(sub, M, y, Styles.subtitle)
            y += 18f
        }

        fun identity(p: Person) {
            val cells = buildList {
                add("Patient" to p.name)
                p.birth?.let { add("Naissance" to "${Fmt.date(it)} (${p.age} ans)") }
                when (p.sex) { "F" -> add("Sexe" to "Femme"); "H" -> add("Sexe" to "Homme") }
                if (p.bloodGroup.isNotBlank()) add("Groupe sanguin" to p.bloodGroup)
                p.weightKg?.let { add("Poids" to "${Fmt.num(it, 1)} kg") }
                p.heightCm?.let { add("Taille" to "${Fmt.num(it, 0)} cm") }
                if (p.weightKg != null && p.heightCm != null && p.heightCm > 0) add("IMC" to Fmt.num(p.weightKg / Math.pow(p.heightCm / 100, 2.0), 1))
                if (p.doctorName.isNotBlank()) add("Médecin traitant" to p.doctorName)
            }
            val colW = (W - 2 * M) / 2
            cells.chunked(2).forEach { pair ->
                ensure(15f)
                pair.forEachIndexed { i, (k, v) ->
                    val x = M + i * colW
                    canvas.drawText(k, x, y + 10f, Styles.label)
                    canvas.drawText(clip(v, Styles.body, colW - 95f), x + 90f, y + 10f, Styles.body)
                }
                y += 15f
            }
            y += 6f
        }

        /** Encadré des allergies, toujours bien visible. */
        fun allergies(p: Person) {
            val text = p.allergyList.joinToString(", ").ifEmpty { "Aucune allergie notée" }
            val lines = wrap(text, Styles.bodyBold, W - 2 * M - 110f)
            val h = 12f + lines.size * 14f
            ensure(h + 8f)
            val has = p.allergyList.isNotEmpty()
            canvas.drawRoundRect(RectF(M, y, W - M, y + h), 6f, 6f, Styles.fill(if (has) Styles.ALERT_BG else Styles.SHADE))
            canvas.drawText("ALLERGIES", M + 10f, y + 17f, if (has) Styles.alertLabel else Styles.label)
            lines.forEachIndexed { i, l -> canvas.drawText(l, M + 100f, y + 17f + i * 14f, if (has) Styles.bodyBold else Styles.body) }
            y += h + 8f
        }

        fun section(title: String, keep: Float = 60f) {
            ensure(34f + keep)
            y += 14f
            canvas.drawText(title, M, y + 4f, Styles.h2)
            y += 9f
            canvas.drawLine(M, y, W - M, y, Styles.rule)
            y += 10f
        }

        fun paragraph(text: String, paint: Paint) {
            val lineH = paint.textSize * 1.4f
            text.split("\n").forEach { para ->
                wrap(para, paint, W - 2 * M).forEach { l -> ensure(lineH); canvas.drawText(l, M, y + paint.textSize, paint); y += lineH }
            }
            y += 3f
        }

        fun bullet(text: String, mark: String = "•") {
            val lineH = Styles.body.textSize * 1.45f
            wrap(text, Styles.body, W - 2 * M - 16f).forEachIndexed { i, l ->
                ensure(lineH)
                if (i == 0) canvas.drawText(mark, M + 2f, y + Styles.body.textSize, Styles.body)
                canvas.drawText(l, M + 16f, y + Styles.body.textSize, Styles.body)
                y += lineH
            }
        }

        /** Une prise de sang, avec la précédente en regard. */
        fun lab(l: Lab, before: Lab?) {
            section("Prise de sang du ${Fmt.date(l.date)}" + if (l.lab.isNotBlank()) " (${clip(l.lab, Styles.h2, 220f)})" else "", 60f)
            val rows = before?.let { LabCompare.compare(it, l).rows.associateBy { r -> r.code } }.orEmpty()
            val widths = floatArrayOf(165f, 90f, 100f, 60f, 100f)
            row(listOf("Analyse", "Résultat", "Référence", "", if (before != null) "Le ${Fmt.date(before.date)}" else ""), widths, header = true)
            l.values.forEachIndexed { i, v ->
                row(listOf(v.label, v.text(), v.rangeText().ifEmpty { "–" }, when (v.state) { State.HIGH -> "haut"; State.LOW -> "bas"; else -> "" }, rows[v.code]?.before?.text().orEmpty()), widths, shaded = i % 2 == 1)
            }
            space(4f)
            paragraph("Recopié du compte rendu du laboratoire, qui seul fait foi.", Styles.small)
        }

        fun keyValue(k: String, v: String, at: Float = 130f) {
            wrap(v, Styles.body, W - 2 * M - at).ifEmpty { listOf("") }.forEachIndexed { i, l ->
                ensure(15f)
                if (i == 0) canvas.drawText(k, M, y + 10f, Styles.label)
                canvas.drawText(l, M + at, y + 10f, Styles.body)
                y += 15f
            }
        }

        fun line() { ensure(22f); y += 20f; canvas.drawLine(M, y, W - M, y, Styles.grid) }

        /** Ligne de tableau : chaque case prend autant de lignes qu'il faut. */
        fun row(cells: List<String>, widths: FloatArray, header: Boolean = false, shaded: Boolean = false) {
            val paint = if (header) Styles.tableHead else Styles.table
            // Rien n'est coupé en silence : une posologie ou une note longue passe à la ligne
            val wrapped = cells.mapIndexed { i, t ->
                if (header) listOf(clip(t, paint, widths[i] - 8f))
                else wrap(t, paint, widths[i] - 8f).ifEmpty { listOf("") }.let { l -> if (l.size > 25) l.take(24) + "…" else l }
            }
            val n = wrapped.maxOf { it.size }
            val h = 6f + n * 10.5f
            ensure(h)
            val c = canvas
            if (header) c.drawRect(M, y, W - M, y + h, Styles.fill(Styles.HEADER_BG))
            else if (shaded) c.drawRect(M, y, W - M, y + h, Styles.fill(Styles.SHADE))
            var x = M + 4f
            wrapped.forEachIndexed { i, ls ->
                ls.forEachIndexed { j, l -> c.drawText(l, x, y + 11f + j * 10.5f, paint) }
                x += widths[i]
            }
            y += h
        }

        /** Une ligne de cases par symptôme, une case par jour, plus foncée quand c'est plus intense. */
        fun heatmap(s: ConsultSummary) {
            val list = s.symptoms.filter { it.perDay.isNotEmpty() }.take(8)
            if (list.isEmpty()) return
            val days = ChronoUnit.DAYS.between(s.from, s.to).toInt() + 1
            val labelW = 110f
            val gridW = W - 2 * M - labelW
            val cell = (gridW / days).coerceAtMost(14f)
            val h = 12f + list.size * (cell.coerceAtLeast(6f) + 3f) + 20f
            ensure(h)
            canvas.drawText("Intensité par jour (case vide : rien noté)", M, y + 8f, Styles.caps)
            y += 14f
            for (st in list) {
                canvas.drawText(clip(st.name, Styles.table, labelW - 6f), M, y + cell.coerceAtLeast(6f) - 1f, Styles.table)
                for (i in 0 until days) {
                    val d = s.from.plusDays(i.toLong())
                    val x = M + labelW + i * cell
                    val r = RectF(x + 0.6f, y, x + cell - 0.6f, y + cell.coerceAtLeast(6f))
                    val v = st.perDay[d]
                    if (v == null) canvas.drawRect(r, Styles.stroke(Styles.GRID_LIGHT, 0.5f))
                    else canvas.drawRect(r, Styles.fill(Styles.intensity(v)))
                }
                y += cell.coerceAtLeast(6f) + 3f
            }
            // Repères de dates
            canvas.drawText(Fmt.date(s.from), M + labelW, y + 8f, Styles.axis)
            canvas.drawText(Fmt.date(s.to), W - M, y + 8f, Styles.axisRight)
            // Légende
            var lx = M + labelW + gridW / 2 - 60f
            for (v in listOf(1, 4, 7, 10)) {
                canvas.drawRect(RectF(lx, y + 1f, lx + 8f, y + 9f), Styles.fill(Styles.intensity(v)))
                canvas.drawText("$v", lx + 10f, y + 8f, Styles.axis)
                lx += 30f
            }
            y += 16f
        }

        fun emergencyCard(p: Person, treatments: List<Treatment>) {
            val cw = 243f; val ch = 153f // 85,6 × 54 mm
            ensure(ch + 10f)
            val c = canvas
            val r = RectF(M, y, M + cw, y + ch)
            val dash = Styles.stroke(Styles.MUTED, 0.6f).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(4f, 3f), 0f) }
            c.drawRoundRect(r, 8f, 8f, dash)
            c.drawRect(M, y, M + cw, y + 18f, Styles.fill(Styles.ALERT))
            c.drawText("URGENCE MÉDICALE", M + 8f, y + 13f, Styles.cardHead)
            var ty = y + 30f
            // Le vital d'abord, sur plusieurs lignes s'il le faut : une allergie coupée ne sert à rien
            val first = listOf("Nom", "Allergies", "Groupe sanguin", "Contact d'urgence", "Traitements", "Antécédents")
            val all = EmergencyCard.lines(p, treatments).sortedBy { (k, _) -> first.indexOf(k).let { if (it < 0) first.size else it } }
                .flatMap { (k, v) -> wrap("$k : $v", Styles.cardText, cw - 94f) }
            val room = 11
            (if (all.size <= room) all else all.take(room - 1) + "… suite dans le QR code").forEach { l -> c.drawText(l, M + 8f, ty, Styles.cardText); ty += 11f }
            val qr: Bitmap = EmergencyCard.qr(EmergencyCard.text(p, treatments), 300)
            c.drawBitmap(qr, null, RectF(M + cw - 80f, y + 26f, M + cw - 6f, y + 100f), null)
            // Dos de la carte
            val r2 = RectF(M + cw + 20f, y, M + 2 * cw + 20f, y + ch)
            c.drawRoundRect(r2, 8f, 8f, dash)
            var by = y + 20f
            for (l in wrap("Cette personne porte des informations médicales importantes. Le QR code contient sa fiche d'urgence " +
                "(lisible avec l'appareil photo de n'importe quel téléphone, sans connexion).", Styles.cardText, cw - 16f)) {
                c.drawText(l, r2.left + 8f, by, Styles.cardText); by += 11f
            }
            y += ch + 10f
        }

        fun finish() { page?.let { finishPage(it) }; page = null }
    }

    private fun wrap(text: String, paint: Paint, maxW: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(" ")) {
            val cand = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(cand) > maxW && line.isNotEmpty()) { out += line; line = word } else line = cand
        }
        if (line.isNotEmpty()) out += line
        return out.map { clip(it, paint, maxW) }
    }

    private fun clip(text: String, paint: Paint, maxW: Float): String {
        var t = text
        while (paint.measureText(t) > maxW && t.length > 2) t = t.dropLast(2) + "…"
        return t
    }

    private object Styles {
        const val ACCENT = 0xFF0F7F73.toInt()
        const val ALERT = 0xFFC62828.toInt()
        const val ALERT_BG = 0xFFFDECEA.toInt()
        const val HEADER_BG = 0xFFEDEFF2.toInt()
        const val SHADE = 0xFFF6F7F9.toInt()
        const val GRID_LIGHT = 0xFFD5D9DF.toInt()
        private const val TEXT = 0xFF16181D.toInt()
        const val MUTED = 0xFF5F6670.toInt()

        private fun p(size: Float, color: Int = TEXT, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; this.color = color; textAlign = align
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val title = p(22f, bold = true)
        val subtitle = p(10.5f, MUTED)
        val h2 = p(13f, ACCENT, bold = true)
        val caps = p(7.5f, MUTED, bold = true).apply { letterSpacing = 0.06f }
        val label = p(8.5f, MUTED, bold = true)
        val alertLabel = p(9f, ALERT, bold = true)
        val body = p(9.5f)
        val bodyBig = p(11f)
        val bodyBold = p(10f, bold = true)
        val muted = p(9.5f, MUTED)
        val small = p(7.5f, MUTED)
        val smallRight = p(7.5f, MUTED, align = Paint.Align.RIGHT)
        val table = p(8.4f)
        val tableHead = p(7.8f, MUTED, bold = true)
        val axis = p(6.8f, MUTED)
        val axisRight = p(6.8f, MUTED, align = Paint.Align.RIGHT)
        val cardHead = p(9f, 0xFFFFFFFF.toInt(), bold = true)
        val cardText = p(7.2f)
        val grid = Paint().apply { color = 0xFFD8DCE2.toInt(); strokeWidth = 0.6f }
        val rule = Paint().apply { color = ACCENT; strokeWidth = 1f }
        fun fill(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.FILL }
        fun stroke(c: Int, wd: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c; style = Paint.Style.STROKE; strokeWidth = wd }

        /** Jaune pâle (1) → rouge foncé (10). */
        fun intensity(v: Int): Int {
            val t = ((v.coerceIn(0, 10)) / 10f)
            val from = intArrayOf(0xFF, 0xE3, 0x9B)
            val to = intArrayOf(0xB7, 0x1C, 0x1C)
            val c = IntArray(3) { (from[it] + (to[it] - from[it]) * t).toInt() }
            return (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
        }
    }

    companion object {
        const val W = 595f
        const val H = 842f
        const val M = 40f
        const val BOTTOM = H - 46f
        const val MAX_LOG = 60
    }
}
