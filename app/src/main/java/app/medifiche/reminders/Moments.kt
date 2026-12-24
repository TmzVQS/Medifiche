package app.medifiche.reminders

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.medifiche.MainActivity
import app.medifiche.MedificheApp
import app.medifiche.R
import app.medifiche.data.DoseSlot
import app.medifiche.data.Fmt
import app.medifiche.data.Follow
import app.medifiche.data.Guide
import app.medifiche.data.GuideStats
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Les autres instants attendus, sur une seule alarme (aucune s'il n'y en a pas) : prévenir un proche d'une prise importante
 * pas notée, et rappeler les mesures d'un relevé de tension en cours.
 */
object Moments {
    private const val ACTION = "app.medifiche.MOMENT"
    /** Téléphone éteint : un SMS parti des heures plus tard inquiéterait pour rien. */
    private const val CARE_LATE_MS = 3 * 3600_000L
    private const val BP_LATE_MS = 2 * 3600_000L
    val BP_MORNING: LocalTime = LocalTime.of(7, 30)
    val BP_EVENING: LocalTime = LocalTime.of(21, 0)
    private val lock = Any()

    fun canSms(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    fun smsAllowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private class Moment(val key: String, val at: Long, val late: Long, val run: (Context) -> Unit)

    /** Tout ce qui est attendu entre hier et après-demain. */
    private fun list(app: MedificheApp): List<Moment> {
        val out = ArrayList<Moment>()
        val today = LocalDate.now()
        val p = app.prefs
        if (p.careOn && p.carePhone.isNotBlank()) {
            val imp = app.db.important()
            if (imp.isNotEmpty()) for (d in listOf(today.minusDays(1), today, today.plusDays(1))) for (s in app.repo.slots(d, null))
                if (s.treatment.id in imp && s.intake == null && s.plannedMs >= p.careSince)
                    out += Moment("sms:${s.treatment.id}:${s.plannedMs}", s.plannedMs + p.careDelay * 60_000L, CARE_LATE_MS) { sendSms(it, s) }
        }
        if (p.followAlerts) for (f in app.db.follows()) {
            if (f.kind != Guide.BP.key || f.end != null || f.start.plusDays(GuideStats.BP_DAYS - 1L).isBefore(today)) continue
            val from = ms(f.start.atStartOfDay())
            val bp = GuideStats.bp(app.db.entries(f.personId, from), f.start)
            for (s in bp.slots) if (s.readings.size < 3) out += Moment("bp:${f.id}:${s.day}:${s.evening}", ms(s.day.atTime(if (s.evening) BP_EVENING else BP_MORNING)), BP_LATE_MS) { bpReminder(it, f, s.evening) }
        }
        return out
    }

    /** Fait ce qui est arrivé à son heure, puis programme la suite. */
    fun sync(context: Context): Unit = synchronized(lock) {
        val app = context.applicationContext as MedificheApp
        val now = System.currentTimeMillis()
        val done = app.prefs.momentsDone
        val all = list(app)
        for (m in all) if (m.at <= now && now - m.at <= m.late && m.key !in done) {
            // Noté avant de partir : jamais deux fois, même si l'appli s'arrête juste après
            app.prefs.momentsDone += m.key
            runCatching { m.run(context) }.onFailure { Log.w("Medifiche", "moment", it) }
        }
        // Mémoire des 3 derniers jours seulement
        val old = now - 3 * 24 * 3600_000L
        val kept = app.prefs.momentsDone.filter { k -> if (k.startsWith("sms:")) (k.substringAfterLast(':').toLongOrNull() ?: 0) > old else runCatching { LocalDate.parse(k.split(':')[2]).isAfter(LocalDate.now().minusDays(4)) }.getOrDefault(false) }.toSet()
        if (kept.size != app.prefs.momentsDone.size) app.prefs.momentsDone = kept

        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(context, 3, Intent(context, MomentReceiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        val next = all.filter { it.at > now && it.key !in kept }.minOfOrNull { it.at } ?: return
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
    }

    fun syncSoon(context: Context) { Thread { sync(context) }.start() }

    // ------------------------------------------------------------------ SMS à un proche

    fun smsText(person: String, time: LocalTime, drug: String?): String =
        "Médifiche : la prise de ${Fmt.time(time)}${if (drug != null) " ($drug)" else ""} de $person n'est pas notée. C'est peut-être un simple oubli de le noter. Message automatique."

    private fun sendSms(context: Context, s: DoseSlot) {
        val app = context.applicationContext as MedificheApp
        val who = app.repo.person(s.treatment.personId)?.name ?: return
        send(context, app.prefs.carePhone, smsText(who, s.at.toLocalTime(), s.treatment.name.takeIf { app.prefs.careDrug }))
    }

    fun send(context: Context, phone: String, text: String) {
        val app = context.applicationContext as MedificheApp
        val at = Fmt.dateTime(LocalDateTime.now())
        if (!smsAllowed(context)) { app.prefs.careLast = "$at : pas envoyé, l'autorisation SMS a été retirée."; warn(context); return }
        val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
        val parts = sms.divideMessage(text)
        val sent = PendingIntent.getBroadcast(context, 4, Intent(context, MomentReceiver::class.java).setAction(SENT), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        app.prefs.careLast = "$at : envoi en cours…"
        try { sms.sendMultipartTextMessage(phone.filter { it.isDigit() || it == '+' }, null, parts, ArrayList(parts.map { sent }), null) }
        catch (e: Exception) { app.prefs.careLast = "$at : pas envoyé (${e.message ?: "erreur"})."; warn(context) }
    }

    const val SENT = "app.medifiche.SMS_SENT"

    internal fun smsResult(context: Context, code: Int) {
        val app = context.applicationContext as MedificheApp
        val at = Fmt.dateTime(LocalDateTime.now())
        app.prefs.careLast = if (code == Activity.RESULT_OK) "$at : SMS envoyé." else "$at : le SMS n'est pas parti (pas de réseau ou de carte SIM ?)."
        if (code != Activity.RESULT_OK) warn(context)
    }

    private fun warn(context: Context) = notify(context, 21, "SMS non envoyé", "Le proche à prévenir n'a pas reçu le message. Voir Réglages › Prévenir un proche.")

    private fun bpReminder(context: Context, f: Follow, evening: Boolean) {
        val app = context.applicationContext as MedificheApp
        val who = app.db.persons().let { l -> if (l.size > 1) l.firstOrNull { it.id == f.personId }?.name?.let { " de $it" } else null }.orEmpty()
        notify(context, 22, "Tension$who : 3 mesures ${if (evening) "ce soir" else "ce matin"}",
            if (evening) "Assis, au calme, avant de vous coucher." else "Assis, au calme, avant le petit-déjeuner et les médicaments.")
    }

    private fun notify(context: Context, id: Int, title: String, text: String) {
        if (!Reminders.canNotify(context)) return
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, Reminders.CH_ALERTS).setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) {}
    }

    /** Heure d'une prise en clair, pour les tests et le widget. */
    fun timeOf(ms: Long): LocalTime = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
}

class MomentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Moments.SENT) { Moments.smsResult(context, resultCode); return }
        val pending: PendingResult? = goAsync()
        Thread { try { Moments.sync(context) } finally { pending?.finish() } }.start()
    }
}
