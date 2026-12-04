package app.medifiche.reminders

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.medifiche.EmergencyActivity
import app.medifiche.MedificheApp
import app.medifiche.R
import app.medifiche.data.Fmt
import app.medifiche.data.Person
import app.medifiche.data.Treatment
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.LocalDate

/**
 * Fiche d'urgence : les informations vitales (allergies, groupe sanguin, traitements, contact)
 * lisibles par les secours sans déverrouiller le téléphone, via une notification discrète.
 */
object EmergencyCard {
    private const val ID = 7

    fun lines(p: Person, treatments: List<Treatment>): List<Pair<String, String>> = buildList {
        val who = buildString {
            append(p.name)
            p.birth?.let { append(", né${if (p.sex == "F") "e" else if (p.sex == "H") "" else "(e)"} le ${Fmt.date(it)} (${p.age} ans)") }
        }
        add("Nom" to who)
        if (p.bloodGroup.isNotBlank()) add("Groupe sanguin" to p.bloodGroup)
        add("Allergies" to p.allergyList.joinToString(", ").ifEmpty { "Aucune connue" })
        if (p.conditionList.isNotEmpty()) add("Antécédents" to p.conditionList.joinToString(", "))
        val today = LocalDate.now()
        val current = treatments.filter { it.personId == p.id && it.activeOn(today) }
        if (current.isNotEmpty()) add("Traitements" to current.joinToString(", ") { it.name })
        if (p.emergencyPhone.isNotBlank() || p.emergencyName.isNotBlank())
            add("Contact d'urgence" to listOf(p.emergencyName, p.emergencyPhone).filter { it.isNotBlank() }.joinToString(" – "))
        if (p.doctorName.isNotBlank() || p.doctorPhone.isNotBlank())
            add("Médecin traitant" to listOf(p.doctorName, p.doctorPhone).filter { it.isNotBlank() }.joinToString(" – "))
        when (p.organDonor) { 1 -> add("Don d'organes" to "Oui"); 2 -> add("Don d'organes" to "Non") }
        if (p.weightKg != null) add("Poids" to "${Fmt.num(p.weightKg, 0)} kg")
    }

    fun text(p: Person, treatments: List<Treatment>) =
        "FICHE D'URGENCE\n" + lines(p, treatments).joinToString("\n") { (k, v) -> "$k : $v" }

    fun qr(text: String, size: Int = 720): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    fun person(context: Context): Person? {
        val app = context.applicationContext as MedificheApp
        val all = app.db.persons()
        return all.firstOrNull { it.id == app.prefs.emergencyPerson } ?: all.firstOrNull()
    }

    /** Affiche (ou met à jour) la notification visible sur l'écran verrouillé. */
    fun show(context: Context) {
        val app = context.applicationContext as MedificheApp
        if (!app.prefs.emergencyOnLock || !Reminders.canNotify(context)) return hide(context)
        val p = person(context) ?: return hide(context)
        val ls = lines(p, app.db.treatments(p.id, withArchived = false))
        val short = ls.filter { it.first in setOf("Allergies", "Groupe sanguin", "Contact d'urgence") }
            .joinToString(" · ") { (k, v) -> "$k : $v" }
        val open = PendingIntent.getActivity(context, 3, Intent(context, EmergencyActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, Reminders.CH_EMERGENCY)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Fiche d'urgence – ${p.name}")
            .setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().bigText(ls.joinToString("\n") { (k, v) -> "$k : $v" }))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try { NotificationManagerCompat.from(context).notify(ID, n) } catch (_: SecurityException) {}
    }

    fun hide(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
