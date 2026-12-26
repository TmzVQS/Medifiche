package app.medifiche.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Réglages de l'appli (privés au téléphone ; repris dans les sauvegardes chiffrées). */
class Prefs(context: Context, name: String = "medifiche") {
    private val sp: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** Personne affichée. */
    private val _person = MutableStateFlow(sp.getLong("person", 0L))
    val person: StateFlow<Long> = _person.asStateFlow()
    fun setPerson(id: Long) { sp.edit { putLong("person", id) }; _person.value = id }

    /** 0 = comme le système, 1 = clair, 2 = sombre. */
    private val _theme = MutableStateFlow(sp.getInt("theme", 0))
    val theme: StateFlow<Int> = _theme.asStateFlow()
    fun setTheme(v: Int) { sp.edit { putInt("theme", v) }; _theme.value = v }

    var onboarded by bool("onboarded", false)

    // --- Rappels ---
    var remindersOn by bool("reminders_on", true)
    var snoozeMin by int("snooze_min", 15)
    /** Rappel répété si la prise n'est pas notée (minutes, 0 = non). */
    var repeatMin by int("repeat_min", 30)
    /** Les prises prévues jusqu'à cet instant ont déjà été rappelées (0 = jamais vérifié). */
    var remindedUntil by long("reminded_until", 0L)
    /** Rappels repoussés ou à répéter : « traitement:prise prévue:heure de sonnerie:numéro » (repris après un redémarrage). */
    var pendingReminders: Set<String>
        get() = sp.getStringSet("pending_reminders", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("pending_reminders", v) }
    var stockAlerts by bool("stock_alerts", true)
    var expiryAlerts by bool("expiry_alerts", true)
    var vaccineAlerts by bool("vaccine_alerts", true)
    var visitAlerts by bool("visit_alerts", true)
    /** Jour (AAAA-MM-JJ) de la dernière vérification quotidienne (stock, péremptions…). */
    var lastDailyCheck by string("last_daily_check")
    /** Alertes déjà envoyées (clés), pour ne pas répéter la même chaque jour. */
    var sentAlerts: Set<String>
        get() = sp.getStringSet("sent_alerts", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("sent_alerts", v) }

    // --- Fiche d'urgence ---
    var emergencyOnLock by bool("emergency_lock", false)
    var emergencyPerson by long("emergency_person", 0L)

    // --- Verrouillage ---
    var lockApp by bool("lock_app", false)

    // --- Base des médicaments ---
    var bdpmDate by long("bdpm_date", 0L)
    var bdpmTry by long("bdpm_try", 0L)
    var bdpmCount by int("bdpm_count", 0)

    /** Ruptures et informations de sécurité : dernière mise à jour, dernier essai, automatique ou non. */
    var newsDate by long("news_date", 0L)
    var newsTry by long("news_try", 0L)
    var newsAuto by bool("news_auto", true)
    var newsAlerts by bool("news_alerts", true)
    var followAlerts by bool("follow_alerts", true)
    var preventionAlerts by bool("prevention_alerts", true)

    // --- Analyses de sang : dossier choisi (lecture seule) et documents déjà traités ---
    var labFolder by string("lab_folder")
    var labFolderName by string("lab_folder_name")
    var labSeen: Set<String>
        get() = sp.getStringSet("lab_seen", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("lab_seen", v) }

    // --- Prévenir un proche (SMS) ---
    var careOn by bool("care_on", false)
    var careName by string("care_name")
    var carePhone by string("care_phone")
    var careDelay by int("care_delay", 60)
    var careDrug by bool("care_drug", false)
    /** Seules les prises prévues après cet instant sont surveillées. */
    var careSince by long("care_since", 0L)
    var careLast by string("care_last")
    /** Ce qui a déjà été envoyé (SMS, rappels de tension), pour ne jamais le faire deux fois. */
    var momentsDone: Set<String>
        get() = sp.getStringSet("moments_done", emptySet()) ?: emptySet()
        set(v) = sp.edit(commit = true) { putStringSet("moments_done", v) }

    // --- Voyage ---
    var travelFrom by string("travel_from")
    var travelTo by string("travel_to")
    var travelShift by int("travel_shift", 0)
    var travelChecks: Set<String>
        get() = sp.getStringSet("travel_checks", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("travel_checks", v) }

    // --- Health Connect ---
    var healthOn by bool("health_on", false)
    var healthPerson by long("health_person", 0L)
    var healthLast by long("health_last", 0L)
    var healthSeen: Set<String>
        get() = sp.getStringSet("health_seen", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("health_seen", v) }

    /** « Tout effacer » : ce qui parle de la personne disparaît aussi des réglages. */
    fun forget() {
        careOn = false; careName = ""; carePhone = ""; careLast = ""
        healthOn = false; healthPerson = 0; healthLast = 0; healthSeen = emptySet()
        travelFrom = ""; travelTo = ""; travelShift = 0; travelChecks = emptySet()
        momentsDone = emptySet()
    }

    // --- Mises à jour ---
    var autoCheckUpdates by bool("auto_updates", true)

    // --- Sauvegarde ---
    var backupSecret by string("backup_secret")
    var backupFolder by string("backup_folder")
    var backupFolderName by string("backup_folder_name")
    var backupAuto by bool("backup_auto", true)
    var backupLast by long("backup_last", 0L)
    var backupLastWhere by string("backup_last_where")
    var backupError by string("backup_error")

    /** Réglages repris dans une sauvegarde (pas les secrets ni les dossiers propres à ce téléphone). */
    private val portable = listOf(
        "theme", "reminders_on", "snooze_min", "repeat_min", "stock_alerts", "expiry_alerts", "vaccine_alerts", "visit_alerts",
        "emergency_lock", "emergency_person", "lock_app", "person", "onboarded",
        "news_auto", "news_alerts", "follow_alerts", "prevention_alerts",
        // Le SMS à un proche doit être réactivé à la main sur un nouveau téléphone (l'autorisation n'y est pas)
        "care_name", "care_phone", "care_delay", "care_drug",
    )

    fun exportJson(): String {
        val o = JSONObject()
        for (k in portable) sp.all[k]?.let { o.put(k, it) }
        return o.toString()
    }

    fun importJson(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        sp.edit {
            for (k in portable) if (o.has(k)) when (val v = o.get(k)) {
                is Boolean -> putBoolean(k, v)
                is Int -> if (k == "person" || k == "emergency_person") putLong(k, v.toLong()) else putInt(k, v)
                is Long -> putLong(k, v)
                is String -> putString(k, v)
            }
        }
        _theme.value = sp.getInt("theme", 0)
        _person.value = sp.getLong("person", 0L)
    }

    private fun bool(key: String, def: Boolean) = object : ReadWriteProperty<Any, Boolean> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getBoolean(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Boolean) = sp.edit { putBoolean(key, value) }
    }
    private fun int(key: String, def: Int) = object : ReadWriteProperty<Any, Int> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getInt(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Int) = sp.edit { putInt(key, value) }
    }
    private fun long(key: String, def: Long) = object : ReadWriteProperty<Any, Long> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getLong(key, def)
        override fun setValue(thisRef: Any, property: KProperty<*>, value: Long) = sp.edit { putLong(key, value) }
    }
    private fun string(key: String) = object : ReadWriteProperty<Any, String> {
        override fun getValue(thisRef: Any, property: KProperty<*>) = sp.getString(key, "") ?: ""
        override fun setValue(thisRef: Any, property: KProperty<*>, value: String) = sp.edit { putString(key, value) }
    }
}
