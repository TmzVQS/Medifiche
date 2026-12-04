package app.medifiche

import android.app.Application
import app.medifiche.data.Backup
import app.medifiche.data.Bdpm
import app.medifiche.data.Db
import app.medifiche.data.Prefs
import app.medifiche.data.Repo
import app.medifiche.reminders.EmergencyCard
import app.medifiche.reminders.Reminders
import app.medifiche.report.Pdf
import app.medifiche.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MedificheApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var prefs: Prefs; private set
    lateinit var db: Db; private set
    lateinit var repo: Repo; private set
    lateinit var bdpm: Bdpm; private set
    lateinit var pdf: Pdf; private set
    lateinit var updater: Updater; private set
    lateinit var backup: Backup; private set

    private var refreshJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = Db(this)
        repo = Repo(db, prefs) { refreshSoon() }
        bdpm = Bdpm(this, prefs)
        pdf = Pdf(this)
        updater = Updater(this)
        backup = Backup(this, prefs, db) { repo.changed() }
        Reminders.channels(this)
        Reminders.scheduleDaily(this)
        scope.launch {
            Reminders.reschedule(this@MedificheApp)
            Reminders.dailyCheck(this@MedificheApp)
            EmergencyCard.show(this@MedificheApp)
            backup.autoIfDue()
        }
        scope.launch { if (prefs.autoCheckUpdates) updater.check() }
    }

    /** Après un changement : prochain rappel et fiche d'urgence à jour (regroupés). */
    private fun refreshSoon() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(300)
            Reminders.reschedule(this@MedificheApp)
            EmergencyCard.show(this@MedificheApp)
        }
    }
}
