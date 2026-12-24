package app.medifiche

import androidx.activity.result.contract.ActivityResultContracts
import android.app.KeyguardManager
import kotlinx.coroutines.delay
import app.medifiche.ui.form
import app.medifiche.ui.Confirm
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.activity.viewModels
import android.os.SystemClock
import app.medifiche.ui.FitLabel
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import androidx.core.content.IntentCompat
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.medifiche.ui.ConsultModeScreen
import app.medifiche.ui.DoctorScreen
import app.medifiche.ui.DrugInfoScreen
import app.medifiche.ui.EmergencyScreen
import app.medifiche.ui.EntryEditScreen
import app.medifiche.ui.FindDrugScreen
import app.medifiche.ui.HomeScreen
import app.medifiche.ui.JournalScreen
import app.medifiche.ui.LocalApp
import app.medifiche.ui.AnalyteScreen
import app.medifiche.ui.DocumentScreen
import app.medifiche.ui.DocumentsScreen
import app.medifiche.ui.GuideEntryScreen
import app.medifiche.ui.GuideScreen
import app.medifiche.ui.GuidesScreen
import app.medifiche.ui.LabCompareScreen
import app.medifiche.ui.LabEditScreen
import app.medifiche.ui.RxScreen
import app.medifiche.ui.LabReadScreen
import app.medifiche.ui.LabScreen
import app.medifiche.ui.LabsScreen
import app.medifiche.ui.PreventionScreen
import app.medifiche.ui.TravelScreen
import app.medifiche.ui.LocalNav
import app.medifiche.ui.MedificheTheme
import app.medifiche.ui.MedsScreen
import app.medifiche.ui.Nav
import app.medifiche.ui.Onboarding
import app.medifiche.ui.Palette
import app.medifiche.ui.PersonEditScreen
import app.medifiche.ui.PharmacyEditScreen
import app.medifiche.ui.PharmacyScreen
import app.medifiche.ui.PrimaryButton
import app.medifiche.ui.QuickSheetScreen
import app.medifiche.ui.RecordScreen
import app.medifiche.ui.Route
import app.medifiche.ui.ScanScreen
import app.medifiche.ui.Page
import app.medifiche.ui.SettingsScreen
import app.medifiche.ui.SubScreen
import app.medifiche.ui.SymptomScreen
import app.medifiche.ui.Tab
import app.medifiche.ui.TreatmentEditScreen
import app.medifiche.ui.TreatmentScreen
import app.medifiche.ui.VaccineEditScreen
import app.medifiche.ui.VaccinesScreen
import app.medifiche.ui.VisitEditScreen
import app.medifiche.ui.VisitScreen

class MainActivity : ComponentActivity() {

