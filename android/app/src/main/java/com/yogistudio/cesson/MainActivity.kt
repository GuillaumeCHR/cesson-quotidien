package com.yogistudio.cesson

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import com.yogistudio.cesson.widget.actualiserWidgets
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.yogistudio.cesson.core.signalement.ContexteSignalement
import com.yogistudio.cesson.core.signalement.Signaleur
import com.yogistudio.cesson.rappels.RappelsCollecte
import com.yogistudio.cesson.ui.RacineCesson
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        /** Onglet à ouvrir, depuis une notification (alerte maladies virales). */
        const val EXTRA_ONGLET = "onglet"
    }

    /** Onglet demandé par la dernière notification touchée, consommé par AppCesson. */
    private var ongletDemande by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ONGLET)?.let { ongletDemande = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) ongletDemande = intent.getStringExtra(EXTRA_ONGLET)
        val app = application as CessonApp
        lifecycleScope.launch {
            app.depot.chargerCache()
            app.depot.rafraichir()
            // Calendrier peut-être neuf : on recale le prochain rappel (sans effet s'il est désactivé).
            RappelsCollecte.planifier(app)
            // Météo du matin : prochaine notification recalée (sans effet si elle est désactivée).
            com.yogistudio.cesson.rappels.MeteoMatin.planifier(app)
            // Version de test : `adb shell am start -n com.yogistudio.cesson.debug/com.yogistudio.cesson.MainActivity
            // --ez forcer_meteo_matin true` envoie la météo du matin tout de suite.
            if (BuildConfig.DEBUG && intent.getBooleanExtra("forcer_meteo_matin", false)) {
                com.yogistudio.cesson.rappels.MeteoMatin.envoyerSiBesoin(app, Clock.System.now(), forcer = true)
            }
            // Alertes pollens et pollution : prochain contrôle recalé, et vérification avec les données fraîches.
            com.yogistudio.cesson.rappels.AlertesAir.planifier(app)
            com.yogistudio.cesson.rappels.AlertesAir.verifier(app)
            // Trains et spectacles favoris : horaires et agenda peut-être neufs.
            com.yogistudio.cesson.rappels.AlertesTrains.planifier(app)
            com.yogistudio.cesson.rappels.AlertesTrains.verifier(app)
            com.yogistudio.cesson.rappels.RappelsSpectacles.planifier(app)
            com.yogistudio.cesson.rappels.RappelsSpectacles.verifier(app)
            // Données fraîches : le widget d'écran d'accueil en profite aussitôt.
            actualiserWidgets(app)
        }
        setContent { RacineCesson(app.services, Signaleur(::ouvrirMail), ongletDemande) { ongletDemande = null } }
    }

    /** On quitte l'app : le widget reprend les réglages (alertes, seuils, favoris) et les données du moment. */
    override fun onStop() {
        super.onStop()
        lifecycleScope.launch { actualiserWidgets(application) }
    }

    /** Ouvre l'application mail avec un message pré-rempli. Rien ne part sans action de l'utilisateur. */
    private fun ouvrirMail(contexte: ContexteSignalement) {
        val corps = buildString {
            appendLine("Bonjour,")
            appendLine()
            appendLine("(Décrivez ici votre idée ou l'erreur constatée.)")
            appendLine()
            appendLine()
            appendLine("— Contexte, modifiable ou supprimable —")
            contexte.module?.let { appendLine("Module : $it") }
            contexte.details.forEach { appendLine(it) }
            appendLine("App : ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE}")
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(BuildConfig.CONTACT))
            putExtra(Intent.EXTRA_SUBJECT, "Cesson'App : ${contexte.sujet}")
            putExtra(Intent.EXTRA_TEXT, corps)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Aucune application mail. Écrivez-nous à ${BuildConfig.CONTACT}", Toast.LENGTH_LONG).show()
        }
    }
}
