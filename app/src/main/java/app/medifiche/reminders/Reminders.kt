package app.medifiche.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.medifiche.MainActivity
import app.medifiche.MedificheApp
import app.medifiche.R
import app.medifiche.data.Fmt
import app.medifiche.data.Intake
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Treatment
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Rappels de prise : une seule alarme, à l'heure de la prochaine prise (toute la famille).
 * Quand elle sonne, une notification par médicament avec « Pris », « Plus tard » et « Sauter » ;
 * puis l'alarme suivante est programmée. Rien d'autre ne tourne en arrière-plan.
 */
object Reminders {
    const val CH_DOSES = "prises"
    const val CH_ALERTS = "alertes"
    const val CH_EMERGENCY = "urgence-ecran"

    const val ACTION_DUE = "app.medifiche.DUE"
    const val ACTION_RENOTIFY = "app.medifiche.RENOTIFY"
    const val ACTION_TAKE = "app.medifiche.TAKE"
    const val ACTION_SKIP = "app.medifiche.SKIP"
    const val ACTION_SNOOZE = "app.medifiche.SNOOZE"

    const val EXTRA_TIME = "time"
    const val EXTRA_TREATMENT = "treatment"
    const val EXTRA_PLANNED = "planned"
    const val EXTRA_COUNT = "count"

