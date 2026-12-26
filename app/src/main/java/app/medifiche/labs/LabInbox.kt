package app.medifiche.labs

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import app.medifiche.data.Person
import app.medifiche.data.Prefs
import app.medifiche.data.Repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Dossier d'analyses : trouve les nouveaux documents et les lit, un par un. Rien n'est enregistré ici sans accord ;
 * les documents ne sont ni modifiés, ni déplacés, ni copiés.
 */
class LabInbox(private val context: Context, private val prefs: Prefs, private val repo: Repo, private val scope: CoroutineScope) {
    /** Document lu, en attente. */
    data class Found(val file: LabReader.FolderFile, val lab: Lab?, val person: Person?, val dated: Boolean, val scanned: Boolean, val error: String = "", val needsPassword: Boolean = false) {
        /** Sûr au point d'être enregistré avec les autres : texte du PDF (pas une image), date et personne trouvées, valeurs possibles. */
        val ready: Boolean get() = lab != null && person != null && dated && !scanned && lab.values.size >= 2 && lab.values.none { it.doubtful }
        val doubtful: Int get() = lab?.values?.count { it.doubtful } ?: 0
    }

    data class State(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val found: List<Found> = emptyList(), val error: String = "", /** Documents sans résultat d'analyse. */ val others: Int = 0, val scannedOnce: Boolean = false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null
    private var last: Job? = null

    val folderSet: Boolean get() = prefs.labFolder.isNotEmpty()

    fun setFolder(uri: Uri?, name: String) {
        stop()
        prefs.labFolder.takeIf { it.isNotEmpty() }?.let { old ->
            // Le même dossier peut aussi servir aux sauvegardes : son accès est alors gardé
            if (old != prefs.backupFolder) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        if (uri != null) context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.labFolder = uri?.toString().orEmpty()
        prefs.labFolderName = if (uri == null) "" else name
        prefs.labSeen = emptySet()
        _state.value = State()
    }

    private var halted = false
    /** L'appli n'est plus à l'écran : lire des pages scannées en arrière-plan viderait la batterie. */
    fun pause() { if (job?.isActive == true) { stop(); halted = true } }
    fun resume() { if (halted) scan(resume = true) }

    fun stop() { halted = false; job?.cancel(); job = null; _state.update { it.copy(running = false) } }

    /** Lit les documents pas encore traités. [again] : reprend aussi ceux qui avaient été ignorés. */
    fun scan(again: Boolean = false, resume: Boolean = false) {
        if (!folderSet || job?.isActive == true) return
        halted = false
        if (again) prefs.labSeen = emptySet()
        val before = last
        job = scope.launch(Dispatchers.IO) {
            // Une lecture interrompue finit d'abord son document : jamais deux dossiers mélangés
            before?.join()
            // Reprise : ce qui est déjà lu et attend une réponse n'est pas relu
            _state.value = _state.value.let { if (resume) State(running = true, found = it.found, others = it.others) else State(running = true) }
            val waiting = _state.value.found.map { it.file.stamp }.toSet()
            try {
                val files = LabReader.list(context, Uri.parse(prefs.labFolder))
                if (files == null) { _state.value = State(error = "Ce dossier n'est plus accessible : choisissez-le à nouveau.", scannedOnce = true); return@launch }
                // Documents effacés du dossier : inutile de s'en souvenir
                val stamps = files.map { it.stamp }.toSet()
                prefs.labSeen = prefs.labSeen intersect stamps
                val todo = files.filter { it.stamp !in prefs.labSeen && it.stamp !in waiting }
                _state.update { it.copy(total = todo.size) }
                val people = repo.persons()
                val known = repo.db.labHashes().toMutableSet()
                for (f in todo) {
                    val r = read(f, people, known)
                    ensureActive()
                    if (r == null) seen(f)
                    _state.update { s -> s.copy(done = s.done + 1, found = if (r != null) s.found + r else s.found, others = s.others + if (r == null) 1 else 0) }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("Medifiche", "dossier d'analyses", e)
                _state.update { it.copy(error = "Le dossier n'a pas pu être lu.") }
            } finally { _state.update { it.copy(running = false, scannedOnce = true) } }
        }
        last = job
    }

    /** null : déjà enregistré, ou pas une prise de sang. */
    private suspend fun read(f: LabReader.FolderFile, people: List<Person>, known: MutableSet<String>): Found? = try {
        val r = LabReader.read(context, f.uri)
        if (!known.add(r.hash) || r.result.values.isEmpty()) null
        else {
            val who = LabParser.whose(r.result, people, { it.name }, { it.birth }) ?: people.singleOrNull()?.takeIf { r.result.birth == null || it.birth == null || it.birth == r.result.birth }
            Found(f, lab(r, who?.id ?: 0L, f), who, r.result.date != null, r.scanned)
        }
    } catch (e: LabException) { Found(f, null, null, dated = false, scanned = false, error = e.message.orEmpty(), needsPassword = e.needsPassword) }
    catch (e: CancellationException) { throw e }
    catch (e: OutOfMemoryError) { Found(f, null, null, dated = false, scanned = false, error = "Ce document est trop lourd pour ce téléphone.") }
    catch (e: Exception) { Log.w("Medifiche", "analyse", e); Found(f, null, null, dated = false, scanned = false, error = "Ce document n'a pas pu être lu.") }

    private fun lab(r: LabReader.Read, person: Long, f: LabReader.FolderFile) =
        Lab(personId = person, date = r.result.date ?: java.time.LocalDate.now(), lab = r.result.lab, source = f.uri.toString(), fileName = f.name, hash = r.hash, values = r.result.values)

    @Synchronized private fun seen(f: LabReader.FolderFile) { prefs.labSeen += f.stamp }

    /** Enregistre d'un coup tous ceux qui ne laissent aucun doute. Renvoie leur nombre. */
    fun importReady(): Int {
        val list = _state.value.found.filter { it.ready }
        if (list.isEmpty()) return 0
        repo.write { bulk { list.forEach { save(it.lab!!) } } }
        list.forEach { drop(it) }
        return list.size
    }

    /** Retire un document de la liste (enregistré après vérification, ou ignoré). */
    fun drop(f: Found) {
        seen(f.file)
        _state.update { s -> s.copy(found = s.found.filter { it.file.stamp != f.file.stamp }) }
    }
}
