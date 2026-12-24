package app.medifiche.reminders

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.medifiche.MainActivity
import app.medifiche.MedificheApp
import app.medifiche.R
import app.medifiche.data.DoseSlot
import app.medifiche.data.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** Widget « Prochaine prise ». Mis à jour quand quelque chose change ou qu'une prise arrive à son heure, jamais en boucle. */
class NextDoseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending: PendingResult? = goAsync()
        (context.applicationContext as MedificheApp).scope.launch { try { refresh(context) } finally { pending?.finish() } }
    }

    data class Content(val head: String, val main: String, val sub: String)

    companion object {
        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context) ?: return
            val ids = m.getAppWidgetIds(ComponentName(context, NextDoseWidget::class.java))
            if (ids.isEmpty()) return
            val app = context.applicationContext as MedificheApp
            val today = LocalDate.now()
            val c = content(app.repo.slots(today, null) + app.repo.slots(today.plusDays(1), null), LocalDateTime.now(), app.db.persons().associate { it.id to it.name }, app.prefs.lockApp)
            val v = RemoteViews(context.packageName, R.layout.widget_next).apply {
                setTextViewText(R.id.head, c.head); setTextViewText(R.id.main, c.main); setTextViewText(R.id.sub, c.sub)
                setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(context, 5, Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            m.updateAppWidget(ids, v)
        }

        /** [hidden] : appli verrouillée, les noms des médicaments ne s'affichent pas sur l'écran d'accueil. */
        fun content(slots: List<DoseSlot>, now: LocalDateTime, names: Map<Long, String>, hidden: Boolean): Content {
            val open = slots.filter { it.intake == null }
            val late = open.filter { !it.at.isAfter(now) && it.at.toLocalDate() == now.toLocalDate() }
            val group = if (late.isNotEmpty()) late else open.filter { it.at.isAfter(now) }.let { l -> l.minOfOrNull { it.at }?.let { t -> l.filter { it.at == t } }.orEmpty() }
            if (group.isEmpty()) return Content("Médifiche", "Rien à prendre", if (slots.isEmpty()) "Aucune prise prévue" else "Tout est noté")
            // Le jour en toutes lettres, jamais « demain » : le widget reste affiché après minuit
            val head = when {
                late.isNotEmpty() -> "Pas encore noté"
                group[0].at.toLocalDate() == now.toLocalDate() -> "Prochaine prise à ${Fmt.time(group[0].at.toLocalTime())}"
                else -> "${Fmt.dayShort(group[0].at.toLocalDate())} à ${Fmt.time(group[0].at.toLocalTime())}"
            }
            val n = group.size
            if (hidden) return Content(head, "$n prise${if (n > 1) "s" else ""}", "")
            val who = if (names.size > 1) names[group[0].treatment.personId]?.let { "$it · " }.orEmpty() else ""
            return Content(head, group[0].treatment.name, who + Fmt.units(group[0].dose.qty, group[0].treatment.unit) + if (n > 1) " · et ${n - 1} autre${if (n > 2) "s" else ""}" else "")
        }
    }
}
