package app.medifiche

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.medifiche.reminders.EmergencyCard
import app.medifiche.ui.EmergencyCardView
import app.medifiche.ui.MedificheTheme
import app.medifiche.ui.Palette
import app.medifiche.ui.SecondaryButton

/**
 * Fiche d'urgence lisible par-dessus l'écran verrouillé (depuis la notification),
 * sans donner accès au reste de l'appli.
 */
class EmergencyActivity : ComponentActivity() {
    /** Rouverte depuis la notification : informations relues (allergies, traitements à jour). */
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); recreate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        val app = application as MedificheApp
        val p = EmergencyCard.person(this)
        val lines = p?.let { EmergencyCard.lines(it, app.db.treatments(it.id, withArchived = false)) } ?: emptyList()
        setContent {
            MedificheTheme(1) {
                val c = Palette.colors
                Column(Modifier.fillMaxSize().background(c.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    if (lines.isEmpty()) Text("Aucune fiche d'urgence.", color = c.text)
                    else EmergencyCardView(lines, big = true)
                    Spacer(Modifier.height(16.dp))
                    Text("En cas d'urgence : 15 (SAMU) ou 112.", color = c.text, fontSize = 18.sp)
                    Spacer(Modifier.height(16.dp))
                    SecondaryButton("Fermer", { finish() })
                }
            }
        }
    }
}
