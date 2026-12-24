package app.medifiche.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.medifiche.data.DayMode
import app.medifiche.data.Dose
import app.medifiche.data.Entry
import app.medifiche.data.EntryKind
import app.medifiche.data.Fmt
import app.medifiche.data.Measure
import app.medifiche.data.Person
import app.medifiche.data.PharmacyItem
import app.medifiche.data.Treatment
import app.medifiche.data.Vaccine
import app.medifiche.data.Visit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/*
 * Brouillons des formulaires : gardés dans l'écran de la pile, ils survivent quand on ouvre
 * le scanner ou la recherche par-dessus, puis qu'on revient.
 */

/** Texte d'un nombre (virgule acceptée) ; null si vide ou invalide. */
fun parseNum(s: String): Double? = s.trim().replace(',', '.').replace(" ", "").toDoubleOrNull()
fun numText(v: Double?): String = v?.let { Fmt.num(it, 2) } ?: ""

/** Formulaire en cours : [changed] si quelque chose serait perdu en le quittant. */
interface Draft { val changed: Boolean }

class TreatmentDraft(t: Treatment, /** Vient de la lecture d'une ordonnance. */ val rx: app.medifiche.rx.RxEntry? = null) : Draft {
    /** Ce qui empêche d'enregistrer, en clair ; null si tout va bien. */
    fun problem(): String? = when {
        name.isBlank() -> if (rx != null) "Choisissez ou tapez le médicament écrit sur l'ordonnance." else "Indiquez le nom du médicament."
        rx != null && doses.isEmpty() -> "Indiquez la dose : elle n'a pas été lue avec certitude."
        !asNeeded && doses.map { it.time }.let { it.size != it.distinct().size } -> "Deux prises sont à la même heure : changez l'une d'elles ou augmentez la quantité."
        !asNeeded && dayMode == DayMode.WEEKDAYS && weekdays and 127 == 0 -> "Choisissez au moins un jour de la semaine."
        end?.isBefore(start) == true -> "La date de fin est avant la date de début."
        rx != null && rx.compared != build() -> "Comparez avec l'ordonnance, puis cochez la case."
        else -> null
    }

    /** Heure proposée pour une prise de plus : 4 h après la dernière, sinon la première heure libre. */
    fun freeTime(): LocalTime {
        val used = doses.map { it.time }
        val last = used.maxOrNull() ?: return LocalTime.of(8, 0)
        val wanted = listOf(if (last.hour < 20) last.plusHours(4) else LocalTime.of(22, 0)) + listOf(8, 12, 20, 16, 10, 14, 18, 22, 6).map { LocalTime.of(it, 0) }
        return wanted.firstOrNull { it !in used } ?: generateSequence(LocalTime.of(0, 0)) { it.plusMinutes(5) }.first { it !in used }
    }

    val id = t.id
    val original = t
    /** Pourquoi la dose change (historique du traitement). */
    var changeNote by mutableStateOf("")
    val personId = t.personId
    var name by mutableStateOf(t.name)
    var cis by mutableStateOf(t.cis)
    var cip13 by mutableStateOf(t.cip13)
    var substances by mutableStateOf(t.substances)
    var form by mutableStateOf(t.form)
    var unit by mutableStateOf(t.unit)
    val doses = mutableStateListOf<Dose>().apply { addAll(t.doses) }
    var dayMode by mutableStateOf(t.dayMode)
    var weekdays by mutableStateOf(t.weekdays)
    var everyN by mutableStateOf(t.everyN.toString())
    var asNeeded by mutableStateOf(t.asNeeded)
    var maxPerDay by mutableStateOf(if (t.maxPerDay > 0) t.maxPerDay.toString() else "")
    var start by mutableStateOf(t.start)
    var end by mutableStateOf(t.end)
    var stock by mutableStateOf(numText(t.stock))
    var perBox by mutableStateOf(if (t.perBox > 0) t.perBox.toString() else "")
    var alertDays by mutableStateOf(t.alertDays.toString())
    var reason by mutableStateOf(t.reason)
    var prescriber by mutableStateOf(t.prescriber)
    var notes by mutableStateOf(t.notes)
    var prescriptionEnd by mutableStateOf(t.prescriptionEnd)
    var remind by mutableStateOf(t.remind)
    val archived = t.archived

    fun build() = Treatment(
        id = id, personId = personId, name = name.trim(), cis = cis, cip13 = cip13, substances = substances, form = form,
        unit = unit.trim().ifEmpty { "unité" },
        doses = doses.toList().ifEmpty { listOf(Dose(LocalTime.of(8, 0))) }.sortedBy { it.time },
        dayMode = dayMode, weekdays = if (weekdays == 0) 127 else weekdays, everyN = everyN.toIntOrNull()?.coerceIn(2, 365) ?: 2,
        asNeeded = asNeeded, maxPerDay = maxPerDay.toIntOrNull() ?: 0, start = start, end = end,
        stock = parseNum(stock), perBox = perBox.toIntOrNull() ?: 0, alertDays = alertDays.toIntOrNull() ?: 7,
        reason = reason, prescriber = prescriber, notes = notes, prescriptionEnd = prescriptionEnd, remind = remind, archived = archived,
    )
    private val initial = build()
    override val changed get() = build() != initial
}