    private val nav: Nav by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as MedificheApp
        if (savedInstanceState == null) received(intent)
        setContent {
            val theme by app.prefs.theme.collectAsState()
            MedificheTheme(theme) {
                CompositionLocalProvider(LocalApp provides app, LocalNav provides nav) {
                    when {
                        app.prefs.lockApp && !nav.unlocked -> LockScreen { authenticate() }
                        else -> Root()
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = application as MedificheApp
        app.updater.onAppVisible()
        app.onVisible()
        nav.tick()
        // Verrouillage après 2 minutes hors de l'appli ; s'il vient d'être activé, on ne coupe pas la personne qui l'utilise
        if (!app.prefs.lockApp) nav.unlocked = true
        else if (SystemClock.elapsedRealtime() - nav.lastHidden > 120_000) nav.unlocked = false
        if (!nav.unlocked) authenticate()
    }

    override fun onPause() {
        // Pas de capture d'écran de données de santé dans la liste des applis récentes
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!(application as MedificheApp).prefs.lockApp)
        super.onPause()
    }

    override fun onStop() {
        (application as MedificheApp).updater.onAppHidden()
        nav.lastHidden = SystemClock.elapsedRealtime()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        received(intent)
    }

    /** Compte rendu d'analyses envoyé ou ouvert depuis une autre appli (e-mail, fichiers, Doctolib…). */
    private fun received(i: Intent?) {
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // Android demande « pourquoi ces autorisations de santé ? » : la page de confidentialité répond
        if (i.action == "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" || i.action == "android.intent.action.VIEW_PERMISSION_USAGE") { nav.push(Route.Sub(Page.ABOUT)); return }
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" }.take(8)
        if (uris.isNotEmpty()) nav.push(Route.LabRead(uris))
    }

    /** Mode consultation : l'écran reste allumé. */
    fun keepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Écran du code ouvert : au retour, onStart passe avant la réponse et ne doit pas le redemander. */
    private var asking = false
    private val confirmCode = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { asking = false; if (it.resultCode == RESULT_OK) nav.unlocked = true }

    private fun authenticate() {
        if (Build.VERSION.SDK_INT < 29) {
            // Android 9 : l'écran de verrouillage du téléphone (code, schéma ou empreinte)
            @Suppress("DEPRECATION") val ask = getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Déverrouiller Médifiche", null)
            if (ask == null) nav.unlocked = true else if (!asking) { asking = true; confirmCode.launch(ask) }
            return
        }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val builder = BiometricPrompt.Builder(this).setTitle("Déverrouiller Médifiche")
        if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(authenticators)
        else @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
        // Aucun verrouillage d'écran sur le téléphone : on ne bloque pas l'accès
        if (Build.VERSION.SDK_INT >= 30) {
            val bm = getSystemService(BiometricManager::class.java)
            if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) { nav.unlocked = true; return }
        }
        runCatching {
            builder.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { nav.unlocked = true }
            })
        }.onFailure { nav.unlocked = true }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    val c = Palette.colors
    Box(Modifier.fillMaxSize().background(c.background).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Lock, null, tint = c.accent, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text("Médifiche est verrouillée", style = MaterialTheme.typography.titleLarge, color = c.text)
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Déverrouiller", onUnlock)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Root() {
    val nav = LocalNav.current
    val app = LocalApp.current
    val c = Palette.colors
    var onboarded by remember { mutableStateOf(app.prefs.onboarded && app.db.persons().isNotEmpty()) }
    if (!onboarded) { Onboarding { onboarded = true }; return }

    val top = nav.stack.lastOrNull()
    var confirmLeave by remember { mutableStateOf(false) }
    var lastBack by remember { mutableLongStateOf(0L) }
    fun leave() {
        // Double appui sur la flèche : un seul retour
        val t = SystemClock.uptimeMillis()
        if (t - lastBack < 300) return
        lastBack = t
        if (nav.stack.lastOrNull()?.form?.changed == true) confirmLeave = true else nav.pop()
    }
    if (confirmLeave) Confirm("Quitter sans enregistrer ?", "Ce que vous venez de saisir sera perdu.", "Quitter") { ok -> confirmLeave = false; if (ok) nav.pop() }
    // L'heure avance tant que l'appli est visible : prises en retard, changement de jour
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { nav.tick(); delay(60_050 - System.currentTimeMillis() % 60_000) }
        }
    }
    BackHandler(enabled = top != null) { leave() }
    BackHandler(enabled = top == null && nav.tab != Tab.HOME) { nav.tab = Tab.HOME }
    // Position dans les listes gardée quand on ouvre une fiche puis qu'on revient
    val places = rememberSaveableStateHolder()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(nav.toast) { nav.toast?.let { snack.showSnackbar(it); nav.toast = null } }

    Scaffold(
        containerColor = c.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            if (top != null && top !is Route.ConsultMode && top !is Route.Scan) {
                TopAppBar(
                    title = { Text(top.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                    navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = c.background, titleContentColor = c.text, navigationIconContentColor = c.text),
                )
            }
        },
        bottomBar = {
            if (top == null) {
                NavigationBar(containerColor = c.card) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = nav.tab == t,
                            onClick = { nav.tab = t },
                            icon = {
                                Icon(when (t) {
                                    Tab.HOME -> Icons.Default.Today
                                    Tab.MEDS -> Icons.Default.Medication
                                    Tab.JOURNAL -> Icons.AutoMirrored.Filled.EventNote
                                    Tab.DOCTOR -> Icons.Default.MedicalServices
                                    Tab.RECORD -> Icons.Default.Folder
                                }, null)
                            },
                            label = { FitLabel(t.label, MaterialTheme.typography.labelMedium, androidx.compose.material3.LocalContentColor.current) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.accent, selectedTextColor = c.accent, indicatorColor = c.accent.copy(alpha = 0.14f),
                                unselectedIconColor = c.textSecondary, unselectedTextColor = c.textSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().background(c.background)) {
            AnimatedContent(top ?: nav.tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { screen ->
                val key = if (screen is Tab) screen.name else "${screen::class.java.name}@${System.identityHashCode(screen)}"
                DisposableEffect(key) { onDispose { if (screen is Route && screen !in nav.stack) places.removeState(key) } }
                places.SaveableStateProvider(key) {
                val sub = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())
                val tab = Modifier.fillMaxSize().statusBarsPadding()
                when (screen) {
                    Tab.HOME -> Box(tab) { HomeScreen(padding) }
                    Tab.MEDS -> Box(tab) { MedsScreen(padding) }
                    Tab.JOURNAL -> Box(tab) { JournalScreen(padding) }
                    Tab.DOCTOR -> Box(tab) { DoctorScreen(padding) }
                    Tab.RECORD -> Box(tab) { RecordScreen(padding) }
                    is Route.Settings -> Box(sub) { SettingsScreen(padding) }
                    is Route.Sub -> Box(sub) { SubScreen(screen.page, padding) }
                    is Route.TreatmentView -> Box(sub) { TreatmentScreen(screen.id, padding) }
                    is Route.TreatmentEdit -> Box(sub) { TreatmentEditScreen(screen.draft, padding) }
                    is Route.EntryEdit -> Box(sub) { EntryEditScreen(screen.draft, padding) }
                    is Route.SymptomView -> Box(sub) { SymptomScreen(screen.personId, screen.name, padding) }
                    is Route.PersonEdit -> Box(sub) { PersonEditScreen(screen.draft, padding) }
                    is Route.VaccineEdit -> Box(sub) { VaccineEditScreen(screen.draft, padding) }
                    is Route.Vaccines -> Box(sub) { VaccinesScreen(padding) }
                    is Route.Pharmacy -> Box(sub) { PharmacyScreen(padding) }
                    is Route.PharmacyEdit -> Box(sub) { PharmacyEditScreen(screen.draft, padding) }
                    is Route.VisitEdit -> Box(sub) { VisitEditScreen(screen.draft, padding) }
                    is Route.VisitView -> Box(sub) { VisitScreen(screen.id, padding) }
                    is Route.QuickSheet -> Box(sub) { QuickSheetScreen(screen.personId, screen.days, padding) }
                    is Route.ConsultMode -> Box(Modifier.fillMaxSize()) { ConsultModeScreen(screen) }
                    is Route.FindDrug -> Box(sub) { FindDrugScreen(screen, padding) }
                    is Route.Scan -> Box(Modifier.fillMaxSize()) { ScanScreen(screen) }
                    is Route.Rx -> Box(sub) { RxScreen(screen, padding) }
                    is Route.DrugInfo -> Box(sub) { DrugInfoScreen(screen.cis, screen.code, padding) }
                    is Route.Labs -> Box(sub) { LabsScreen(padding) }
                    is Route.LabRead -> Box(sub) { LabReadScreen(screen, padding) }
                    is Route.LabEdit -> Box(sub) { LabEditScreen(screen.draft, padding) }
                    is Route.LabView -> Box(sub) { LabScreen(screen.id, padding) }
                    is Route.LabCompared -> Box(sub) { LabCompareScreen(screen, padding) }
                    is Route.AnalyteView -> Box(sub) { AnalyteScreen(screen, padding) }
                    is Route.Guides -> Box(sub) { GuidesScreen(padding) }
                    is Route.GuideView -> Box(sub) { GuideScreen(screen.guide, padding) }
                    is Route.GuideEntry -> Box(sub) { GuideEntryScreen(screen.draft, padding) }
                    is Route.PreventionView -> Box(sub) { PreventionScreen(padding) }
                    is Route.Travel -> Box(sub) { TravelScreen(padding) }
                    is Route.Documents -> Box(sub) { DocumentsScreen(padding) }
                    is Route.DocumentView -> Box(sub) { DocumentScreen(screen.id, padding) }
                    is Route.Emergency -> Box(sub) { EmergencyScreen(padding) }
                    else -> Unit
                }
                }
                // Écran en train de disparaître : un second appui ne doit plus rien y déclencher (double enregistrement)
                if (screen != (top ?: nav.tab)) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                })
            }
        }
    }
}
