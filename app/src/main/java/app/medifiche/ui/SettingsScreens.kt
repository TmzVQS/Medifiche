package app.medifiche.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.medifiche.BuildConfig
import app.medifiche.data.BackupCrypto
import app.medifiche.data.BackupException
import app.medifiche.data.Documents
import app.medifiche.data.Fmt
import app.medifiche.reminders.Moments
import app.medifiche.reminders.EmergencyCard
import app.medifiche.reminders.Reminders
import app.medifiche.update.Updater
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun SettingsScreen(padding: PaddingValues) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val context = LocalContext.current
    var wipe by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MvCard {
            RowItem(Page.REMINDERS.title, "Heures de rappel, stock, péremptions, vaccins", Icons.Default.NotificationsActive, onClick = { nav.push(Route.Sub(Page.REMINDERS)) })
            RowItem(Page.CARE.title, if (app.prefs.careOn) "SMS à ${app.prefs.careName.ifBlank { app.prefs.carePhone }}" else "Un SMS si une prise importante est oubliée", Icons.Default.Sms, onClick = { nav.push(Route.Sub(Page.CARE)) })
            RowItem(Page.HEALTH.title, if (app.prefs.healthOn) "Importe la tension, le poids, le sommeil…" else "Reprendre les mesures d'une montre ou d'une balance", Icons.Default.MonitorHeart, onClick = { nav.push(Route.Sub(Page.HEALTH)) })
            RowItem(Page.DRUG_BASE.title, if (app.bdpm.installed) "${app.prefs.bdpmCount} médicaments, à jour du ${Fmt.date(Instant.ofEpochMilli(app.prefs.bdpmDate).atZone(ZoneId.systemDefault()).toLocalDate())}" else "Pas encore téléchargée",
                Icons.Default.Medication, onClick = { nav.push(Route.Sub(Page.DRUG_BASE)) })
            RowItem(Page.EMERGENCY.title, if (app.prefs.emergencyOnLock) "Visible sur l'écran verrouillé" else "QR code, écran verrouillé", Icons.Default.WarningAmber, c.bad,
                onClick = { nav.push(Route.Emergency) })
        }
        MvCard {
            RowItem(Page.BACKUP.title, app.backup.state.value.last.takeIf { it > 0 }?.let { "Dernière : ${backupAgo(it)}" } ?: "Aucune sauvegarde pour l'instant",
                Icons.Default.Backup, onClick = { nav.push(Route.Sub(Page.BACKUP)) })
            RowItem(Page.LOCK.title, if (app.prefs.lockApp) "Empreinte ou code demandé" else "Désactivé", Icons.Default.Lock, onClick = { nav.push(Route.Sub(Page.LOCK)) })
            RowItem(Page.APPEARANCE.title, null, Icons.Default.Palette, onClick = { nav.push(Route.Sub(Page.APPEARANCE)) })
        }
        MvCard {
            RowItem(Page.UPDATES.title, "Version ${BuildConfig.VERSION_NAME}", Icons.Default.SystemUpdate, onClick = { nav.push(Route.Sub(Page.UPDATES)) })
            RowItem(Page.ABOUT.title, null, Icons.Default.Info, onClick = { nav.push(Route.Sub(Page.ABOUT)) })
        }
        SecondaryButton("Effacer toutes les données", { wipe = true }, icon = Icons.Default.DeleteForever, color = c.bad)
    }
    if (wipe) Confirm("Tout effacer ?", "Toute la famille, les traitements, le journal, les vaccins, l'armoire, les prises de sang, les photos d'ordonnances et les rendez-vous seront effacés de ce téléphone. Les sauvegardes déjà faites ne sont pas touchées.",
        "Tout effacer") { ok ->
        wipe = false
        if (ok) {
            app.labs.stop()
            app.db.deleteAll()
            Documents.prune(context, app.db, now = true)
            app.prefs.forget()
            app.labs.setFolder(null, "")
            app.prefs.onboarded = false
            app.prefs.pendingReminders = emptySet()
            androidx.core.app.NotificationManagerCompat.from(context).cancelAll()
            app.repo.changed()
            nav.home(Tab.HOME)
            (context as? android.app.Activity)?.recreate()
        }
    }
}

fun backupAgo(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "${Fmt.ago(t.toLocalDate())} à ${Fmt.time(t.toLocalTime())}"
}