class EntryDraft(e: Entry) : Draft {
    val id = e.id
    val personId = e.personId
    val kind = e.kind
    var name by mutableStateOf(e.name)
    var intensity by mutableStateOf(e.intensity ?: 5)
    var value by mutableStateOf(numText(e.value))
    var value2 by mutableStateOf(numText(e.value2))
    var duration by mutableStateOf(e.durationMin)
    val areas = mutableStateListOf<String>().apply { addAll(split(e.areas)) }
    val triggers = mutableStateListOf<String>().apply { addAll(split(e.triggers)) }
    var note by mutableStateOf(e.note)
    var time by mutableStateOf(Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault()).toLocalDateTime())

    val measure: Measure? get() = if (kind == EntryKind.MEASURE) Measure.of(name) else null

    fun build() = Entry(
        id = id, personId = personId, time = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), kind = kind,
        name = name.trim(), intensity = if (kind == EntryKind.SYMPTOM) intensity else null,
        value = if (kind == EntryKind.MEASURE) parseNum(value) else null,
        value2 = if (kind == EntryKind.MEASURE && measure?.twoValues == true) parseNum(value2) else null,
        durationMin = if (kind == EntryKind.SYMPTOM) duration else null,
        areas = areas.joinToString(", "), triggers = triggers.joinToString(", "), note = note,
    )

    companion object {
        fun split(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        fun new(personId: Long, kind: EntryKind, name: String = "") = EntryDraft(
            Entry(personId = personId, time = System.currentTimeMillis(), kind = kind,
                name = name.ifEmpty { if (kind == EntryKind.MEASURE) Measure.TEMP.key else "" }),
        )
    }
    private val initial = build()
    override val changed get() = build() != initial
}

class PersonDraft(p: Person) : Draft {
    val id = p.id
    var name by mutableStateOf(p.name)
    var birth by mutableStateOf(p.birth)
    var sex by mutableStateOf(p.sex)
    var blood by mutableStateOf(p.bloodGroup)
    var weight by mutableStateOf(numText(p.weightKg))
    var height by mutableStateOf(numText(p.heightCm))
    val allergies = mutableStateListOf<String>().apply { addAll(p.allergyList) }
    val conditions = mutableStateListOf<String>().apply { addAll(p.conditionList) }
    var notes by mutableStateOf(p.notes)
    var doctorName by mutableStateOf(p.doctorName)
    var doctorPhone by mutableStateOf(p.doctorPhone)
    var doctorEmail by mutableStateOf(p.doctorEmail)
    var emergencyName by mutableStateOf(p.emergencyName)
    var emergencyPhone by mutableStateOf(p.emergencyPhone)
    var organDonor by mutableStateOf(p.organDonor)
    var ssn by mutableStateOf(p.ssn)
    val color = p.color

    fun build() = Person(
        id = id, name = name.trim(), birth = birth, sex = sex, bloodGroup = blood, weightKg = parseNum(weight), heightCm = parseNum(height),
        allergies = allergies.joinToString("\n"), conditions = conditions.joinToString("\n"), notes = notes,
        doctorName = doctorName, doctorPhone = doctorPhone, doctorEmail = doctorEmail, emergencyName = emergencyName,
        emergencyPhone = emergencyPhone, organDonor = organDonor, ssn = ssn, color = color,
    )
    private val initial = build()
    override val changed get() = build() != initial
}

class VaccineDraft(v: Vaccine) : Draft {
    val id = v.id
    val personId = v.personId
    var name by mutableStateOf(v.name)
    var date by mutableStateOf(v.date)
    var lot by mutableStateOf(v.lot)
    var nextDue by mutableStateOf(v.nextDue)
    var notes by mutableStateOf(v.notes)

    fun build() = Vaccine(id, personId, name.trim(), date, lot, nextDue, notes)
    private val initial = build()
    override val changed get() = build() != initial
}

class PharmacyDraft(p: PharmacyItem) : Draft {
    val id = p.id
    var name by mutableStateOf(p.name)
    var cis by mutableStateOf(p.cis)
    var cip13 by mutableStateOf(p.cip13)
    var lot by mutableStateOf(p.lot)
    var expiry by mutableStateOf(p.expiry)
    var qty by mutableStateOf(p.qty.toString())
    var opened by mutableStateOf(p.opened)
    var location by mutableStateOf(p.location)
    var notes by mutableStateOf(p.notes)
    var toBuy by mutableStateOf(p.toBuy)

    fun build() = PharmacyItem(id, name.trim(), cis, cip13, lot, expiry, qty.toIntOrNull()?.coerceAtLeast(0) ?: 1, opened, location, notes, toBuy)
    private val initial = build()
    override val changed get() = build() != initial
}

class VisitDraft(v: Visit) : Draft {
    val id = v.id
    var personId by mutableStateOf(v.personId)
    var date by mutableStateOf(v.date)
    var doctor by mutableStateOf(v.doctor)
    var specialty by mutableStateOf(v.specialty)
    var reason by mutableStateOf(v.reason)
    val questions = mutableStateListOf<String>().apply { addAll(v.questionList) }
    var since by mutableStateOf(v.since)
    val outcome = v.outcome
    val done = v.done

    fun build() = Visit(id, personId, date, doctor, specialty, reason, questions.joinToString("\n"), since, outcome, done)

    companion object {
        fun new(personId: Long, doctor: String) = VisitDraft(
            Visit(personId = personId, date = LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0),
                doctor = doctor, since = LocalDate.now().minusDays(30)),
        )
    }
    private val initial = build()
    override val changed get() = build() != initial
}
