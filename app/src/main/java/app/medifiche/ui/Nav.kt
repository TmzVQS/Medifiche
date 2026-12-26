package app.medifiche.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.medifiche.MedificheApp
import app.medifiche.data.BoxCode
import app.medifiche.data.Drug
import app.medifiche.data.EntryKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Tab(val label: String) { HOME("Aujourd'hui"), MEDS("Traitements"), JOURNAL("Journal"), DOCTOR("Médecin"), RECORD("Dossier") }

enum class Page(val title: String) {
    REMINDERS("Rappels et alertes"),
    CARE("Prévenir un proche"),
    HEALTH("Montre et balance connectées"),
    DRUG_BASE("Liste des médicaments"),
    EMERGENCY("Fiche d'urgence"),
    LOCK("Verrouillage"),
    BACKUP("Sauvegarde"),
    APPEARANCE("Apparence"),
    UPDATES("Mises à jour"),
    ABOUT("À propos et confidentialité"),
}

/** Ce que l'on cherche dans la liste des médicaments (le résultat revient à l'écran précédent). */
enum class PickFor { TREATMENT, PHARMACY, LOOKUP }

/** Médicament choisi (base publique), code de la boîte lu, ou simple nom tapé. */
data class DrugPick(val drug: Drug?, val code: BoxCode?, val name: String)

sealed interface Route {
    val title: String

    data object Settings : Route { override val title = "Réglages" }
    data class Sub(val page: Page) : Route { override val title = page.title }
    data class TreatmentView(val id: Long) : Route { override val title = "Traitement" }
    class TreatmentEdit(val draft: TreatmentDraft) : Route { override val title = if (draft.id == 0L) "Nouveau traitement" else "Modifier le traitement" }
    class EntryEdit(val draft: EntryDraft) : Route {
        override val title = when (draft.kind) {
            EntryKind.SYMPTOM -> if (draft.id == 0L) "Noter un symptôme" else "Symptôme"
            EntryKind.MEASURE -> if (draft.id == 0L) "Noter une mesure" else "Mesure"
            EntryKind.NOTE -> if (draft.id == 0L) "Noter un évènement" else "Note"
        }
    }
    data class SymptomView(val personId: Long, val name: String) : Route { override val title = name }
    class PersonEdit(val draft: PersonDraft) : Route { override val title = if (draft.id == 0L) "Nouvelle personne" else "Fiche santé" }
    class VaccineEdit(val draft: VaccineDraft) : Route { override val title = if (draft.id == 0L) "Ajouter un vaccin" else "Vaccin" }
    data object Pharmacy : Route { override val title = "Armoire à pharmacie" }
    class PharmacyEdit(val draft: PharmacyDraft) : Route { override val title = if (draft.id == 0L) "Ajouter à l'armoire" else "Médicament de l'armoire" }
    class VisitEdit(val draft: VisitDraft) : Route { override val title = if (draft.id == 0L) "Préparer un rendez-vous" else "Modifier le rendez-vous" }
    data class VisitView(val id: Long) : Route { override val title = "Rendez-vous" }
    /** Fiche rapide sans rendez-vous : les [days] derniers jours. */
    data class QuickSheet(val personId: Long, val days: Int) : Route { override val title = "Fiche pour le médecin" }
    /** Écran à montrer au médecin pendant la consultation (gros caractères). */
    data class ConsultMode(val visitId: Long?, val personId: Long, val days: Int) : Route { override val title = "Mode consultation" }
    class FindDrug(val purpose: PickFor, val onPick: ((DrugPick) -> Unit)?) : Route { override val title = "Trouver un médicament" }
    class Scan(/** Accepte aussi un lot et une date sans savoir de quel médicament il s'agit. */ val partial: Boolean = false, val onCode: (BoxCode) -> Unit) : Route { override val title = "Scanner une boîte" }
    data class DrugInfo(val cis: String, val code: BoxCode? = null) : Route { override val title = "Médicament" }
    /** Lecture d'une ordonnance en photo ou en PDF ; sans document, l'écran de départ. */
    class Rx(val session: app.medifiche.rx.RxSession?) : Route { override val title = "Lire une ordonnance" }
    data object Vaccines : Route { override val title = "Vaccins" }
    data object Emergency : Route { override val title = "Fiche d'urgence" }
    data object Labs : Route { override val title = "Analyses de sang" }
    /** Lecture d'un document (ou de plusieurs pages photographiées). */
    data class LabRead(val uris: List<android.net.Uri>, val found: app.medifiche.labs.LabInbox.Found? = null) : Route { override val title = "Lecture" }
    class LabEdit(val draft: LabDraft) : Route { override val title = if (draft.id == 0L) "Nouvelle prise de sang" else "Modifier la prise de sang" }
    data class LabView(val id: Long) : Route { override val title = "Prise de sang" }
    data class LabCompared(val before: java.time.LocalDate, val after: java.time.LocalDate) : Route { override val title = "Comparaison" }
    data class AnalyteView(val personId: Long, val code: String, val name: String) : Route { override val title = name }
    data object Guides : Route { override val title = "Suivis guidés" }
    data class GuideView(val guide: app.medifiche.data.Guide) : Route { override val title = guide.label }
    class GuideEntry(val draft: GuideDraft) : Route { override val title = draft.guide.label }
    data object PreventionView : Route { override val title = "Prévention" }
    data object Travel : Route { override val title = "Voyage" }
    data object Documents : Route { override val title = "Ordonnances et documents" }
    data class DocumentView(val id: Long) : Route { override val title = "Document" }
}