    private const val MAX_REPEATS = 3

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_DOSES, "Rappels de prise", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "L'heure de prendre un médicament"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Stock, ordonnances et péremptions", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Stock bas, ordonnance à renouveler, médicament périmé, rappel de vaccin, rendez-vous"
        })
        // Importance normale sinon Android la range dans « silencieuses », masquées sur l'écran verrouillé ; mais sans son
        nm.deleteNotificationChannel("urgence")
        nm.createNotificationChannel(NotificationChannel(CH_EMERGENCY, "Fiche d'urgence", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
            description = "Informations médicales visibles sur l'écran verrouillé"
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
    }

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Prochaine prise à rappeler après [after], toutes personnes confondues. */
    fun nextDue(treatments: List<Treatment>, after: LocalDateTime): LocalDateTime? =
        treatments.filter { it.remind && !it.asNeeded && !it.archived }
            .mapNotNull { t -> t.occurrences(after.plusSeconds(1), after.plusDays(8)).firstOrNull()?.first }
            .minOrNull()

    /** Programme l'alarme de la prochaine prise (à appeler après chaque changement). */
    fun reschedule(context: Context) {
        val app = context.applicationContext as MedificheApp
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, 1, Intent(context, ReminderReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if (!app.prefs.remindersOn) return
        val next = nextDue(app.db.treatments(withArchived = false), LocalDateTime.now()) ?: return
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_DUE).putExtra(EXTRA_TIME, ms(next))
        val pending = PendingIntent.getBroadcast(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setExact(am, ms(next), pending)
    }

    private fun setExact(am: AlarmManager, at: Long, pi: PendingIntent) {
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    private fun slotCode(treatmentId: Long, planned: Long) = ((treatmentId * 31 + planned / 60_000) % Int.MAX_VALUE).toInt()

    /** Re-sonne pour une prise précise (plus tard, ou rappel si rien n'a été noté). */
    fun later(context: Context, treatmentId: Long, planned: Long, inMinutes: Int, count: Int) {
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_RENOTIFY)
            .putExtra(EXTRA_TREATMENT, treatmentId).putExtra(EXTRA_PLANNED, planned).putExtra(EXTRA_COUNT, count)
        val pi = PendingIntent.getBroadcast(context, slotCode(treatmentId, planned), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setExact(am, System.currentTimeMillis() + inMinutes * 60_000L, pi)
    }

    private fun cancelLater(context: Context, treatmentId: Long, planned: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, slotCode(treatmentId, planned),
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_RENOTIFY), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pi != null) { am.cancel(pi); pi.cancel() }
    }

    fun notificationId(treatmentId: Long, planned: Long) = 1000 + slotCode(treatmentId, planned) % 1_000_000

    /** Affiche le rappel d'une prise. */
    fun notifyDose(context: Context, t: Treatment, planned: Long, qty: Double, count: Int) {
        if (!canNotify(context)) return
        val app = context.applicationContext as MedificheApp
        val persons = app.db.persons()
        val who = if (persons.size > 1) persons.firstOrNull { it.id == t.personId }?.name else null
        val at = Instant.ofEpochMilli(planned).atZone(ZoneId.systemDefault()).toLocalTime()
        fun action(a: String, req: Int) = PendingIntent.getBroadcast(context, notificationId(t.id, planned) * 4 + req,
            Intent(context, ReminderReceiver::class.java).setAction(a).putExtra(EXTRA_TREATMENT, t.id).putExtra(EXTRA_PLANNED, planned),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = (if (who != null) "$who : " else "") + t.name
        val text = "${Fmt.units(qty, t.unit)} – prévu à ${Fmt.time(at)}" + if (count > 0) " (pas encore noté)" else ""
        val n = NotificationCompat.Builder(context, CH_DOSES)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + if (t.notes.isNotBlank()) "\n${t.notes}" else ""))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setWhen(planned)
            .setShowWhen(true)
            .setOnlyAlertOnce(false)
            .setAutoCancel(false)
            .setPublicVersion(NotificationCompat.Builder(context, CH_DOSES).setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Médicament à prendre").setContentText("Prévu à ${Fmt.time(at)}").build())
            .addAction(0, "Pris", action(ACTION_TAKE, 0))
            .addAction(0, "Dans ${app.prefs.snoozeMin} min", action(ACTION_SNOOZE, 1))
            .addAction(0, "Sauter", action(ACTION_SKIP, 2))
            .build()
        try { NotificationManagerCompat.from(context).notify(notificationId(t.id, planned), n) } catch (_: SecurityException) {}
        if (count < MAX_REPEATS && app.prefs.repeatMin > 0) later(context, t.id, planned, app.prefs.repeatMin, count + 1)
    }

    /** Une prise a été notée (depuis la notification ou l'appli) : retire le rappel. */
    fun dismiss(context: Context, treatmentId: Long, planned: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(treatmentId, planned))
        cancelLater(context, treatmentId, planned)
    }

    /** Vérification quotidienne : envoie les nouvelles alertes (stock, ordonnance, péremption, vaccin, rendez-vous). */
    fun dailyCheck(context: Context, force: Boolean = false) {
        val app = context.applicationContext as MedificheApp
        val today = LocalDate.now().toString()
        if (!force && app.prefs.lastDailyCheck == today) return
        app.prefs.lastDailyCheck = today
        val alerts = app.repo.alerts()
        val sent = app.prefs.sentAlerts
        val wanted = alerts.filter { a ->
            when (a.key.substringBefore(':')) {
                "stock", "ordo" -> app.prefs.stockAlerts
                "perime", "bientot" -> app.prefs.expiryAlerts
                "vaccin" -> app.prefs.vaccineAlerts
                "rdv" -> app.prefs.visitAlerts
                else -> true
            }
        }
        val fresh = wanted.filter { it.key !in sent }
        // On garde la mémoire des alertes encore actives seulement (une alerte qui revient sera renvoyée)
        app.prefs.sentAlerts = (sent intersect alerts.map { it.key }.toSet()) + fresh.map { it.key }
        if (fresh.isEmpty() || !canNotify(context)) return
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nm = NotificationManagerCompat.from(context)
        for (a in fresh.take(6)) {
            val n = NotificationCompat.Builder(context, CH_ALERTS)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(a.title)
                .setContentText(a.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setGroup("alertes")
                .build()
            try { nm.notify(a.key.hashCode(), n) } catch (_: SecurityException) {}
        }
    }

    fun scheduleDaily(context: Context) {
        val req = PeriodicWorkRequestBuilder<DailyWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("controle", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Reminders.dailyCheck(applicationContext)
        Reminders.reschedule(applicationContext)
        (applicationContext as MedificheApp).backup.autoIfDue()
        return Result.success()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as MedificheApp
        // goAsync() n'existe que pendant une vraie diffusion (null dans les tests)
        val pending: PendingResult? = goAsync()
        Thread {
            try { handle(context, app, intent) } finally { pending?.finish() }
        }.start()
    }

    private fun handle(context: Context, app: MedificheApp, intent: Intent) {
        val zone = ZoneId.systemDefault()
        when (intent.action) {
            Reminders.ACTION_DUE -> {
                val time = intent.getLongExtra(Reminders.EXTRA_TIME, 0L)
                if (time > 0 && app.prefs.remindersOn) {
                    val at = Instant.ofEpochMilli(time).atZone(zone).toLocalDateTime()
                    for (t in app.db.treatments(withArchived = false)) {
                        if (!t.remind) continue
                        for ((slot, dose) in t.occurrences(at.minusSeconds(30), at.plusSeconds(30))) {
                            val planned = slot.atZone(zone).toInstant().toEpochMilli()
                            if (app.db.intakeAt(t.id, planned) == null) Reminders.notifyDose(context, t, planned, dose.qty, 0)
                        }
                    }
                }
                Reminders.reschedule(context)
            }
            Reminders.ACTION_RENOTIFY -> {
                val tid = intent.getLongExtra(Reminders.EXTRA_TREATMENT, 0L)
                val planned = intent.getLongExtra(Reminders.EXTRA_PLANNED, 0L)
                val t = app.db.treatment(tid) ?: return
                if (app.db.intakeAt(tid, planned) != null || !app.prefs.remindersOn) return
                val at = Instant.ofEpochMilli(planned).atZone(zone).toLocalDateTime()
                val dose = t.occurrences(at.minusSeconds(30), at.plusSeconds(30)).firstOrNull()?.second ?: return
                Reminders.notifyDose(context, t, planned, dose.qty, intent.getIntExtra(Reminders.EXTRA_COUNT, 1))
            }
            Reminders.ACTION_TAKE, Reminders.ACTION_SKIP -> {
                val tid = intent.getLongExtra(Reminders.EXTRA_TREATMENT, 0L)
                val planned = intent.getLongExtra(Reminders.EXTRA_PLANNED, 0L)
                val t = app.db.treatment(tid)
                if (t != null) {
                    val at = Instant.ofEpochMilli(planned).atZone(zone).toLocalDateTime()
                    val qty = t.occurrences(at.minusSeconds(30), at.plusSeconds(30)).firstOrNull()?.second?.qty ?: 1.0
                    val status = if (intent.action == Reminders.ACTION_TAKE) IntakeStatus.TAKEN else IntakeStatus.SKIPPED
                    app.repo.write { record(Intake(treatmentId = tid, personId = t.personId, planned = planned, time = System.currentTimeMillis(), status = status, qty = qty)) }
                }
                Reminders.dismiss(context, tid, planned)
            }
            Reminders.ACTION_SNOOZE -> {
                val tid = intent.getLongExtra(Reminders.EXTRA_TREATMENT, 0L)
                val planned = intent.getLongExtra(Reminders.EXTRA_PLANNED, 0L)
                Reminders.dismiss(context, tid, planned)
                Reminders.later(context, tid, planned, app.prefs.snoozeMin, 1)
            }
        }
    }
}

/** Après un redémarrage ou un changement d'heure : reprogramme le prochain rappel. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.reschedule(context)
        Reminders.scheduleDaily(context)
        val app = context.applicationContext as MedificheApp
        if (app.prefs.emergencyOnLock) EmergencyCard.show(context)
    }
}
