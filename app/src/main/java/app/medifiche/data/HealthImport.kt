package app.medifiche.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.reflect.KClass

/** Reprend dans le journal la tension, le poids, le sommeil… notés par d'autres applis dans Health Connect. Lecture seule. */
class HealthImport(private val context: Context, private val prefs: Prefs, private val repo: Repo) {
    val available: Boolean get() = runCatching { HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE }.getOrDefault(false)
    private val types: List<KClass<out Record>> = listOf(BloodPressureRecord::class, WeightRecord::class, SleepSessionRecord::class, RestingHeartRateRecord::class, BodyTemperatureRecord::class)
    val permissions: Set<String> = types.map { HealthPermission.getReadPermission(it) }.toSet()
    private val mutex = Mutex()

    suspend fun granted(): Set<String> = if (!available) emptySet() else runCatching { HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions() intersect permissions }.getOrDefault(emptySet())

    /** Une valeur trouvée dans Health Connect. */
    data class Item(val uid: String, val entry: Entry, /** Fin, pour le sommeil : deux applis notent souvent la même nuit. */ val end: Long = entry.time)

    /** Au plus une fois par heure, quand l'appli s'ouvre. */
    suspend fun ifDue() { if (prefs.healthOn && System.currentTimeMillis() - prefs.healthLast !in 0 until 3600_000L) runCatching { run() } }

    /** Renvoie le nombre de lignes ajoutées au journal ; null si rien n'a pu être lu. */
    suspend fun run(): Int? = mutex.withLock {
        val ok = granted()
        val person = repo.person(prefs.healthPerson) ?: return null
        if (ok.isEmpty()) return null
        val client = HealthConnectClient.getOrCreate(context)
        val now = Instant.now()
        // Une montre envoie parfois ses mesures avec quelques jours de retard
        val from = if (prefs.healthLast == 0L) now.minus(30, ChronoUnit.DAYS) else Instant.ofEpochMilli(prefs.healthLast).minus(7, ChronoUnit.DAYS).coerceAtLeast(now.minus(30, ChronoUnit.DAYS))
        val items = ArrayList<Item>()
        fun add(r: Record, t: Instant, m: Measure, v: Double, v2: Double? = null, end: Instant = t) {
            items += Item(r.metadata.id, Entry(personId = person.id, time = t.toEpochMilli(), kind = EntryKind.MEASURE, name = m.key, value = v, value2 = v2, note = NOTE), end.toEpochMilli())
        }
        for (type in types) if (HealthPermission.getReadPermission(type) in ok) {
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(from, now), pageToken = token))
                for (r in page.records) when (r) {
                    is BloodPressureRecord -> add(r, r.time, Measure.BP, r.systolic.inMillimetersOfMercury, r.diastolic.inMillimetersOfMercury)
                    is WeightRecord -> add(r, r.time, Measure.WEIGHT, r.weight.inKilograms)
                    is RestingHeartRateRecord -> add(r, r.time, Measure.PULSE, r.beatsPerMinute.toDouble())
                    is BodyTemperatureRecord -> add(r, r.time, Measure.TEMP, r.temperature.inCelsius)
                    is SleepSessionRecord -> {
                        val awake = r.stages.filter { it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE || it.stage == SleepSessionRecord.STAGE_TYPE_OUT_OF_BED || it.stage == SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED }
                            .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                        val min = Duration.between(r.startTime, r.endTime).toMinutes() - awake
                        // Noté au réveil : la nuit de lundi à mardi compte pour mardi
                        if (min >= 60) items += Item(r.metadata.id, Entry(personId = person.id, time = r.endTime.toEpochMilli(), kind = EntryKind.MEASURE, name = Measure.SLEEP.key, value = Math.round(min / 6.0) / 10.0, note = NOTE), r.startTime.toEpochMilli())
                    }
                    else -> Unit
                }
                token = page.pageToken
            } while (!token.isNullOrEmpty())
        }
        val seen = prefs.healthSeen
        val fresh = pick(items, repo.db.entries(person.id, from.toEpochMilli() - 86_400_000L), seen)
        if (fresh.isNotEmpty()) repo.write { bulk { fresh.forEach { save(it.entry) } } }
        // Déjà vu : une ligne effacée du journal ne revient pas
        prefs.healthSeen = items.map { it.uid }.toSet()
        prefs.healthLast = System.currentTimeMillis()
        fresh.size
    }

    companion object {
        const val NOTE = "Health Connect"

        /** Ce qui manque au journal : ni déjà vu, ni déjà noté à la main, ni en double entre deux applis. */
        fun pick(items: List<Item>, have: List<Entry>, seen: Set<String>): List<Item> {
            val out = ArrayList<Item>()
            // Les plus longues nuits d'abord : on garde la plus complète de deux notations de la même nuit
            for (i in items.sortedWith(compareByDescending<Item> { if (it.entry.name == Measure.SLEEP.key) it.entry.value else 0.0 }.thenBy { it.entry.time })) {
                if (i.uid in seen) continue
                val e = i.entry
                fun same(o: Entry, end: Long) = o.name == e.name && o.kind == e.kind && if (e.name == Measure.SLEEP.key)
                    minOf(o.time, end) < maxOf(e.time, i.end) && minOf(e.time, i.end) < maxOf(o.time, end)
                    else abs(o.time - e.time) < 120_000 && abs((o.value ?: 0.0) - (e.value ?: 0.0)) < 0.5
                if (have.any { o -> same(o, o.time - ((o.value ?: 0.0) * 3600_000).toLong()) } || out.any { same(it.entry, it.end) }) continue
                out += i
            }
            return out.sortedBy { it.entry.time }
        }
    }
}
