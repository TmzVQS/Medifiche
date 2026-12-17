package app.medifiche.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import app.medifiche.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer

/** Un médicament de la base publique (une « spécialité », code CIS). */
data class Drug(
    val cis: String,
    val name: String,
    val form: String,
    val routes: String,
    val holder: String,
    val marketed: Boolean,
    val substances: List<String> = emptyList(),
    /** Présentation précise (boîte) quand on vient d'un code CIP. */
    val box: String = "",
    val cip13: String = "",
) {
    /** Nom court : sans la forme (« DOLIPRANE 1000 mg »). */
    // La forme suit « , » (virgule + espace) ; « 12,5 mg » n'en a pas
    val shortName: String get() = name.substringBefore(", ").trim()
    val noticeUrl: String get() = notice(cis)
    /** Nombre d'unités d'une boîte, lu dans son libellé (« plaquette(s) de 8 comprimé(s) »). */
    val unitsPerBox: Int? get() = boxUnits(box)

    companion object {
        fun notice(cis: String) = "https://base-donnees-publique.medicaments.gouv.fr/medicament/$cis/extrait"

        fun boxUnits(label: String): Int? {
            if (label.isBlank()) return null
            val m = Regex("""(\d+)\s+(comprimé|gélule|capsule|sachet|suppositoire|ampoule|dose|patch|pastille|ovule|lyophilisat|récipient|stylo|seringue)""",
                RegexOption.IGNORE_CASE).findAll(label).toList()
            if (m.isEmpty()) return null
            // « 2 plaquettes de 15 comprimés » : on garde le dernier nombre qui précède l'unité, multiplié s'il y a « N plaquette(s) de »
            val per = m.last().groupValues[1].toInt()
            val packs = Regex("""^(\d+)\s+(plaquette|tube|flacon|sachet|boîte)""", RegexOption.IGNORE_CASE).find(label.trim())?.groupValues?.get(1)?.toInt()
            return if (packs != null && packs > 1 && m.last().range.first > 0) packs * per else per
        }

        /** Forme (« comprimé pelliculé ») → unité de prise proposée. */
        fun unitFor(form: String): String {
            val f = form.lowercase()
            return when {
                "gélule" in f -> "gélule"
                "comprimé" in f || "capsule" in f || "lyophilisat" in f -> "comprimé"
                "sachet" in f || "granulé" in f || "poudre" in f -> "sachet"
                "collyre" in f || "gouttes" in f -> "goutte"
                "inhal" in f || "aérosol" in f -> "bouffée"
                "injectable" in f -> "injection"
                "crème" in f || "pommade" in f || "gel" in f -> "application"
                "patch" in f || "dispositif transdermique" in f -> "patch"
                "solution buvable" in f || "sirop" in f || "suspension buvable" in f -> "ml"
                "suppositoire" in f -> "suppositoire"
                else -> "unité"
            }
        }
    }
}

/**
 * Base publique des médicaments (ANSM, données ouvertes) téléchargée sur le téléphone (~10 Mo, une fois),
 * pour trouver un médicament par son nom ou le code de sa boîte, sans rien envoyer à personne.
 */
class Bdpm(private val context: Context, private val prefs: Prefs) {

    data class State(val running: Boolean = false, val step: String = "", val error: String = "")
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val installed: Boolean get() = prefs.bdpmCount > 0