@Composable
fun SubScreen(page: Page, padding: PaddingValues) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (page) {
            Page.REMINDERS -> RemindersPage()
            Page.CARE -> CarePage()
            Page.HEALTH -> HealthPage()
            Page.DRUG_BASE -> DrugBasePage()
            Page.EMERGENCY -> Unit
            Page.LOCK -> LockPage()
            Page.BACKUP -> BackupPage()
            Page.APPEARANCE -> AppearancePage()
            Page.UPDATES -> UpdatesPage()
            Page.ABOUT -> AboutPage()
        }
    }
}

@Composable
private fun RemindersPage() {
    val app = LocalApp.current
    val c = Palette.colors
    val context = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val p = app.prefs
    var on by remember { mutableStateOf(p.remindersOn) }
    var snooze by remember { mutableStateOf(p.snoozeMin) }
    var repeat by remember { mutableStateOf(p.repeatMin) }
    var stock by remember { mutableStateOf(p.stockAlerts) }
    var expiry by remember { mutableStateOf(p.expiryAlerts) }
    var vacc by remember { mutableStateOf(p.vaccineAlerts) }
    var visit by remember { mutableStateOf(p.visitAlerts) }
    var news by remember { mutableStateOf(p.newsAlerts) }
    var follow by remember { mutableStateOf(p.followAlerts) }
    var prev by remember { mutableStateOf(p.preventionAlerts) }
    MvCard {
        SwitchRow("Rappels de prise", "Une notification à l'heure de chaque prise, avec « Pris », « Plus tard » et « Sauter »", on) {
            on = it; p.remindersOn = it; Reminders.sync(context, window = 0)
        }
        Spacer(Modifier.height(6.dp))
        Text("« Plus tard » repousse de", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        ChipFlow { listOf(5, 10, 15, 30, 60).forEach { m -> Chip("$m min", snooze == m, { snooze = m; p.snoozeMin = m }) } }
        Spacer(Modifier.height(10.dp))
        Text("Si rien n'est noté, rappeler toutes les", style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        ChipFlow { listOf(0 to "Jamais", 15 to "15 min", 30 to "30 min", 60 to "1 h").forEach { (m, l) -> Chip(l, repeat == m, { repeat = m; p.repeatMin = m }) } }
        Text("3 rappels au plus par prise.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
    if (Build.VERSION.SDK_INT >= 31) {
        val am = context.getSystemService(AlarmManager::class.java)
        if (!am.canScheduleExactAlarms()) MvCard(color = c.warn.copy(alpha = 0.12f)) {
            Text("Rappels à la minute près", style = MaterialTheme.typography.titleMedium, color = c.text)
            Text("Android peut retarder les rappels de quelques minutes. Autorisez les « alarmes exactes » pour qu'ils arrivent pile à l'heure.",
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            TextButton({ runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) } }) {
                Text("Autoriser", color = c.accent)
            }
        }
    }
    MvCard {
        Text("Alertes (une fois par jour)", style = MaterialTheme.typography.titleMedium, color = c.text)
        SwitchRow("Stock bas et ordonnance à renouveler", null, stock) { stock = it; p.stockAlerts = it }
        SwitchRow("Médicaments bientôt périmés", null, expiry) { expiry = it; p.expiryAlerts = it }
        SwitchRow("Rappels de vaccins", null, vacc) { vacc = it; p.vaccineAlerts = it }
        SwitchRow("Rendez-vous des prochains jours", null, visit) { visit = it; p.visitAlerts = it }
        SwitchRow("Ruptures et informations de sécurité (ANSM)", null, news) { news = it; p.newsAlerts = it }
        SwitchRow("Comment ça va après un nouveau traitement, relevé de tension", null, follow) { follow = it; p.followAlerts = it; Moments.syncSoon(context) }
        SwitchRow("Dépistages et contrôles à refaire", null, prev) { prev = it; p.preventionAlerts = it }
    }
    MvCard {
        Text("Les rappels n'arrivent pas ?", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Vérifiez que les notifications de Médifiche sont autorisées, et que l'optimisation de la batterie ne la met pas en veille.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        TextButton({
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        }) { Text("Réglages des notifications", color = c.accent) }
        TextButton({ scope.launch {
            val n = withContext(Dispatchers.IO) { Reminders.dailyCheck(context, force = true) }
            nav.toast = when { n == 0 -> "Aucune alerte en ce moment"; !Reminders.canNotify(context) -> "Notifications non autorisées"; n == 1 -> "1 alerte envoyée"; else -> "$n alertes envoyées" }
        } }) { Text("Vérifier les alertes maintenant", color = c.accent) }
    }
}

@Composable
private fun DrugBasePage() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val c = Palette.colors
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(app.prefs.newsAuto) }
    var busy by remember { mutableStateOf(false) }
    MvCard {
        Text("Base de données publique des médicaments", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Publiée par l'ANSM (licence ouverte). Elle sert à reconnaître une boîte par son code, à chercher un médicament par son nom et à afficher sa composition. " +
            "Elle est stockée sur le téléphone : les recherches ne quittent pas le téléphone.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(if (app.bdpm.installed) "${app.prefs.bdpmCount} médicaments · mise à jour du ${Fmt.date(Instant.ofEpochMilli(app.prefs.bdpmDate).atZone(ZoneId.systemDefault()).toLocalDate())}"
            else "Pas encore téléchargée.", color = c.text)
        if (app.bdpm.installed) {
            Text(if (app.prefs.newsDate > 0) "Ruptures et informations de sécurité : ${backupAgo(app.prefs.newsDate)}" else "Ruptures et informations de sécurité : pas encore téléchargées.", color = c.text)
            SwitchRow("Les garder à jour", "Le fichier complet est téléchargé tous les 3 jours : personne ne sait quels médicaments vous prenez", auto) { auto = it; app.prefs.newsAuto = it }
            TextButton({ scope.launch { busy = true; val ok = app.bdpm.newsIfDue(force = true); if (ok) app.repo.changed(); busy = false; nav.toast = if (ok) "Informations à jour" else "Téléchargement impossible" } }, enabled = !busy) { Text(if (busy) "Téléchargement…" else "Mettre à jour maintenant", color = c.accent) }
        }
    }
    DrugBaseCard()
}

