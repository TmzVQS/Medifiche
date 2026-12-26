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
import android.util.Log
import java.time.LocalDate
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

/** Difficulté d'approvisionnement déclarée par l'ANSM. [kind] : 1 rupture, 2 tension, 3 arrêt de commercialisation, 4 remise à disposition. */
data class Shortage(val cis: String, val cip13: String, val kind: Int, val label: String, val since: LocalDate?, val back: LocalDate?, val url: String) {
    /** Encore un problème aujourd'hui (une remise à disposition n'en est pas un). */
    val active: Boolean get() = kind in 1..3
}

/** Information de sécurité publiée par l'ANSM. */
data class SafetyInfo(val cis: String, val start: LocalDate, val end: LocalDate?, val title: String, val url: String)

/** Groupe générique : médicaments officiellement interchangeables. */
data class Generics(val label: String, val drugs: List<Drug>)

/**
 * Base publique des médicaments (ANSM, données ouvertes) téléchargée sur le téléphone (~10 Mo, une fois),
 * pour trouver un médicament par son nom ou le code de sa boîte, sans rien envoyer à personne.
 */
class Bdpm(private val context: Context, private val prefs: Prefs) {

    data class State(val running: Boolean = false, val step: String = "", val error: String = "")
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val installed: Boolean get() = prefs.bdpmCount > 0

