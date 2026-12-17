package app.medifiche.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Une prise prévue un jour donné, avec ce qui a été noté. */
data class DoseSlot(val treatment: Treatment, val at: LocalDateTime, val dose: Dose, val intake: Intake?) {
    val plannedMs: Long get() = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    /** À noter sous ce même instant : celui de la prise déjà notée, si l'heure du traitement a changé depuis. */
    val noteAs: Long get() = intake?.planned ?: plannedMs
    fun lateAt(now: LocalDateTime): Boolean = intake == null && at.isBefore(now.minusMinutes(60))
}

/** Une chose à faire ou à surveiller (écran d'accueil et notifications). */
data class Alert(val key: String, val level: Level, val title: String, val text: String, val personId: Long? = null, val target: Target) {
    enum class Level { INFO, WARN, URGENT }
    sealed interface Target {
        data class Treatment(val id: Long) : Target
        data object Pharmacy : Target
        data class Vaccines(val personId: Long) : Target
        data class Visit(val id: Long) : Target
    }
}

/** Accès aux données pour l'interface : prévient les écrans à chaque changement. */
class Repo(val db: Db, val prefs: Prefs, private val onChanged: () -> Unit = {}) {
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun changed() { _version.value++; onChanged() }

    fun persons() = db.persons()

    /** Personne affichée (la première s'il n'y en a pas de choisie). */
    fun current(): Person? {
        val all = db.persons()
        return all.firstOrNull { it.id == prefs.person.value } ?: all.firstOrNull()
    }

    fun person(id: Long) = db.persons().firstOrNull { it.id == id }

    fun <T> write(block: Db.() -> T): T = db.block().also { changed() }

    /** Prises prévues un jour (toute la famille si [personId] est null). */
    fun slots(day: LocalDate, personId: Long?): List<DoseSlot> {
        val zone = ZoneId.systemDefault()
        val from = day.atStartOfDay()
        val to = day.plusDays(1).atStartOfDay()
        val intakes = db.intakes(personId, from.atZone(zone).toInstant().toEpochMilli(), to.atZone(zone).toInstant().toEpochMilli())
            .filter { it.planned > 0 }.groupBy { it.treatmentId }
        return db.treatments(personId, withArchived = false).flatMap { t ->
            val occ = t.occurrences(from, to)
            val noted = matchIntakes(occ.map { it.first.atZone(zone).toInstant().toEpochMilli() }, intakes[t.id].orEmpty(), SAME_DOSE_MS)
            occ.mapIndexed { i, (at, dose) -> DoseSlot(t, at, dose, noted[i]) }
        }.sortedWith(compareBy({ it.at }, { it.treatment.name.lowercase() }))
    }

    companion object {
        /** Une prise notée dont l'heure a été changée ensuite (8 h → 9 h) reste la même prise, jusqu'à 3 h d'écart. */
        const val SAME_DOSE_MS = 3 * 3600_000L

        /**
         * Associe les prises notées aux heures prévues : même heure d'abord, puis la plus proche à moins de [maxGap].
         * Sans cela, changer l'heure d'un traitement ferait réclamer une prise déjà avalée.
         */
        fun matchIntakes(planned: List<Long>, intakes: List<Intake>, maxGap: Long): List<Intake?> {
            val out = arrayOfNulls<Intake>(planned.size)
            val left = intakes.toMutableList()
            planned.forEachIndexed { i, ms -> left.firstOrNull { it.planned == ms }?.let { out[i] = it; left.remove(it) } }
            if (left.isNotEmpty()) planned.indices.filter { out[it] == null }
                .flatMap { i -> left.map { Triple(kotlin.math.abs(it.planned - planned[i]), i, it) } }
                .filter { it.first <= maxGap }.sortedBy { it.first }
                .forEach { (_, i, k) -> if (out[i] == null && left.remove(k)) out[i] = k }
            return out.toList()
        }
    }