@Composable
private fun LockPage() {
    val app = LocalApp.current
    val c = Palette.colors
    var lock by remember { mutableStateOf(app.prefs.lockApp) }
    MvCard {
        SwitchRow("Verrouiller Médifiche", "Empreinte, visage ou code du téléphone demandés à l'ouverture (après 2 minutes hors de l'appli)", lock) {
            lock = it; app.prefs.lockApp = it
        }
        Text("Utile si d'autres personnes utilisent ce téléphone. La fiche d'urgence de l'écran verrouillé reste lisible.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
private fun AppearancePage() {
    val app = LocalApp.current
    val theme by app.prefs.theme.collectAsState()
    MvCard {
        Text("Thème", style = MaterialTheme.typography.titleMedium, color = Palette.colors.text)
        Spacer(Modifier.height(8.dp))
        ChipFlow { listOf(0 to "Comme le téléphone", 1 to "Clair", 2 to "Sombre").forEach { (v, l) -> Chip(l, theme == v, { app.prefs.setTheme(v) }) } }
    }
}

@Composable
private fun UpdatesPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by app.updater.state.collectAsState()
    var auto by remember { mutableStateOf(app.prefs.autoCheckUpdates) }
    MvCard {
        Text("Médifiche ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = c.text)
        if (!app.updater.enabled) {
            Text("Les mises à jour automatiques ne sont pas activées dans cette version.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            return@MvCard
        }
        Spacer(Modifier.height(8.dp))
        when (val s = state) {
            Updater.State.Idle -> Text("Pas encore vérifié", color = c.textSecondary)
            Updater.State.Checking -> Text("Vérification…", color = c.textSecondary)
            Updater.State.UpToDate -> Text("Médifiche est à jour", color = c.good)
            is Updater.State.Available -> {
                Text("Version ${s.release.version} disponible", color = c.text, style = MaterialTheme.typography.titleMedium)
                if (s.release.notes.isNotBlank()) Text(s.release.notes, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
                s.note?.let { Text(it, color = c.bad, style = MaterialTheme.typography.bodySmall) }
                PrimaryButton("Installer", { scope.launch { app.updater.downloadAndInstall(s.release) } })
            }
            is Updater.State.Downloading -> LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth(), color = c.accent)
            Updater.State.Installing -> Text("Installation…", color = c.textSecondary)
            is Updater.State.Error -> Text("Erreur : ${s.message}", color = c.bad)
        }
        TextButton({ scope.launch { app.updater.check() } }) { Text("Vérifier maintenant", color = c.accent) }
        SwitchRow("Vérifier au démarrage", null, auto) { auto = it; app.prefs.autoCheckUpdates = it }
    }
}

@Composable
private fun AboutPage() {
    val c = Palette.colors
    MvCard {
        Text("Médifiche ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleLarge, color = c.text)
        Spacer(Modifier.height(8.dp))
        Text("À quoi ça sert", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Préparer vos rendez-vous médicaux : ce que vous ressentez, depuis quand, ce que vous prenez, vos questions. " +
            "Médifiche ne remplace pas une consultation et ne donne aucun avis médical : elle aide le médecin à aller vite et à bien comprendre votre cas.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        Text("Confidentialité", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text(
            "• Tout reste sur ce téléphone, dans le stockage privé de Médifiche (exclu des sauvegardes d'Android). Pas de compte, pas de cloud, pas de publicité, aucune statistique d'usage.\n" +
                "• Internet ne sert qu'à télécharger la base publique des médicaments (avec les ruptures et informations de sécurité), à ouvrir une page officielle si vous le demandez et à vérifier les mises à jour.\n" +
                "• Vos prises de sang (PDF ou photo) sont lues par le téléphone lui-même, sans Internet. Le dossier que vous choisissez est lu, jamais modifié.\n" +
                "• Un SMS ne part que si vous activez « Prévenir un proche ». Health Connect n'est lu que si vous l'activez.\n" +
                "• Une fiche ou un dossier ne quitte le téléphone que si vous l'envoyez ; les fichiers temporaires sont effacés au bout d'une heure.\n" +
                "• Réglages › Sauvegarde garde une copie chiffrée par votre mot de passe, là où vous le choisissez.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Text("Avertissement", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Médifiche n'est pas un dispositif médical. Elle ne vérifie ni les doses ni les interactions entre médicaments, et n'interprète pas vos analyses : suivez l'ordonnance, la notice et l'avis de votre médecin ou pharmacien. " +
            "En cas d'urgence, appelez le 15 (SAMU) ou le 112.", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(12.dp))
        Text("Sources", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Base de données publique des médicaments (ANSM, licence ouverte Etalab). Lecture des codes : ZXing (Apache 2.0). Lecture des PDF : PDFBox (Apache 2.0). Lecture des photos : Tesseract (Apache 2.0). Prévention : calendrier des vaccinations 2026 (ministère de la Santé) et Assurance maladie. Repère de tension à la maison : Haute Autorité de santé.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
    }
}

// ====================================================================== Sauvegarde

@Composable
private fun BackupPage() {
    val c = Palette.colors
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = app.backup
    val state by b.state.collectAsState()
    var hasPw by remember { mutableStateOf(b.hasPassword) }
    var editPw by remember { mutableStateOf(!b.hasPassword) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var folderName by remember { mutableStateOf(app.prefs.backupFolderName) }
    var auto by remember { mutableStateOf(app.prefs.backupAuto) }
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePw by remember { mutableStateOf("") }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: "Dossier choisi"
        runCatching { b.setFolder(uri, name); folderName = name }.onFailure { note = "Ce dossier ne peut pas être gardé : choisissez-en un autre." }
        if (b.hasPassword) scope.launch { busy = "Sauvegarde…"; b.runNow(); busy = null }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { restoreUri = uri; restorePw = "" } }

    MvCard {
        Text("Vos données ne sont que sur ce téléphone", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("S'il est perdu, cassé ou réinitialisé, tout disparaît. Une sauvegarde est un seul fichier, chiffré par votre mot de passe : personne d'autre ne peut le lire.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(when {
            state.running -> "Sauvegarde en cours…"
            state.last > 0 -> "Dernière sauvegarde : ${backupAgo(state.last)}" + (state.where.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
            else -> "Aucune sauvegarde pour l'instant."
        }, color = if (state.last > 0) c.good else c.bad)
        if (state.error.isNotEmpty()) Text(state.error, style = MaterialTheme.typography.bodySmall, color = c.bad)
    }
    MvCard {
        Text("1. Mot de passe", style = MaterialTheme.typography.titleMedium, color = c.text)
        if (!editPw) {
            Text("Défini. Il sera demandé pour restaurer une sauvegarde.", color = c.good)
            TextButton({ editPw = true; pw = ""; pw2 = "" }) { Text("Changer le mot de passe", color = c.accent) }
        } else {
            Text("Notez-le dans votre gestionnaire de mots de passe : sans lui, une sauvegarde ne peut pas être ouverte.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            OutlinedTextField(pw, { pw = it }, label = { Text("Mot de passe (8 caractères ou plus)") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pw2, { pw2 = it }, label = { Text("Le même, une seconde fois") }, singleLine = true, isError = pw2.isNotEmpty() && pw2 != pw,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            PrimaryButton("Enregistrer le mot de passe", { b.setPassword(pw); hasPw = true; editPw = false; pw = ""; pw2 = "" },
                enabled = pw.length >= BackupCrypto.MIN_PASSWORD && pw == pw2)
        }
    }
    val ready = hasPw && !editPw && busy == null
    MvCard {
        Text("2. Envoyer une sauvegarde", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Vers Proton Drive, un e-mail, une clé USB… choisissez l'appli dans la liste.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Sauvegarder et envoyer…", {
            scope.launch {
                busy = "Préparation…"
                runCatching { b.buildForSharing() }.onSuccess { share(context, it, "application/octet-stream") }
                    .onFailure { note = (it as? BackupException)?.message ?: "Sauvegarde impossible : ${it.message}" }
                busy = null
            }
        }, enabled = ready)
    }
    MvCard {
        Text("3. Sauvegarde automatique", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Une fois par jour dans un dossier du téléphone (ou un cloud qui s'y affiche). Les 7 dernières sont gardées.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Text(if (folderName.isEmpty()) "Aucun dossier choisi." else "Dans « $folderName »", color = if (folderName.isEmpty()) c.textSecondary else c.text)
        Spacer(Modifier.height(6.dp))
        SecondaryButton(if (folderName.isEmpty()) "Choisir un dossier" else "Changer de dossier", {
            pickFolder.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
        })
        if (folderName.isNotEmpty()) TextButton({ b.setFolder(null, ""); folderName = "" }) { Text("Ne plus sauvegarder dans ce dossier", color = c.textSecondary) }
        SwitchRow("Sauvegarder automatiquement", null, auto) { auto = it; app.prefs.backupAuto = it }
        PrimaryButton("Sauvegarder maintenant", { scope.launch { busy = "Sauvegarde…"; b.runNow(); busy = null } },
            enabled = ready && b.hasDestination && !state.running)
    }
    MvCard {
        Text("Restaurer", style = MaterialTheme.typography.titleMedium, color = c.text)
        Text("Sur un nouveau téléphone : installez Médifiche, puis choisissez une sauvegarde. Toutes les données de Médifiche sont remplacées par les siennes.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        SecondaryButton("Choisir une sauvegarde…", { pickFile.launch(arrayOf("*/*")) })
    }
    busy?.let { MvCard { Text(it, color = c.text); LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent) } }
    note?.let { n -> AlertDialog(onDismissRequest = { note = null }, text = { Text(n) }, confirmButton = { TextButton({ note = null }) { Text("OK") } }) }
    restoreUri?.let { uri ->
        var running by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!running) restoreUri = null },
            title = { Text("Restaurer cette sauvegarde ?") },
            text = {
                Column {
                    Text("Les données actuelles de Médifiche seront remplacées.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(restorePw, { restorePw = it }, label = { Text("Mot de passe de la sauvegarde") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (running) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent)
                }
            },
            confirmButton = {
                TextButton(enabled = restorePw.isNotEmpty() && !running, onClick = {
                    scope.launch {
                        running = true
                        val r = runCatching { b.restore(uri, restorePw) }
                        running = false
                        r.onSuccess {
                            restoreUri = null; hasPw = b.hasPassword; editPw = !hasPw
                            note = "Sauvegarde restaurée : faite ${backupAgo(it.created)}, ${it.rows} éléments."
                            EmergencyCard.show(context)
                        }.onFailure { note = (it as? BackupException)?.message ?: "Restauration impossible : ${it.message}" }
                    }
                }) { Text("Restaurer") }
            },
            dismissButton = { TextButton(enabled = !running, onClick = { restoreUri = null }) { Text("Annuler") } },
        )
    }
}