    private val helper = object : SQLiteOpenHelper(context, "bdpm.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE drugs (cis TEXT PRIMARY KEY, name TEXT, norm TEXT, form TEXT, routes TEXT, holder TEXT, marketed INTEGER)")
            db.execSQL("CREATE TABLE boxes (cip13 TEXT PRIMARY KEY, cip7 TEXT, cis TEXT, label TEXT)")
            db.execSQL("CREATE INDEX boxes_cip7 ON boxes (cip7)")
            db.execSQL("CREATE INDEX boxes_cis ON boxes (cis)")
            db.execSQL("CREATE TABLE compo (cis TEXT, substance TEXT, dosage TEXT, nature TEXT)")
            db.execSQL("CREATE INDEX compo_cis ON compo (cis)")
            substanceIndex(db)
            official(db)
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) { substanceIndex(db); fillSubstances(db) }
            if (oldVersion < 3) official(db)
        }
        /** Version 3 : ruptures, informations de sécurité, génériques, conditions de prescription. */
        private fun official(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE avail (cis TEXT, cip13 TEXT, kind INTEGER, label TEXT, since TEXT, back TEXT, url TEXT)")
            db.execSQL("CREATE INDEX avail_cis ON avail (cis)")
            db.execSQL("CREATE TABLE info (cis TEXT, start TEXT, end_day TEXT, title TEXT, url TEXT)")
            db.execSQL("CREATE INDEX info_cis ON info (cis)")
            db.execSQL("CREATE TABLE gener (cis TEXT, grp TEXT, label TEXT, type INTEGER)")
            db.execSQL("CREATE INDEX gener_cis ON gener (cis)")
            db.execSQL("CREATE INDEX gener_grp ON gener (grp)")
            db.execSQL("CREATE TABLE cond (cis TEXT, label TEXT)")
            db.execSQL("CREATE INDEX cond_cis ON cond (cis)")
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
    suspend fun download(quiet: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val before = _state.value
        if (before.running || !_state.compareAndSet(before, State(true, "Téléchargement des médicaments…"))) return@withContext false
        try {
            val drugs = fetch("CIS_bdpm.txt")
            _state.value = State(true, "Téléchargement des boîtes…")
            val boxes = fetch("CIS_CIP_bdpm.txt")
            _state.value = State(true, "Téléchargement des compositions…")
            val compo = fetch("CIS_COMPO_bdpm.txt")
            _state.value = State(true, "Préparation…")
            val n = import(drugs, boxes, compo, atLeast = maxOf(1000, prefs.bdpmCount * 8 / 10))
            prefs.bdpmCount = n
            prefs.bdpmDate = System.currentTimeMillis()
            _state.value = State(true, "Ruptures, génériques et informations de sécurité…")
            // Un de ces fichiers absent ne doit pas faire perdre la base elle-même
            runCatching { importGenerics(fetch("CIS_GENER_bdpm.txt"), fetch("CIS_CPD_bdpm.txt")) }.onFailure { Log.w("Medifiche", "génériques", it) }
            fetchNews()
            _state.value = State()
            true
        } catch (t: Throwable) {
            Log.w("Medifiche", "base des médicaments", t)
            // Mise à jour automatique : l'ancienne liste reste, il n'y a rien à signaler
            _state.value = if (quiet) State() else State(error = when (t) {
                is java.net.UnknownHostException -> "Pas de connexion Internet."
                is java.net.SocketTimeoutException -> "Le site de la base des médicaments ne répond pas. Réessayez plus tard."
                else -> t.message ?: "Erreur inconnue."
            })
            false
        }
    }

    /** Met à jour la liste elle-même une fois par mois, seulement en Wi-Fi (environ 10 Mo). L'ancienne sert tant que la nouvelle n'est pas complète. */
    suspend fun listIfDue(): Boolean {
        val now = System.currentTimeMillis()
        if (!installed || !prefs.newsAuto || !listDue(now, prefs.bdpmDate, prefs.bdpmTry)) return false
        val net = context.getSystemService(android.net.ConnectivityManager::class.java)
        if (net == null || net.activeNetwork == null || net.isActiveNetworkMetered) return false
        prefs.bdpmTry = now
        return download(quiet = true)
    }

    /** Ruptures et informations de sécurité (moins de 3 Mo) : elles changent chaque semaine, le reste non. */
    private fun fetchNews(): Boolean = runCatching {
        importNews(fetch("CIS_CIP_Dispo_Spec.txt"), fetch(INFO_URL))
        prefs.newsDate = System.currentTimeMillis()
    }.onFailure { Log.w("Medifiche", "ruptures", it) }.isSuccess

    /** Rafraîchit ruptures et informations de sécurité, au plus une fois tous les 3 jours. Les fichiers entiers : personne ne sait ce que vous prenez. */
    suspend fun newsIfDue(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!installed || _state.value.running || !force && !prefs.newsAuto) return@withContext false
        val now = System.currentTimeMillis()
        if (!force && (now - prefs.newsDate in 0 until 3 * DAY || now - prefs.newsTry in 0 until DAY / 4)) return@withContext false
        prefs.newsTry = now
        // Base téléchargée avant la version 1.1 : génériques et conditions de prescription la première fois
        if (helper.readableDatabase.rawQuery("SELECT 1 FROM gener LIMIT 1", null).use { !it.moveToFirst() })
            runCatching { importGenerics(fetch("CIS_GENER_bdpm.txt"), fetch("CIS_CPD_bdpm.txt")) }
        fetchNews()
    }

    internal fun importNews(avail: String, infos: String) = replace("avail", "info") { db ->
        val cv = ContentValues()
        var n = 0
        for (line in avail.lineSequence()) {
            val f = line.split('\t')
            if (f.size < 6 || f[0].isBlank()) continue
            cv.clear()
            cv.put("cis", f[0].trim()); cv.put("cip13", f[1].trim()); cv.put("kind", f[2].trim().toIntOrNull() ?: continue); cv.put("label", f[3].trim())
            cv.put("since", frDate(f[4])?.toString()); cv.put("back", frDate(f.getOrElse(6) { "" })?.toString()); cv.put("url", f.getOrElse(7) { "" }.trim().takeIf { it.startsWith("https://") }.orEmpty())
            db.insert("avail", null, cv); n++
        }
        if (n == 0) throw IOException("Fichier des ruptures vide.")
        // Les informations de plus de 3 ans n'apprennent plus rien : elles ne sont pas gardées
        val oldest = LocalDate.now().minusYears(3).toString()
        for (line in infos.lineSequence()) {
            val f = line.split('\t')
            if (f.size < 4 || f[0].isBlank() || f[1].trim() < oldest) continue
            val (url, title) = link(f[3]) ?: continue
            cv.clear()
            cv.put("cis", f[0].trim()); cv.put("start", f[1].trim()); cv.put("end_day", f[2].trim()); cv.put("title", title); cv.put("url", url)
            db.insert("info", null, cv)
        }
    }

    internal fun importGenerics(groups: String, conditions: String) = replace("gener", "cond") { db ->
        val cv = ContentValues()
        for (line in groups.lineSequence()) {
            val f = line.split('\t')
            if (f.size < 4 || f[2].isBlank()) continue
            cv.clear()
            cv.put("grp", f[0].trim()); cv.put("label", f[1].trim()); cv.put("cis", f[2].trim()); cv.put("type", f[3].trim().toIntOrNull() ?: 1)
            db.insert("gener", null, cv)
        }
        for (line in conditions.lineSequence()) {
            val f = line.split('\t')
            if (f.size < 2 || f[0].isBlank() || f[1].isBlank()) continue
            cv.clear(); cv.put("cis", f[0].trim()); cv.put("label", f[1].trim())
            db.insert("cond", null, cv)
        }
    }

    private fun replace(vararg tables: String, block: (SQLiteDatabase) -> Unit) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try { tables.forEach { db.delete(it, null, null) }; block(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    private fun day(s: String?) = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Rupture, tension ou arrêt en cours pour ce médicament (et cette boîte, si on la connaît). */
    fun shortage(cis: String, cip13: String = ""): Shortage? {
        if (cis.isEmpty() || !installed) return null
        return helper.readableDatabase.rawQuery("SELECT cis, cip13, kind, label, since, back, url FROM avail WHERE cis = ?", arrayOf(cis)).use { c ->
            buildList { while (c.moveToNext()) add(Shortage(c.getString(0), c.getString(1).orEmpty(), c.getInt(2), c.getString(3), day(c.getString(4)), day(c.getString(5)), c.getString(6).orEmpty())) }
        }.filter { it.active && (it.cip13.isEmpty() || cip13.isEmpty() || it.cip13 == cip13) }.maxByOrNull { it.since ?: LocalDate.MIN }
    }

    /** Informations de sécurité encore affichées par l'ANSM, les plus récentes d'abord. */
    fun safety(cis: String, today: LocalDate = LocalDate.now()): List<SafetyInfo> {
        if (cis.isEmpty() || !installed) return emptyList()
        return helper.readableDatabase.rawQuery("SELECT cis, start, end_day, title, url FROM info WHERE cis = ? ORDER BY start DESC", arrayOf(cis)).use { c ->
            buildList { while (c.moveToNext()) add(SafetyInfo(c.getString(0), day(c.getString(1)) ?: continue, day(c.getString(2)), c.getString(3), c.getString(4))) }
        }.filter { !it.start.isAfter(today) && it.end?.isBefore(today) != true }.distinctBy { it.title }
    }

    fun conditions(cis: String): List<String> = if (cis.isEmpty()) emptyList() else helper.readableDatabase.rawQuery("SELECT DISTINCT label FROM cond WHERE cis = ?", arrayOf(cis))
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun groups(cis: String): Set<String> = if (cis.isEmpty()) emptySet() else helper.readableDatabase.rawQuery("SELECT grp FROM gener WHERE cis = ?", arrayOf(cis))
        .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /** Deux médicaments du même groupe générique ? */
    fun sameGroup(a: String, b: String): Boolean = a.isNotEmpty() && b.isNotEmpty() && a != b && groups(a).any { it in groups(b) }

    /** Les médicaments commercialisés du même groupe générique (celui-ci exclu). */
    fun generics(cis: String): Generics? {
        val g = groups(cis).firstOrNull() ?: return null
        val label = helper.readableDatabase.rawQuery("SELECT label FROM gener WHERE grp = ? LIMIT 1", arrayOf(g)).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
        val list = helper.readableDatabase.rawQuery("SELECT DISTINCT d.cis, d.name, d.form, d.routes, d.holder, d.marketed FROM gener g JOIN drugs d ON d.cis = g.cis " +
            "WHERE g.grp = ? AND d.marketed = 1 AND d.cis <> ? ORDER BY g.type, d.name", arrayOf(g, cis)).use { c ->
            buildList { while (c.moveToNext()) add(Drug(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), true)) }
        }
        return Generics(label, list.distinctBy { it.cis })
    }

    private fun fetch(file: String): String {
        val req = Request.Builder().url(if (file.startsWith("https://")) file else "$BASE$file").header("User-Agent", Http.userAgent).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Le site de la base des médicaments a répondu ${r.code}.")
            return decode(r.body.bytes())
        }
    }

    internal fun import(drugs: String, boxes: String, compo: String, atLeast: Int = 0): Int {
        val db = helper.writableDatabase
        var n = 0; var b = 0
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
                db.insertWithOnConflict("boxes", null, cv, SQLiteDatabase.CONFLICT_REPLACE); b++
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
            if (n < atLeast || b < atLeast) throw IOException("Base incomplète ($n médicaments, $b boîtes).")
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

    /** Toute la base en mémoire, le temps de lire une ordonnance : médicaments et noms de leurs substances. */
    fun everything(): List<Drug> {
        if (!installed) return emptyList()
        val db = helper.readableDatabase
        val subs = HashMap<String, LinkedHashSet<String>>()
        db.rawQuery("SELECT cis, substance FROM compo", null).use { c -> while (c.moveToNext()) subs.getOrPut(c.getString(0)) { LinkedHashSet() } += c.getString(1).orEmpty().trim() }
        return db.rawQuery("SELECT cis, name, form, routes, holder, marketed FROM drugs", null).use { c ->
            buildList(c.count) { while (c.moveToNext()) add(Drug(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5) == 1, subs[c.getString(0)]?.toList().orEmpty())) }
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
        /** Liste de plus de 30 jours (ou date dans le futur : horloge changée), et pas d'essai depuis un jour. */
        internal fun listDue(now: Long, date: Long, tried: Long): Boolean = now - date !in 0 until 30 * DAY && now - tried !in 0 until DAY

        private const val BASE = "https://base-donnees-publique.medicaments.gouv.fr/download/file/"

        private const val INFO_URL = "https://base-donnees-publique.medicaments.gouv.fr/download/CIS_InfoImportantes.txt"
        private const val DAY = 24 * 3600_000L

        private fun frDate(s: String): LocalDate? = Regex("""(\d{2})/(\d{2})/(\d{4})""").find(s)?.destructured?.let { (d, m, y) -> runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }

        /** « <a href='https://…'>Titre</a> » → adresse et titre en clair ; null si ce n'est pas un lien sûr. */
        internal fun link(html: String): Pair<String, String>? {
            val url = Regex("""href\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.get(1)?.replace("&amp;", "&")?.trim() ?: return null
            if (!url.startsWith("https://") && !url.startsWith("http://")) return null
            val names = mapOf("amp" to "&", "quot" to "\"", "apos" to "'", "nbsp" to " ", "lt" to "<", "gt" to ">", "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "agrave" to "à",
                "acirc" to "â", "ccedil" to "ç", "ocirc" to "ô", "icirc" to "î", "iuml" to "ï", "ugrave" to "ù", "ucirc" to "û", "Eacute" to "É", "Agrave" to "À", "rsquo" to "’", "lsquo" to "‘",
                "laquo" to "«", "raquo" to "»", "ndash" to "–", "mdash" to "—", "oelig" to "œ", "reg" to "®", "deg" to "°", "micro" to "µ", "hellip" to "…", "euml" to "ë", "trade" to "™")
            val title = html.replace(Regex("<[^>]*>"), "").replace(Regex("&(#x?[0-9a-fA-F]+|\\w+);")) { m ->
                val k = m.groupValues[1]
                if (k.startsWith("#")) runCatching { String(Character.toChars(if (k[1] == 'x' || k[1] == 'X') k.drop(2).toInt(16) else k.drop(1).toInt())) }.getOrDefault("") else names[k] ?: m.value
            }.replace(Regex("\\s+"), " ").trim()
            return if (title.isEmpty()) null else url.replaceFirst("http://", "https://") to title
        }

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