    /** Prises « si besoin » notées un jour. */
    fun asNeededTaken(day: LocalDate, personId: Long?): List<Intake> {
        val zone = ZoneId.systemDefault()
        return db.intakes(personId, day.atStartOfDay(zone).toInstant().toEpochMilli(), day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            .filter { it.planned == 0L }
    }

    fun summary(person: Person, visit: Visit?, from: LocalDate, to: LocalDate): ConsultSummary {
        val zone = ZoneId.systemDefault()
        val fromMs = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val toMs = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return ConsultSummary.build(
            person, visit, from, to,
            db.entries(person.id, fromMs, toMs), db.treatments(person.id), db.intakes(person.id, fromMs, toMs), db.vaccines(person.id),
        )
    }

    /** Ce qui demande de l'attention : stock bas, ordonnance qui se termine, péremptions, rappels de vaccins, rendez-vous proches. */
    fun alerts(today: LocalDate = LocalDate.now()): List<Alert> {
        val out = mutableListOf<Alert>()
        val persons = db.persons().associateBy { it.id }
        val many = persons.size > 1
        fun who(id: Long) = if (many) persons[id]?.name?.let { " ($it)" } ?: "" else ""
        for (t in db.treatments(withArchived = false)) {
            if (!t.activeOn(today) && t.start.isBefore(today)) continue
            val left = t.daysLeft
            val stock = t.stock
            if (stock != null && !t.asNeeded && left != null && left <= t.alertDays) {
                out += Alert("stock:${t.id}:${if (left <= 2) "urgent" else "bas"}", if (left <= 2) Alert.Level.URGENT else Alert.Level.WARN,
                    "${t.name}${who(t.personId)}",
                    if (left <= 0) "Plus de stock : à racheter." else "Plus que $left jour${if (left > 1) "s" else ""} de traitement (${Fmt.units(stock, t.unit)}).",
                    t.personId, Alert.Target.Treatment(t.id))
            } else if (stock != null && t.asNeeded && stock <= 0.0) {
                out += Alert("stock:${t.id}:vide", Alert.Level.INFO, "${t.name}${who(t.personId)}", "Boîte vide.", t.personId, Alert.Target.Treatment(t.id))
            }
            t.prescriptionEnd?.let { end ->
                val d = ChronoUnit.DAYS.between(today, end)
                if (d in -30..10) out += Alert("ordo:${t.id}:$end", if (d <= 3) Alert.Level.WARN else Alert.Level.INFO, "Ordonnance : ${t.name}${who(t.personId)}",
                    if (d < 0) "L'ordonnance est terminée depuis le ${Fmt.date(end)}." else "Se termine ${Fmt.ago(end, today)} : pensez à la faire renouveler.",
                    t.personId, Alert.Target.Treatment(t.id))
            }
        }
        for (p in db.pharmacy()) {
            val e = p.expiry ?: continue
            val d = ChronoUnit.DAYS.between(today, e)
            if (d < 0) out += Alert("perime:${p.id}:$e", Alert.Level.WARN, "Périmé : ${p.name}", "Depuis le ${Fmt.date(e)}. À rapporter en pharmacie.", null, Alert.Target.Pharmacy)
            else if (d <= 30) out += Alert("bientot:${p.id}:$e", Alert.Level.INFO, "Bientôt périmé : ${p.name}", "Le ${Fmt.date(e)}.", null, Alert.Target.Pharmacy)
        }
        // Rappel de vaccin : seulement le plus récent de chaque vaccin
        for ((_, list) in db.vaccines().groupBy { it.personId to it.name.lowercase() }) {
            val v = list.maxBy { it.date }
            val due = v.nextDue ?: continue
            val d = ChronoUnit.DAYS.between(today, due)
            if (d <= 30) out += Alert("vaccin:${v.id}:$due", if (d < 0) Alert.Level.WARN else Alert.Level.INFO, "Rappel de vaccin : ${v.name}${who(v.personId)}",
                if (d < 0) "Prévu le ${Fmt.date(due)}." else "À faire ${Fmt.ago(due, today)}.", v.personId, Alert.Target.Vaccines(v.personId))
        }
        for (v in db.visits()) {
            if (v.done) continue
            val at = v.date ?: continue
            val d = ChronoUnit.DAYS.between(today, at.toLocalDate())
            if (d in 0..3) out += Alert("rdv:${v.id}:${at.toLocalDate()}", Alert.Level.INFO,
                "Rendez-vous ${Fmt.ago(at.toLocalDate(), today)}${who(v.personId)}",
                "${v.doctor.ifBlank { v.specialty.ifBlank { "Médecin" } }} à ${Fmt.time(at.toLocalTime())}. Votre fiche est prête.",
                v.personId, Alert.Target.Visit(v.id))
        }
        return out.sortedByDescending { it.level.ordinal }
    }
}
