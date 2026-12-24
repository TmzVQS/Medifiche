package app.medifiche.data

import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.ceil

/** Préparer un voyage : quantités à emporter et horaires avec le décalage. */
object Travel {
    /** Jours de réserve : retour retardé, comprimé perdu. */
    const val MARGIN = 3L

    data class Need(val treatment: Treatment, val units: Double, val missing: Double?, val boxes: Int?)

    fun needs(list: List<Treatment>, from: LocalDate, to: LocalDate, today: LocalDate): List<Need> = list
        .filter { !it.archived && !it.asNeeded && it.end?.isBefore(from) != true && !it.start.isAfter(to) }
        .map { t ->
            fun sum(a: LocalDate, b: LocalDate) = t.occurrences(a.atStartOfDay(), b.plusDays(1).atStartOfDay()).sumOf { it.second.qty }
            val units = sum(from, to.plusDays(MARGIN))
            // Ce qui sera pris d'ici le départ n'est plus disponible
            val before = if (from.isAfter(today)) sum(today, from.minusDays(1)) else 0.0
            val missing = t.stock?.let { (units + before - it).coerceAtLeast(0.0) }
            Need(t, units, missing, missing?.takeIf { it > 0 && t.perBox > 0 }?.let { ceil(it / t.perBox).toInt() })
        }.filter { it.units > 0 }

    /** Heure locale là-bas pour garder le même écart entre les prises. [shift] : décalage en minutes (Tokyo l'hiver = +480). */
    fun there(t: LocalTime, shift: Int): LocalTime = t.plusMinutes(shift.toLong())

    val checklist = listOf(
        "Ordonnance avec le nom des substances (DCI)", "Médicaments dans le bagage à main, dans leur boîte", "Carte européenne d'assurance maladie (demande gratuite sur ameli)",
        "Carnet de vaccination vérifié pour la destination", "Assurance et numéro d'assistance", "Fiche d'urgence à jour", "Règles du pays pour mes médicaments vérifiées",
        "Médicaments à garder au frais : pochette isotherme", "Petite trousse : pansements, désinfectant, thermomètre", "Protection solaire et anti-moustiques",
    )
}
