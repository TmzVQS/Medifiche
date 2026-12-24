package app.medifiche.rx

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.medifiche.data.Drug
import app.medifiche.data.Fmt
import app.medifiche.data.Treatment
import app.medifiche.ui.Draft
import app.medifiche.ui.TreatmentDraft

/** Une ordonnance en cours de vérification. Rien n'est enregistré tant que la personne n'a pas validé chaque médicament. */
class RxSession(val uris: List<Uri>) : Draft {
    var read by mutableStateOf<RxReader.Read?>(null)
    var personId by mutableStateOf(0L)
    /** Médicaments déjà ajoutés aux traitements (position dans la liste). */
    val added = mutableStateListOf<Int>()
    val ignored = mutableStateListOf<Int>()
    var photoKept by mutableStateOf(false)
    val left get() = read?.result?.items?.indices?.count { it !in added && it !in ignored } ?: 0
    override val changed get() = left > 0
}

/** Ce que le formulaire d'un traitement doit montrer quand il vient d'une ordonnance. */
class RxEntry(val session: RxSession, val index: Int) {
    val item: RxItem = session.read!!.result.items[index]
    /** Ce qui a été comparé avec l'ordonnance ; la moindre correction ensuite demande de comparer à nouveau. */
    var compared by mutableStateOf<Treatment?>(null)
    /** Mise en garde liée au médicament choisi. */
    var warning by mutableStateOf<String?>(null)

    /** Le morceau de la photo où ce médicament est écrit. */
    fun image(): Bitmap? = session.read?.pages?.getOrNull(item.page)?.let { p ->
        val on = item.lines.filter { it.page == item.page }
        val top = ((on.minOf { it.top } - 0.012f).coerceAtLeast(0f) * p.height).toInt().coerceAtMost(p.height - 1)
        val bottom = ((on.maxOf { it.bottom } + 0.012f).coerceAtMost(1f) * p.height).toInt().coerceIn(top + 1, p.height)
        // Cadré sur le texte, sans trop grossir une ligne très courte
        val a = (on.minOf { it.left } - 0.02f).coerceAtLeast(0f); val b = (maxOf(on.maxOf { it.right } + 0.02f, a + 0.4f)).coerceAtMost(1f)
        val x = (minOf(a, b - 0.4f).coerceAtLeast(0f) * p.width).toInt()
        runCatching { Bitmap.createBitmap(p, x, top, ((b * p.width).toInt() - x).coerceAtLeast(1), bottom - top) }.getOrNull()
    }
}

object RxFill {
    private val SOLID = setOf("comprimé", "gélule", "sachet", "suppositoire", "patch", "ovule", "pastille")

    /**
     * L'unité de l'ordonnance va-t-elle avec ce médicament ? Second résultat : la dose lue peut-elle être gardée.
     * « 1 matin et soir » d'un sirop : une cuillère, une dose, un millilitre ? La dose est alors laissée vide.
     */
    fun unit(written: String?, drug: String): Triple<String, Boolean, String?> = when {
        written == null && drug in SOLID -> Triple(drug, true, null)
        written == null -> Triple(drug, false, "L'ordonnance ne dit pas en quoi compter la dose (${drug} ?). Indiquez-la vous-même.")
        written == drug || drug == "unité" -> Triple(written, true, null)
        // Une dose en ml pour un flacon compte-gouttes (ou l'inverse) peut être 20 fois trop forte
        else -> Triple(written, setOf(written, drug) != setOf("ml", "goutte"), "L'ordonnance parle de « $written », ce médicament se compte plutôt en « $drug ». Vérifiez que c'est le bon.")
    }

    /** Brouillon prérempli avec ce qui est certain, et rien d'autre. */
    fun draft(session: RxSession, index: Int, today: java.time.LocalDate): TreatmentDraft {
        val e = RxEntry(session, index); val i = e.item; val p = i.posology; val r = session.read!!.result
        val end = p.days?.let { today.plusDays(it - 1L) } ?: p.months?.let { today.plusMonths(it.toLong()).minusDays(1) }
        val said = i.dosage.ifBlank { i.head }
        val t = Treatment(personId = session.personId, name = "", unit = p.unit ?: "unité", doses = p.doses, asNeeded = p.asNeeded, maxPerDay = p.maxPerDay, dayMode = p.dayMode, weekdays = p.weekdays, everyN = p.everyN,
            start = today, end = end.takeIf { p.understood }, prescriber = r.prescriber, notes = "Ordonnance${r.date?.let { " du ${Fmt.date(it)}" } ?: ""} : $said")
        val d = TreatmentDraft(t, e)
        if (i.match.sure) apply(d, i.match.picks[0])
        return d
    }

    /** Médicament retenu ou choisi : remplit le nom et ajuste l'unité. */
    fun apply(d: TreatmentDraft, k: RxPick) {
        val x: Drug? = k.drug
        fill(d, k.name, x?.cis.orEmpty(), k.substances, k.form, k.unit)
    }

    fun fill(d: TreatmentDraft, name: String, cis: String, substances: String, form: String, unit: String) {
        val e = d.rx ?: return
        d.name = name; d.cis = cis; d.cip13 = ""; d.substances = substances; d.form = form
        val (u, keep, warning) = unit(e.item.posology.unit, unit)
        d.unit = u; e.warning = warning
        if (!keep) d.doses.clear() else if (d.doses.isEmpty() && e.item.posology.understood) d.doses.addAll(e.item.posology.doses)
    }

    /** Traitements en cours qui contiennent déjà l'une de ces substances. */
    fun already(list: List<Treatment>, cis: String, name: String, substances: String, today: java.time.LocalDate): List<Treatment> {
        val mine = (substances.split(',').flatMap { RxDrugs.core(it).take(1) } + RxDrugs.words(name).take(1)).filter { it.length > 3 }.toSet()
        return list.filter { t -> !t.archived && t.end?.isBefore(today) != true &&
            (cis.isNotEmpty() && t.cis == cis || (t.substances.split(',').flatMap { RxDrugs.core(it).take(1) } + RxDrugs.words(t.name).take(1)).any { it in mine }) }
    }
}