/** Formulaire affiché par cet écran. */
val Route.form: Draft? get() = when (this) {
    is Route.TreatmentEdit -> draft
    is Route.Rx -> session
    is Route.EntryEdit -> draft
    is Route.PersonEdit -> draft
    is Route.VaccineEdit -> draft
    is Route.PharmacyEdit -> draft
    is Route.VisitEdit -> draft
    is Route.LabEdit -> draft
    is Route.GuideEntry -> draft
    else -> null
}

/** Navigation : un onglet, plus une pile d'écrans par-dessus. Gardée quand Android recrée l'écran (rotation, thème, langue). */
class Nav : androidx.lifecycle.ViewModel() {
    /** Appli déverrouillée (si le verrouillage est activé). */
    var unlocked by mutableStateOf(false)
    var lastHidden = 0L
    /** L'heure, à la minute près, tant que l'appli est visible. */
    var now by mutableStateOf(java.time.LocalDateTime.now())
        private set
    /** Le jour affiché comme « aujourd'hui » : change à minuit même si l'appli reste ouverte. */
    var today by mutableStateOf(java.time.LocalDate.now())
        private set
    fun tick() { now = java.time.LocalDateTime.now(); today = now.toLocalDate() }

    var tab by mutableStateOf(Tab.HOME)
    val stack = mutableStateListOf<Route>()
    /** Message bref en bas de l'écran. */
    var toast by mutableStateOf<String?>(null)

    fun push(r: Route) { stack += r }
    fun pop(): Boolean = if (stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); true } else false
    /** Remplace l'écran du dessus (après « Enregistrer » : on montre le résultat). */
    fun replace(r: Route) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
        // On modifiait la fiche déjà ouverte dessous : on y revient, sans l'empiler deux fois
        if (stack.lastOrNull() != r) stack += r
    }
    fun home(t: Tab) { stack.clear(); tab = t }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav") }
val LocalApp = staticCompositionLocalOf<MedificheApp> { error("App") }

/** Charge des données hors du fil principal ; recharge quand la base change ou quand une clé change. */
@Composable
fun <T> load(vararg keys: Any?, block: suspend MedificheApp.() -> T): State<T?> {
    val app = LocalApp.current
    val version by app.repo.version.collectAsState()
    return produceState<T?>(null, version, LocalNav.current.today, *keys) {
        value = withContext(Dispatchers.IO) { app.block() }
    }
}
