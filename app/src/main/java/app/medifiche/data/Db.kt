package app.medifiche.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/** Base locale, uniquement sur le téléphone : famille, traitements, prises, journal, vaccins, pharmacie, rendez-vous. */
class Db(context: Context, name: String? = "medifiche.db") : SQLiteOpenHelper(context, name, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) = createSchema(db)

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(false) }

    companion object {
        const val VERSION = 1
        val TABLES = listOf("persons", "treatments", "intakes", "entries", "vaccines", "pharmacy", "visits")

        fun createSchema(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE persons (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, birth TEXT, sex TEXT, blood TEXT, " +
                    "weight REAL, height REAL, allergies TEXT, conditions TEXT, notes TEXT, doctor_name TEXT, doctor_phone TEXT, " +
                    "doctor_email TEXT, emergency_name TEXT, emergency_phone TEXT, organ_donor INTEGER, ssn TEXT, color INTEGER)"
            )
            db.execSQL(
                "CREATE TABLE treatments (id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL, name TEXT NOT NULL, cis TEXT, cip13 TEXT, " +
                    "substances TEXT, form TEXT, unit TEXT, doses TEXT, day_mode TEXT, weekdays INTEGER, every_n INTEGER, as_needed INTEGER, " +
                    "max_per_day INTEGER, start TEXT, end_day TEXT, stock REAL, per_box INTEGER, alert_days INTEGER, reason TEXT, prescriber TEXT, " +
                    "notes TEXT, prescription_end TEXT, remind INTEGER, archived INTEGER)"
            )
            db.execSQL(
                "CREATE TABLE intakes (id INTEGER PRIMARY KEY AUTOINCREMENT, treatment INTEGER NOT NULL, person INTEGER NOT NULL, planned INTEGER NOT NULL, " +
                    "time INTEGER NOT NULL, status TEXT NOT NULL, qty REAL NOT NULL, note TEXT)"
            )
            db.execSQL("CREATE INDEX intakes_time ON intakes (person, time)")
            db.execSQL("CREATE INDEX intakes_planned ON intakes (treatment, planned)")
            db.execSQL(
                "CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL, time INTEGER NOT NULL, kind TEXT NOT NULL, " +
                    "name TEXT NOT NULL, intensity INTEGER, value REAL, value2 REAL, duration INTEGER, areas TEXT, triggers TEXT, note TEXT)"
            )
            db.execSQL("CREATE INDEX entries_time ON entries (person, time)")
            db.execSQL(
                "CREATE TABLE vaccines (id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL, name TEXT NOT NULL, date TEXT NOT NULL, " +
                    "lot TEXT, next_due TEXT, notes TEXT)"
            )
            db.execSQL(
                "CREATE TABLE pharmacy (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, cis TEXT, cip13 TEXT, lot TEXT, expiry TEXT, " +
                    "qty INTEGER, opened TEXT, location TEXT, notes TEXT, to_buy INTEGER)"
            )
            db.execSQL(
                "CREATE TABLE visits (id INTEGER PRIMARY KEY AUTOINCREMENT, person INTEGER NOT NULL, date TEXT, doctor TEXT, specialty TEXT, " +
                    "reason TEXT, questions TEXT, since TEXT, outcome TEXT, done INTEGER)"
            )
        }
    }

    // ================================================================== Personnes

    fun persons(): List<Person> = query("SELECT * FROM persons ORDER BY id") { c ->
        Person(
            id = c.long("id"), name = c.str("name"), birth = c.date("birth"), sex = c.str("sex"), bloodGroup = c.str("blood"),
            weightKg = c.dbl("weight"), heightCm = c.dbl("height"), allergies = c.str("allergies"), conditions = c.str("conditions"),
            notes = c.str("notes"), doctorName = c.str("doctor_name"), doctorPhone = c.str("doctor_phone"), doctorEmail = c.str("doctor_email"),
            emergencyName = c.str("emergency_name"), emergencyPhone = c.str("emergency_phone"), organDonor = c.int("organ_donor") ?: 0,
            ssn = c.str("ssn"), color = c.int("color") ?: 0,
        )
    }

    fun save(p: Person): Long = upsert("persons", p.id, ContentValues().apply {
        put("name", p.name.trim()); put("birth", p.birth?.toString()); put("sex", p.sex); put("blood", p.bloodGroup)
        put("weight", p.weightKg); put("height", p.heightCm); put("allergies", p.allergies.trim()); put("conditions", p.conditions.trim())
        put("notes", p.notes.trim()); put("doctor_name", p.doctorName.trim()); put("doctor_phone", p.doctorPhone.trim())
        put("doctor_email", p.doctorEmail.trim()); put("emergency_name", p.emergencyName.trim()); put("emergency_phone", p.emergencyPhone.trim())
        put("organ_donor", p.organDonor); put("ssn", p.ssn.trim()); put("color", p.color)
    })

    /** Efface une personne et tout ce qui la concerne. */
    fun deletePerson(id: Long) = tx {
        for (t in listOf("treatments", "intakes", "entries", "vaccines", "visits")) delete(t, "person = ?", arrayOf(id.toString()))
        delete("persons", "id = ?", arrayOf(id.toString()))
    }

    // ================================================================== Traitements

    private fun treatment(c: Cursor) = Treatment(
        id = c.long("id"), personId = c.long("person"), name = c.str("name"), cis = c.str("cis"), cip13 = c.str("cip13"),
        substances = c.str("substances"), form = c.str("form"), unit = c.str("unit"),
        doses = Treatment.decodeDoses(c.str("doses")),
        dayMode = runCatching { DayMode.valueOf(c.str("day_mode")) }.getOrDefault(DayMode.DAILY),
        weekdays = c.int("weekdays") ?: 127, everyN = c.int("every_n") ?: 2, asNeeded = c.int("as_needed") == 1,
        maxPerDay = c.int("max_per_day") ?: 0, start = c.date("start") ?: LocalDate.now(), end = c.date("end_day"),
        stock = c.dbl("stock"), perBox = c.int("per_box") ?: 0, alertDays = c.int("alert_days") ?: 7,
        reason = c.str("reason"), prescriber = c.str("prescriber"), notes = c.str("notes"),
        prescriptionEnd = c.date("prescription_end"), remind = c.int("remind") != 0, archived = c.int("archived") == 1,
    )

    fun treatments(personId: Long? = null, withArchived: Boolean = true): List<Treatment> {
        val where = buildList {
            if (personId != null) add("person = $personId")
            if (!withArchived) add("archived = 0")
        }.joinToString(" AND ").let { if (it.isEmpty()) "" else "WHERE $it" }
        return query("SELECT * FROM treatments $where ORDER BY archived, as_needed, name COLLATE NOCASE", null, ::treatment)
    }

    fun treatment(id: Long): Treatment? = query("SELECT * FROM treatments WHERE id = ?", arrayOf(id.toString()), ::treatment).firstOrNull()

    fun save(t: Treatment): Long = upsert("treatments", t.id, ContentValues().apply {
        put("person", t.personId); put("name", t.name.trim()); put("cis", t.cis); put("cip13", t.cip13); put("substances", t.substances)
        put("form", t.form); put("unit", t.unit); put("doses", Treatment.encodeDoses(t.doses)); put("day_mode", t.dayMode.name)
        put("weekdays", t.weekdays); put("every_n", t.everyN); put("as_needed", if (t.asNeeded) 1 else 0); put("max_per_day", t.maxPerDay)
        put("start", t.start.toString()); put("end_day", t.end?.toString()); put("stock", t.stock); put("per_box", t.perBox)
        put("alert_days", t.alertDays); put("reason", t.reason.trim()); put("prescriber", t.prescriber.trim()); put("notes", t.notes.trim())
        put("prescription_end", t.prescriptionEnd?.toString()); put("remind", if (t.remind) 1 else 0); put("archived", if (t.archived) 1 else 0)
    })

    fun deleteTreatment(id: Long) = tx {
        delete("intakes", "treatment = ?", arrayOf(id.toString()))
        delete("treatments", "id = ?", arrayOf(id.toString()))
    }

    fun setStock(id: Long, stock: Double?) {
        writableDatabase.update("treatments", ContentValues().apply { put("stock", stock) }, "id = ?", arrayOf(id.toString()))
    }

    // ================================================================== Prises

    private fun intake(c: Cursor) = Intake(
        id = c.long("id"), treatmentId = c.long("treatment"), personId = c.long("person"), planned = c.long("planned"),
        time = c.long("time"), status = runCatching { IntakeStatus.valueOf(c.str("status")) }.getOrDefault(IntakeStatus.TAKEN),
        qty = c.dbl("qty") ?: 1.0, note = c.str("note"),
    )

    /** Prises notées dont l'heure prévue (ou réelle pour « si besoin ») tombe entre [from] et [to]. */
    fun intakes(personId: Long?, from: Long, to: Long): List<Intake> {
        val who = if (personId != null) "person = $personId AND " else ""
        return query(
            "SELECT * FROM intakes WHERE $who((planned > 0 AND planned >= ? AND planned < ?) OR (planned = 0 AND time >= ? AND time < ?)) ORDER BY time",
            arrayOf(from.toString(), to.toString(), from.toString(), to.toString()), ::intake,
        )
    }

    fun intakesOf(treatmentId: Long, from: Long, to: Long): List<Intake> = query(
        "SELECT * FROM intakes WHERE treatment = ? AND ((planned > 0 AND planned >= ? AND planned < ?) OR (planned = 0 AND time >= ? AND time < ?)) ORDER BY time",
        arrayOf(treatmentId.toString(), from.toString(), to.toString(), from.toString(), to.toString()), ::intake,
    )

    fun intakeAt(treatmentId: Long, planned: Long): Intake? = query(
        "SELECT * FROM intakes WHERE treatment = ? AND planned = ?", arrayOf(treatmentId.toString(), planned.toString()), ::intake,
    ).firstOrNull()

    /**
     * Note une prise et met le stock à jour (une prise annulée ou remplacée rend ses unités au stock).
     * Renvoie l'identifiant de la prise.
     */
    fun record(i: Intake): Long {
        var id = 0L
        tx {
            val t = query("SELECT * FROM treatments WHERE id = ?", arrayOf(i.treatmentId.toString()), ::treatment).firstOrNull()
            var stockDelta = 0.0
            if (i.planned > 0) {
                intakeAt(i.treatmentId, i.planned)?.let { old ->
                    if (old.status == IntakeStatus.TAKEN) stockDelta += old.qty
                    delete("intakes", "id = ?", arrayOf(old.id.toString()))
                }
            }
            id = insert("intakes", null, ContentValues().apply {
                put("treatment", i.treatmentId); put("person", i.personId); put("planned", i.planned); put("time", i.time)
                put("status", i.status.name); put("qty", i.qty); put("note", i.note)
            })
            if (i.status == IntakeStatus.TAKEN) stockDelta -= i.qty
            if (t?.stock != null && stockDelta != 0.0) {
                update("treatments", ContentValues().apply { put("stock", (t.stock + stockDelta).coerceAtLeast(0.0)) }, "id = ?", arrayOf(t.id.toString()))
            }
        }
        return id
    }

    /** Annule une prise notée (les unités reviennent dans le stock). */
    fun undoIntake(id: Long) = tx {
        val i = query("SELECT * FROM intakes WHERE id = ?", arrayOf(id.toString()), ::intake).firstOrNull() ?: return@tx
        delete("intakes", "id = ?", arrayOf(id.toString()))
        if (i.status == IntakeStatus.TAKEN) {
            val t = query("SELECT * FROM treatments WHERE id = ?", arrayOf(i.treatmentId.toString()), ::treatment).firstOrNull()
            if (t?.stock != null) update("treatments", ContentValues().apply { put("stock", t.stock + i.qty) }, "id = ?", arrayOf(t.id.toString()))
        }
    }

    // ================================================================== Journal

    private fun entry(c: Cursor) = Entry(
        id = c.long("id"), personId = c.long("person"), time = c.long("time"),
        kind = runCatching { EntryKind.valueOf(c.str("kind")) }.getOrDefault(EntryKind.NOTE), name = c.str("name"),
        intensity = c.int("intensity"), value = c.dbl("value"), value2 = c.dbl("value2"), durationMin = c.int("duration"),
        areas = c.str("areas"), triggers = c.str("triggers"), note = c.str("note"),
    )

    fun entries(personId: Long, from: Long = 0, to: Long = Long.MAX_VALUE): List<Entry> = query(
        "SELECT * FROM entries WHERE person = ? AND time >= ? AND time < ? ORDER BY time DESC",
        arrayOf(personId.toString(), from.toString(), to.toString()), ::entry,
    )

    fun entry(id: Long): Entry? = query("SELECT * FROM entries WHERE id = ?", arrayOf(id.toString()), ::entry).firstOrNull()

    fun save(e: Entry): Long = upsert("entries", e.id, ContentValues().apply {
        put("person", e.personId); put("time", e.time); put("kind", e.kind.name); put("name", e.name.trim())
        put("intensity", e.intensity); put("value", e.value); put("value2", e.value2); put("duration", e.durationMin)
        put("areas", e.areas); put("triggers", e.triggers); put("note", e.note.trim())
    })

    fun deleteEntry(id: Long) { writableDatabase.delete("entries", "id = ?", arrayOf(id.toString())) }

    /** Symptômes déjà notés pour cette personne, les plus fréquents d'abord. */
    fun usedSymptoms(personId: Long): List<String> = query(
        "SELECT name, COUNT(*) n FROM entries WHERE person = ? AND kind = 'SYMPTOM' GROUP BY name ORDER BY n DESC LIMIT 30",
        arrayOf(personId.toString()),
    ) { it.str("name") }

    // ================================================================== Vaccins

    private fun vaccine(c: Cursor) = Vaccine(
        id = c.long("id"), personId = c.long("person"), name = c.str("name"), date = c.date("date") ?: LocalDate.now(),
        lot = c.str("lot"), nextDue = c.date("next_due"), notes = c.str("notes"),
    )

    fun vaccines(personId: Long? = null): List<Vaccine> =
        if (personId == null) query("SELECT * FROM vaccines ORDER BY date DESC", null, ::vaccine)
        else query("SELECT * FROM vaccines WHERE person = ? ORDER BY date DESC", arrayOf(personId.toString()), ::vaccine)

    fun save(v: Vaccine): Long = upsert("vaccines", v.id, ContentValues().apply {
        put("person", v.personId); put("name", v.name.trim()); put("date", v.date.toString()); put("lot", v.lot.trim())
        put("next_due", v.nextDue?.toString()); put("notes", v.notes.trim())
    })

    fun deleteVaccine(id: Long) { writableDatabase.delete("vaccines", "id = ?", arrayOf(id.toString())) }

    // ================================================================== Pharmacie

    private fun item(c: Cursor) = PharmacyItem(
        id = c.long("id"), name = c.str("name"), cis = c.str("cis"), cip13 = c.str("cip13"), lot = c.str("lot"),
        expiry = c.date("expiry"), qty = c.int("qty") ?: 1, opened = c.date("opened"), location = c.str("location"),
        notes = c.str("notes"), toBuy = c.int("to_buy") == 1,
    )

    fun pharmacy(): List<PharmacyItem> = query("SELECT * FROM pharmacy ORDER BY name COLLATE NOCASE, expiry", null, ::item)

    fun save(p: PharmacyItem): Long = upsert("pharmacy", p.id, ContentValues().apply {
        put("name", p.name.trim()); put("cis", p.cis); put("cip13", p.cip13); put("lot", p.lot.trim()); put("expiry", p.expiry?.toString())
        put("qty", p.qty); put("opened", p.opened?.toString()); put("location", p.location.trim()); put("notes", p.notes.trim())
        put("to_buy", if (p.toBuy) 1 else 0)
    })

    fun deleteItem(id: Long) { writableDatabase.delete("pharmacy", "id = ?", arrayOf(id.toString())) }

    // ================================================================== Rendez-vous

    private fun visit(c: Cursor) = Visit(
        id = c.long("id"), personId = c.long("person"),
        date = c.strOrNull("date")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
        doctor = c.str("doctor"), specialty = c.str("specialty"), reason = c.str("reason"), questions = c.str("questions"),
        since = c.date("since") ?: LocalDate.now().minusDays(30), outcome = c.str("outcome"), done = c.int("done") == 1,
    )

    fun visits(personId: Long? = null): List<Visit> =
        if (personId == null) query("SELECT * FROM visits ORDER BY done, date DESC", null, ::visit)
        else query("SELECT * FROM visits WHERE person = ? ORDER BY done, date DESC", arrayOf(personId.toString()), ::visit)

    fun visit(id: Long): Visit? = query("SELECT * FROM visits WHERE id = ?", arrayOf(id.toString()), ::visit).firstOrNull()

    fun save(v: Visit): Long = upsert("visits", v.id, ContentValues().apply {
        put("person", v.personId); put("date", v.date?.toString()); put("doctor", v.doctor.trim()); put("specialty", v.specialty.trim())
        put("reason", v.reason.trim()); put("questions", v.questions.trim()); put("since", v.since.toString())
        put("outcome", v.outcome.trim()); put("done", if (v.done) 1 else 0)
    })

    fun deleteVisit(id: Long) { writableDatabase.delete("visits", "id = ?", arrayOf(id.toString())) }

    // ================================================================== Sauvegarde

    /** Copie complète de la base dans un fichier SQLite à part (contenu d'une sauvegarde). */
    fun exportTo(dest: File) {
        dest.delete()
        SQLiteDatabase.openOrCreateDatabase(dest, null).use { out ->
            createSchema(out)
            out.version = VERSION
            val src = readableDatabase
            out.beginTransaction()
            try {
                for (t in TABLES) src.rawQuery("SELECT * FROM $t", null).use { c -> while (c.moveToNext()) out.insert(t, null, c.values()) }
                out.setTransactionSuccessful()
            } finally { out.endTransaction() }
        }
    }

    /** Remplace toutes les données par celles d'une sauvegarde. Renvoie le nombre de lignes reprises. */
    fun restoreFrom(src: File): Int {
        var n = 0
        SQLiteDatabase.openDatabase(src.path, null, SQLiteDatabase.OPEN_READONLY).use { inp ->
            val tables = inp.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(0)) }
            }
            if ("persons" !in tables) throw BackupException("La sauvegarde ne contient pas de données Médifiche.")
            tx {
                for (t in TABLES) delete(t, null, null)
                for (t in TABLES) if (t in tables) inp.rawQuery("SELECT * FROM $t", null).use { c ->
                    while (c.moveToNext()) { insertWithOnConflict(t, null, c.values(), SQLiteDatabase.CONFLICT_REPLACE); n++ }
                }
            }
        }
        return n
    }

    fun deleteAll() = tx { for (t in TABLES) delete(t, null, null) }

    // ================================================================== Outils

    private fun Cursor.values() = ContentValues().also { cv ->
        for (i in 0 until columnCount) when (getType(i)) {
            Cursor.FIELD_TYPE_NULL -> cv.putNull(getColumnName(i))
            Cursor.FIELD_TYPE_INTEGER -> cv.put(getColumnName(i), getLong(i))
            Cursor.FIELD_TYPE_FLOAT -> cv.put(getColumnName(i), getDouble(i))
            else -> cv.put(getColumnName(i), getString(i))
        }
    }

    private fun upsert(table: String, id: Long, cv: ContentValues): Long =
        if (id > 0) { writableDatabase.update(table, cv, "id = ?", arrayOf(id.toString())); id }
        else writableDatabase.insert(table, null, cv)

    private fun <T> query(sql: String, args: Array<String>? = null, map: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

    private inline fun tx(block: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { db.block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
}

private fun Cursor.idx(col: String) = getColumnIndexOrThrow(col)
internal fun Cursor.str(col: String): String = idx(col).let { if (isNull(it)) "" else getString(it) }
internal fun Cursor.strOrNull(col: String): String? = idx(col).let { if (isNull(it)) null else getString(it) }
internal fun Cursor.long(col: String): Long = getLong(idx(col))
internal fun Cursor.int(col: String): Int? = idx(col).let { if (isNull(it)) null else getInt(it) }
internal fun Cursor.dbl(col: String): Double? = idx(col).let { if (isNull(it)) null else getDouble(it) }
internal fun Cursor.date(col: String): LocalDate? = strOrNull(col)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
