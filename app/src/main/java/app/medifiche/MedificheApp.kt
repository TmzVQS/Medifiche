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
            Reminders.sync(this@MedificheApp)
            Reminders.dailyCheck(this@MedificheApp)
            EmergencyCard.show(this@MedificheApp)
        }
    }

    /** L'appli passe au premier plan : le réseau et la sauvegarde attendent ce moment, pas chaque réveil pour un rappel. */
    fun onVisible() {
        if (prefs.autoCheckUpdates) updater.checkIfDue()
        scope.launch {
            Reminders.sync(this@MedificheApp)
            backup.autoIfDue()
        }
    }

    /** Après un changement : prochain rappel et fiche d'urgence à jour (regroupés). */
    private fun refreshSoon() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(300)
            // Un traitement ajouté l'après-midi ne doit pas réclamer la prise du matin
            Reminders.sync(this@MedificheApp, window = 5 * 60_000L)
            Reminders.clean(this@MedificheApp)
            EmergencyCard.show(this@MedificheApp)
        }
    }
}
