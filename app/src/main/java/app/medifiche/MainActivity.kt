package app.medifiche

import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import app.medifiche.ui.FloatingTabs
import app.medifiche.ui.IconButton
import app.medifiche.ui.Messages
import app.medifiche.ui.SideTabs
import app.medifiche.ui.SoftCurve
import app.medifiche.ui.TabBarHeight
import app.medifiche.ui.TopAppBar
import app.medifiche.ui.glassSource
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
        app.labs.resume()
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
        // Pas pour une rotation : l'écran revient aussitôt
        if (!isChangingConfigurations) (application as MedificheApp).labs.pause()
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
    // Colonne de gauche (grand écran) : elle quitte tous les écrans ouverts, on prévient s'il y a une saisie
    var tabAsked by remember { mutableStateOf<Tab?>(null) }
    fun openTab(t: Tab) { if (nav.stack.any { it.form?.changed == true }) tabAsked = t else nav.home(t) }
    tabAsked?.let { t -> Confirm("Quitter sans enregistrer ?", "Ce que vous venez de saisir sera perdu.", "Quitter") { ok -> tabAsked = null; if (ok) nav.home(t) } }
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

    val screen: Any = top ?: nav.tab
    // Sens du glissement : vers la gauche quand on ouvre, vers la droite quand on revient, fondu entre onglets
    val depth = remember { intArrayOf(nav.stack.size) }
    val way = remember(screen) { (nav.stack.size - depth[0]).also { depth[0] = nav.stack.size } }
    val full = top is Route.ConsultMode || top is Route.Scan
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tabPad = PaddingValues(bottom = navBar + if (wide) 0.dp else TabBarHeight + 8.dp)
    val pad = PaddingValues(bottom = navBar)
    val behind = rememberGraphicsLayer()

    Row(Modifier.fillMaxSize().background(c.background)) {
        if (wide && !full) SideTabs(nav.tab, ::openTab)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            AnimatedContent(screen, Modifier.fillMaxSize().glassSource(behind), transitionSpec = {
                when {
                    way > 0 -> slideInHorizontally(tween(340, easing = SoftCurve)) { it } togetherWith slideOutHorizontally(tween(340, easing = SoftCurve)) { -it / 4 }
                    way < 0 -> (slideInHorizontally(tween(340, easing = SoftCurve)) { -it / 4 } togetherWith slideOutHorizontally(tween(340, easing = SoftCurve)) { it }).apply { targetContentZIndex = -1f }
                    else -> fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                }
            }, label = "screen") { screen ->
                val key = if (screen is Tab) screen.name else "${screen::class.java.name}@${System.identityHashCode(screen)}"
                DisposableEffect(key) { onDispose { if (screen is Route && screen !in nav.stack) places.removeState(key) } }
                places.SaveableStateProvider(key) {
                Box(Modifier.fillMaxSize().background(c.background), contentAlignment = Alignment.TopCenter) {
                val tab = Modifier.statusBarsPadding().widthIn(max = 760.dp).fillMaxSize()
                /** Écran ouvert par-dessus un onglet : barre avec retour, puis le contenu. */
                @Composable
                fun Opened(content: @Composable () -> Unit) = Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    TopAppBar(title = { Text((screen as Route).title, lineHeight = 22.sp) },
                        navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = c.text) } })
                    Box(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth()) { content() }
                }
                when (screen) {
                    Tab.HOME -> Box(tab) { HomeScreen(tabPad) }
                    Tab.MEDS -> Box(tab) { MedsScreen(tabPad) }
                    Tab.JOURNAL -> Box(tab) { JournalScreen(tabPad) }
                    Tab.DOCTOR -> Box(tab) { DoctorScreen(tabPad) }
                    Tab.RECORD -> Box(tab) { RecordScreen(tabPad) }
                    is Route.Settings -> Opened { SettingsScreen(pad) }
                    is Route.Sub -> Opened { SubScreen(screen.page, pad) }
                    is Route.TreatmentView -> Opened { TreatmentScreen(screen.id, pad) }
                    is Route.TreatmentEdit -> Opened { TreatmentEditScreen(screen.draft, pad) }
                    is Route.EntryEdit -> Opened { EntryEditScreen(screen.draft, pad) }
                    is Route.SymptomView -> Opened { SymptomScreen(screen.personId, screen.name, pad) }
                    is Route.PersonEdit -> Opened { PersonEditScreen(screen.draft, pad) }
                    is Route.VaccineEdit -> Opened { VaccineEditScreen(screen.draft, pad) }
                    is Route.Vaccines -> Opened { VaccinesScreen(pad) }
                    is Route.Pharmacy -> Opened { PharmacyScreen(pad) }
                    is Route.PharmacyEdit -> Opened { PharmacyEditScreen(screen.draft, pad) }
                    is Route.VisitEdit -> Opened { VisitEditScreen(screen.draft, pad) }
                    is Route.VisitView -> Opened { VisitScreen(screen.id, pad) }
                    is Route.QuickSheet -> Opened { QuickSheetScreen(screen.personId, screen.days, pad) }
                    is Route.ConsultMode -> Box(Modifier.fillMaxSize()) { ConsultModeScreen(screen) }
                    is Route.FindDrug -> Opened { FindDrugScreen(screen, pad) }
                    is Route.Scan -> Box(Modifier.fillMaxSize()) { ScanScreen(screen) }
                    is Route.Rx -> Opened { RxScreen(screen, pad) }
                    is Route.DrugInfo -> Opened { DrugInfoScreen(screen.cis, screen.code, pad) }
                    is Route.Labs -> Opened { LabsScreen(pad) }
                    is Route.LabRead -> Opened { LabReadScreen(screen, pad) }
                    is Route.LabEdit -> Opened { LabEditScreen(screen.draft, pad) }
                    is Route.LabView -> Opened { LabScreen(screen.id, pad) }
                    is Route.LabCompared -> Opened { LabCompareScreen(screen, pad) }
                    is Route.AnalyteView -> Opened { AnalyteScreen(screen, pad) }
                    is Route.Guides -> Opened { GuidesScreen(pad) }
                    is Route.GuideView -> Opened { GuideScreen(screen.guide, pad) }
                    is Route.GuideEntry -> Opened { GuideEntryScreen(screen.draft, pad) }
                    is Route.PreventionView -> Opened { PreventionScreen(pad) }
                    is Route.Travel -> Opened { TravelScreen(pad) }
                    is Route.Documents -> Opened { DocumentsScreen(pad) }
                    is Route.DocumentView -> Opened { DocumentScreen(screen.id, pad) }
                    is Route.Emergency -> Opened { EmergencyScreen(pad) }
                    else -> Unit
                }
                }
                }
                // Écran en train de disparaître : un second appui ne doit plus rien y déclencher (double enregistrement)
                if (screen != (top ?: nav.tab)) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                })
            }
            androidx.compose.animation.AnimatedVisibility(top == null && !wide, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
                FloatingTabs(nav.tab, behind, Modifier.padding(bottom = navBar + 4.dp)) { nav.tab = it }
            }
            // Au-dessus de la barre flottante ou du bouton d'enregistrement
            Messages(snack, Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = navBar + 80.dp))
        }
    }
}
