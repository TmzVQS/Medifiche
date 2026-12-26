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
import app.medifiche.data.Documents
import app.medifiche.data.Fmt
import app.medifiche.data.Intake
import app.medifiche.data.IntakeStatus
import app.medifiche.data.Treatment
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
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
        treatments.filter { it.remind }.mapNotNull { it.nextAfter(after) }.minOrNull()

    /** Un redémarrage, une alarme retardée par Android… : on rattrape au plus les prises des 12 dernières heures. */
    private const val CATCH_UP_MS = 12 * 3600_000L
    private val lock = Any()

    /**
     * Rappelle les prises arrivées à leur heure et pas encore rappelées, puis programme la suivante.
     * Après une longue coupure, seule la dernière prise de chaque traitement est rappelée (pas deux doses d'un coup).
     * [window] : jusqu'où remonter.
     */
    fun sync(context: Context, window: Long = CATCH_UP_MS) = synchronized(lock) {
        val app = context.applicationContext as MedificheApp
        val now = System.currentTimeMillis()
        val until = app.prefs.remindedUntil
        // Première fois, ou horloge du téléphone reculée : on repart d'ici
        val from = if (until == 0L || until > now) now else maxOf(until, now - window)
        if (app.prefs.remindersOn && from < now) {
            val zone = ZoneId.systemDefault()
            val first = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
            val last = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            generateSequence(first) { d -> d.plusDays(1).takeIf { !it.isAfter(last) } }
                .flatMap { app.repo.slots(it, null) }
                .filter { it.treatment.remind && it.plannedMs > from && it.plannedMs <= now }
                .groupBy { it.treatment.id }.values.map { l -> l.maxBy { it.plannedMs } }
                .filter { it.intake == null }
                .forEach { notifyDose(context, it.treatment, it.plannedMs, it.dose.qty, 0) }
        }
        app.prefs.remindedUntil = now
        reschedule(context)
        runCatching { NextDoseWidget.refresh(context) }
    }

    /** Après un redémarrage, Android a oublié les alarmes : rappels repoussés et répétitions compris. */
    fun restoreLater(context: Context) = synchronized(lock) {
        val app = context.applicationContext as MedificheApp
        val now = System.currentTimeMillis()
        val list = app.prefs.pendingReminders
        app.prefs.pendingReminders = emptySet()
        for (e in list) {
            val p = e.split(':').mapNotNull { it.toLongOrNull() }
            if (p.size != 4 || p[2] < now - CATCH_UP_MS) continue
            laterAt(context, p[0], p[1], maxOf(p[2], now + 5_000), p[3].toInt())
        }
    }

    /** Quantité prévue d'un traitement pour une prise donnée ; null si elle n'est plus prévue. */
    fun qtyAt(t: Treatment, planned: Long): Double? {
        val day = Instant.ofEpochMilli(planned).atZone(ZoneId.systemDefault()).toLocalDate()
        return t.occurrences(day.atStartOfDay(), day.plusDays(1).atStartOfDay()).firstOrNull { ms(it.first) == planned }?.second?.qty
    }

    /** Cette prise est-elle déjà notée (même si l'heure du traitement a changé depuis) ? */
    fun isNoted(app: MedificheApp, treatmentId: Long, planned: Long): Boolean {
        if (app.db.intakeAt(treatmentId, planned) != null) return true
        val day = Instant.ofEpochMilli(planned).atZone(ZoneId.systemDefault()).toLocalDate()
        return app.repo.slots(day, null).any { it.treatment.id == treatmentId && it.plannedMs == planned && it.intake != null }
    }

    /** Programme l'alarme de la prochaine prise (à appeler après chaque changement). */
    fun reschedule(context: Context) {
        val app = context.applicationContext as MedificheApp
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, 1, Intent(context, ReminderReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if (!app.prefs.remindersOn) return
        val treatments = app.db.treatments(withArchived = false)
        val now = System.currentTimeMillis()
        var next = nextDue(treatments, LocalDateTime.now()) ?: return
        // Nuit du passage à l'heure d'hiver : une heure déjà passée revient, on ne la reprogramme pas en boucle
        while (ms(next) <= now) next = nextDue(treatments, next) ?: return
        setExact(am, ms(next), pi)
    }

    private fun setExact(am: AlarmManager, at: Long, pi: PendingIntent) {
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Un numéro par prise : unique pour 200 traitements sur une semaine. */
    fun slotCode(treatmentId: Long, planned: Long) = (Math.floorMod(treatmentId, 200L) * 10_080 + Math.floorMod(planned / 60_000, 10_080L)).toInt()
    /** Numéro utilisé jusqu'à la version 1.0.5 : pour retirer une notification affichée avant la mise à jour. */
    private fun oldId(treatmentId: Long, planned: Long) = 1000 + ((treatmentId * 31 + planned / 60_000) % Int.MAX_VALUE).toInt() % 1_000_000

    /** Re-sonne pour une prise précise (plus tard, ou rappel si rien n'a été noté). */
    fun later(context: Context, treatmentId: Long, planned: Long, inMinutes: Int, count: Int) =
        laterAt(context, treatmentId, planned, System.currentTimeMillis() + inMinutes * 60_000L, count)

    internal fun forget(app: MedificheApp, treatmentId: Long, planned: Long) {
        val kept = app.prefs.pendingReminders.filterNot { it.startsWith("$treatmentId:$planned:") }.toSet()
        if (kept.size != app.prefs.pendingReminders.size) app.prefs.pendingReminders = kept
    }

    private fun laterAt(context: Context, treatmentId: Long, planned: Long, at: Long, count: Int): Unit = synchronized(lock) {
        val app = context.applicationContext as MedificheApp
        forget(app, treatmentId, planned)
        app.prefs.pendingReminders += "$treatmentId:$planned:$at:$count"
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_RENOTIFY)
            .putExtra(EXTRA_TREATMENT, treatmentId).putExtra(EXTRA_PLANNED, planned).putExtra(EXTRA_COUNT, count)
        val pi = PendingIntent.getBroadcast(context, slotCode(treatmentId, planned), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        setExact(am, at, pi)
    }

    private fun cancelLater(context: Context, treatmentId: Long, planned: Long): Unit = synchronized(lock) {
        forget(context.applicationContext as MedificheApp, treatmentId, planned)
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, slotCode(treatmentId, planned),
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_RENOTIFY), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        if (pi != null) { am.cancel(pi); pi.cancel() }
    }

    fun notificationId(treatmentId: Long, planned: Long) = 1000 + slotCode(treatmentId, planned)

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
        val text = "${Fmt.units(qty, t.unit)} – prévu à ${Fmt.time(at)}" + when {
            count > 0 -> " (pas encore noté)"
            System.currentTimeMillis() - planned > 15 * 60_000 -> " (rappel en retard)"
            else -> ""
        }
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
        NotificationManagerCompat.from(context).cancel(oldId(treatmentId, planned))
        cancelLater(context, treatmentId, planned)
    }

    /** Retire les rappels affichés qui n'ont plus lieu d'être (prise notée ailleurs, traitement arrêté, supprimé ou modifié). */
    fun clean(context: Context) {
        val app = context.applicationContext as MedificheApp
        val shown = context.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.notification.channelId == CH_DOSES }
        if (shown.isEmpty()) return
        val today = LocalDate.now()
        val keep = listOf(today.minusDays(1), today).flatMap { app.repo.slots(it, null) }.filter { it.intake == null }
            .flatMap { listOf(notificationId(it.treatment.id, it.plannedMs), oldId(it.treatment.id, it.plannedMs)) }.toSet()
        shown.filter { it.id !in keep }.forEach { NotificationManagerCompat.from(context).cancel(it.id) }
    }

    /**
     * Vérification quotidienne : envoie les nouvelles alertes (stock, ordonnance, péremption, vaccin, rendez-vous).
     * Jamais la nuit : une boîte qui se termine peut attendre le matin. [force] : demandée à la main, tout est renvoyé.
     * Renvoie le nombre d'alertes en cours.
     */
    fun dailyCheck(context: Context, force: Boolean = false): Int {
        val app = context.applicationContext as MedificheApp
        val today = LocalDate.now().toString()
        if (!force && (app.prefs.lastDailyCheck == today || LocalTime.now().hour !in 8..21 || !canNotify(context))) return 0
        app.prefs.lastDailyCheck = today
        val alerts = app.repo.alerts()
        val sent = app.prefs.sentAlerts
        val wanted = alerts.filter { a ->
            when (a.key.substringBefore(':')) {
                "stock", "ordo" -> app.prefs.stockAlerts
                "perime", "bientot" -> app.prefs.expiryAlerts
                "vaccin" -> app.prefs.vaccineAlerts
                "rdv" -> app.prefs.visitAlerts
                "rupture", "info" -> app.prefs.newsAlerts
                "ressenti" -> app.prefs.followAlerts
                "prev" -> app.prefs.preventionAlerts
                else -> true
            }
        }
        val fresh = if (force) wanted else wanted.filter { it.key !in sent }
        // On garde la mémoire des alertes encore actives seulement (une alerte qui revient sera renvoyée)
        app.prefs.sentAlerts = (sent intersect alerts.map { it.key }.toSet()) + fresh.map { it.key }
        if (fresh.isEmpty() || !canNotify(context)) return wanted.size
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
        return wanted.size
    }

    fun scheduleDaily(context: Context) {
        val req = PeriodicWorkRequestBuilder<DailyWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("controle", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MedificheApp
        // Les ruptures d'abord : la vérification du jour en parle aussitôt
        app.bdpm.newsIfDue()
        Reminders.dailyCheck(applicationContext)
        Reminders.sync(applicationContext)
        Moments.sync(applicationContext)
        runCatching { Documents.prune(applicationContext, app.db) }
        (applicationContext as MedificheApp).backup.autoIfDue()
        // En dernier : le plus long, rien d'autre ne doit l'attendre
        if (app.bdpm.listIfDue()) app.repo.changed()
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
        when (intent.action) {
            Reminders.ACTION_DUE -> Reminders.sync(context)
            Reminders.ACTION_RENOTIFY -> {
                val tid = intent.getLongExtra(Reminders.EXTRA_TREATMENT, 0L)
                val planned = intent.getLongExtra(Reminders.EXTRA_PLANNED, 0L)
                Reminders.forget(app, tid, planned)
                val t = app.db.treatment(tid) ?: return
                if (t.archived || !app.prefs.remindersOn || Reminders.isNoted(app, tid, planned)) return
                val qty = Reminders.qtyAt(t, planned) ?: return
                Reminders.notifyDose(context, t, planned, qty, intent.getIntExtra(Reminders.EXTRA_COUNT, 1))
            }
            Reminders.ACTION_TAKE, Reminders.ACTION_SKIP -> {
                val tid = intent.getLongExtra(Reminders.EXTRA_TREATMENT, 0L)
                val planned = intent.getLongExtra(Reminders.EXTRA_PLANNED, 0L)
                val t = app.db.treatment(tid)
                if (t != null) {
                    val qty = Reminders.qtyAt(t, planned) ?: t.doses.firstOrNull()?.qty ?: 1.0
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

/** Après un redémarrage, une mise à jour ou un changement d'heure : rappels manqués, puis le prochain. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending: PendingResult? = goAsync()
        Thread {
            try {
                Reminders.restoreLater(context)
                Reminders.sync(context)
                Moments.sync(context)
                Reminders.scheduleDaily(context)
                val app = context.applicationContext as MedificheApp
                if (app.prefs.emergencyOnLock) EmergencyCard.show(context)
            } finally { pending?.finish() }
        }.start()
    }
}