    private val helper = object : SQLiteOpenHelper(context, "bdpm.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE drugs (cis TEXT PRIMARY KEY, name TEXT, norm TEXT, form TEXT, routes TEXT, holder TEXT, marketed INTEGER)")
            db.execSQL("CREATE TABLE boxes (cip13 TEXT PRIMARY KEY, cip7 TEXT, cis TEXT, label TEXT)")
            db.execSQL("CREATE INDEX boxes_cip7 ON boxes (cip7)")
            db.execSQL("CREATE INDEX boxes_cis ON boxes (cis)")
            db.execSQL("CREATE TABLE compo (cis TEXT, substance TEXT, dosage TEXT, nature TEXT)")
            db.execSQL("CREATE INDEX compo_cis ON compo (cis)")
            substanceIndex(db)
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) { substanceIndex(db); fillSubstances(db) }
        }
        /** Version 2 : chercher aussi par substance (« paracétamol » trouve Doliprane). */
        private fun substanceIndex(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE subs (substance TEXT PRIMARY KEY, norm TEXT)")
            db.execSQL("CREATE INDEX compo_substance ON compo (substance)")
        }
    }

    private fun fillSubstances(db: SQLiteDatabase) {
        db.delete("subs", null, null)
        val names = db.rawQuery("SELECT DISTINCT substance FROM compo", null).use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let(::add) } }
        val cv = ContentValues()
        for (n in names) { cv.clear(); cv.put("substance", n); cv.put("norm", norm(n)); db.insert("subs", null, cv) }
    }

    /** Télécharge (ou met à jour) la base. */
    suspend fun download(): Boolean = withContext(Dispatchers.IO) {
        if (_state.value.running) return@withContext false
        _state.value = State(true, "Téléchargement des médicaments…")
        try {
            val drugs = fetch("CIS_bdpm.txt")
            _state.value = State(true, "Téléchargement des boîtes…")
            val boxes = fetch("CIS_CIP_bdpm.txt")
            _state.value = State(true, "Téléchargement des compositions…")
            val compo = fetch("CIS_COMPO_bdpm.txt")
            _state.value = State(true, "Préparation…")
            val n = import(drugs, boxes, compo, atLeast = 1000)
            prefs.bdpmCount = n
            prefs.bdpmDate = System.currentTimeMillis()
            _state.value = State()
            true
        } catch (t: Throwable) {
            _state.value = State(error = when (t) {
                is java.net.UnknownHostException -> "Pas de connexion Internet."
                is java.net.SocketTimeoutException -> "Le site de la base des médicaments ne répond pas. Réessayez plus tard."
                else -> t.message ?: "Erreur inconnue."
            })
            false
        }
    }

    private fun fetch(file: String): String {
        val req = Request.Builder().url("$BASE$file").header("User-Agent", Http.userAgent).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Le site de la base des médicaments a répondu ${r.code}.")
            return decode(r.body.bytes())
        }
    }

    internal fun import(drugs: String, boxes: String, compo: String, atLeast: Int = 0): Int {
        val db = helper.writableDatabase
        var n = 0
        db.beginTransaction()
        try {
            db.delete("drugs", null, null); db.delete("boxes", null, null); db.delete("compo", null, null)
            val cv = ContentValues()
            for (line in drugs.lineSequence()) {
                val f = line.split('\t')
                if (f.size < 7 || f[0].isBlank()) continue
                cv.clear()
                cv.put("cis", f[0].trim()); cv.put("name", f[1].trim()); cv.put("norm", norm(f[1])); cv.put("form", f[2].trim())
                cv.put("routes", f[3].trim()); cv.put("holder", f.getOrNull(10)?.trim().orEmpty())
                cv.put("marketed", if (f[6].trim().equals("Commercialisée", true)) 1 else 0)
                db.insertWithOnConflict("drugs", null, cv, SQLiteDatabase.CONFLICT_REPLACE); n++
            }
            for (line in boxes.lineSequence()) {
                val f = line.split('\t')
                if (f.size < 7 || f[6].isBlank()) continue
                cv.clear()
                cv.put("cip13", f[6].trim()); cv.put("cip7", f[1].trim()); cv.put("cis", f[0].trim()); cv.put("label", f[2].trim())
                db.insertWithOnConflict("boxes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            for (line in compo.lineSequence()) {
                val f = line.split('\t')
                if (f.size < 7 || f[0].isBlank()) continue
                cv.clear()
                cv.put("cis", f[0].trim()); cv.put("substance", f[3].trim()); cv.put("dosage", f[4].trim()); cv.put("nature", f[6].trim())
                db.insert("compo", null, cv)
            }
            fillSubstances(db)
            // Réponse tronquée du site : on garde la base précédente
            if (n < atLeast) throw IOException("Base incomplète ($n médicaments).")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return n
    }

    /** Recherche par nom (début de mots, sans accents ni majuscules), médicaments commercialisés d'abord. */
    fun search(text: String, limit: Int = 40): List<Drug> = find(text, limit, "norm LIKE ? OR norm LIKE ?", 2)

    /** Autres médicaments contenant cette substance (« paracétamol » → Doliprane), commercialisés seulement. */
    fun withSubstance(text: String, limit: Int = 150): List<Drug> {
        val byName = search(text, 1000).map { it.cis }.toSet()
        return find(text, limit + byName.size,
            "norm LIKE ? OR norm LIKE ? OR cis IN (SELECT cis FROM compo WHERE substance IN (SELECT substance FROM subs WHERE norm LIKE ? OR norm LIKE ?))", 4, "marketed = 1 AND ")
            .filter { it.cis !in byName }.take(limit)
    }

    /** [test] : condition répétée pour chaque mot, avec [n] paramètres (début du nom, début d'un mot…). */
    private fun find(text: String, limit: Int, test: String, n: Int, also: String = ""): List<Drug> {
        val q = norm(text).trim()
        if (q.length < 2 || !installed) return emptyList()
        val words = q.split(' ').filter { it.isNotBlank() }
        val args = words.flatMap { w -> List(n) { if (it % 2 == 0) "$w%" else "% $w%" } }.toTypedArray()
        return helper.readableDatabase.rawQuery(
            "SELECT cis, name, form, routes, holder, marketed FROM drugs WHERE $also${words.joinToString(" AND ") { "($test)" }} " +
                "ORDER BY marketed DESC, (norm LIKE ?) DESC, name LIMIT $limit",
            args + "${words.first()}%",
        ).use { c ->
            buildList { while (c.moveToNext()) add(Drug(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5) == 1)) }
        }
    }

    fun withSubstances(list: List<Drug>) = list.map { it.copy(substances = substances(it.cis)) }

    fun byCis(cis: String): Drug? = helper.readableDatabase.rawQuery(
        "SELECT cis, name, form, routes, holder, marketed FROM drugs WHERE cis = ?", arrayOf(cis),
    ).use { c -> if (c.moveToFirst()) Drug(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5) == 1) else null }
        ?.copy(substances = substances(cis))

    /** Médicament d'une boîte, d'après son CIP13 (Datamatrix, code-barres) ou son CIP7. */
    fun byBox(code: BoxCode): Drug? {
        if (!installed) return null
        val (col, value) = when {
            code.cip13.isNotEmpty() -> "cip13" to code.cip13
            code.cip7.isNotEmpty() -> "cip7" to code.cip7
            else -> return null
        }
        val row = helper.readableDatabase.rawQuery("SELECT cis, label, cip13 FROM boxes WHERE $col = ?", arrayOf(value)).use { c ->
            if (c.moveToFirst()) Triple(c.getString(0), c.getString(1), c.getString(2)) else null
        } ?: return null
        return byCis(row.first)?.copy(box = row.second, cip13 = row.third)
    }

    fun boxes(cis: String): List<Pair<String, String>> = helper.readableDatabase.rawQuery(
        "SELECT cip13, label FROM boxes WHERE cis = ? ORDER BY label", arrayOf(cis),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }

    /** Substances actives (« PARACÉTAMOL 1000 mg »), une seule fois chacune. */
    fun substances(cis: String): List<String> = helper.readableDatabase.rawQuery(
        "SELECT substance, dosage, nature FROM compo WHERE cis = ?", arrayOf(cis),
    ).use { c ->
        val sa = mutableListOf<String>(); val ft = mutableListOf<String>()
        while (c.moveToNext()) {
            val s = c.getString(0).trim()
            val text = listOf(s, c.getString(1).orEmpty().trim()).filter { it.isNotEmpty() }.joinToString(" ")
            if (c.getString(2) == "FT") ft += text else sa += text
        }
        // « FT » (fraction thérapeutique) décrit mieux la dose réelle, mais seulement si chaque substance en a une :
        // sinon une association (codéine + paracétamol) perdrait le paracétamol
        val full = sa.distinct(); val real = ft.distinct()
        if (real.size >= full.size) real else full
    }

    companion object {
        private const val BASE = "https://base-donnees-publique.medicaments.gouv.fr/download/file/"

        fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ")

        /** Les fichiers de la base sont tantôt en UTF-8, tantôt en Windows-1252. */
        fun decode(bytes: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }
}
