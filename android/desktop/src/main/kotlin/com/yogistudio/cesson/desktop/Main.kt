package com.yogistudio.cesson.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yogistudio.cesson.InfosApp
import com.yogistudio.cesson.Rappels
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.DossierFichiers
import com.yogistudio.cesson.core.donnees.clientHttp
import com.yogistudio.cesson.core.preferences.PreferencesLocales
import com.yogistudio.cesson.core.signalement.ContexteSignalement
import com.yogistudio.cesson.core.signalement.Signaleur
import com.yogistudio.cesson.core.texte.encoderFormulaire
import com.yogistudio.cesson.pratique.EnvoiSignalement
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.transport.ClientStar
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.ui.RacineCesson
import okhttp3.Cache
import okhttp3.OkHttpClient
import okio.Path.Companion.toPath
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Cesson'App dans une fenêtre au format d'un téléphone (412 × 892 dp, comme un Pixel), pour retoucher l'interface
 * sur Linux. Données réelles ; préférences et cache à part de tout téléphone, dans ~/.local/share/cessonapp-desktop
 * et ~/.cache/cessonapp-desktop. Ni notifications, ni GPS, ni appareil photo, ni fond de carte.
 */
fun main() {
    val services = creerServices()
    application {
        LaunchedEffect(Unit) {
            services.depot.chargerCache()
            services.depot.rafraichir()
        }
        val etat = rememberWindowState(size = DpSize(412.dp, 892.dp))
        val signaleur = remember { Signaleur(::ouvrirMail) }
        Window(onCloseRequest = ::exitApplication, state = etat, title = "Cesson'App (desktop)") {
            RacineCesson(services, signaleur)
        }
    }
}

private fun dossierXdg(variable: String, defaut: String): File =
    File(System.getenv(variable)?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/" + defaut), "cessonapp-desktop")

private fun creerServices(): ServicesCesson {
    val donnees = dossierXdg("XDG_DATA_HOME", ".local/share").apply { mkdirs() }
    val cache = dossierXdg("XDG_CACHE_HOME", ".cache").apply { mkdirs() }
    val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .cache(Cache(File(cache, "http"), 5L * 1024 * 1024))
        .build()
    val client = clientHttp(okHttp)
    val donneesUrl = System.getProperty("cesson.donneesUrl") ?: "http://127.0.0.1:8000/"
    val preferences = PreferencesLocales(
        PreferenceDataStoreFactory.createWithPath { File(donnees, "preferences.preferences_pb").absolutePath.toPath() },
    )
    return ServicesCesson(
        depot = DepotModules(donneesUrl, DossierFichiers(File(donnees, "donnees")), client),
        preferences = preferences,
        star = ClientStar(client, cle = System.getProperty("cesson.starCle").orEmpty()),
        envoiSignalement = EnvoiSignalement(client),
        rappels = SansRappels,
        infos = InfosApp("desktop", 0, debug = true, contact = System.getProperty("cesson.contact") ?: "", donneesUrl = donneesUrl),
    )
}

/** Desktop : aucune notification, les réglages s'enregistrent seulement. */
private object SansRappels : Rappels {
    override suspend fun planifierCollecte() {}
    override suspend fun planifierMeteoMatin() {}
    override suspend fun planifierAir() {}
    override suspend fun verifierAir() {}
    override suspend fun planifierSpectacles() {}
    override suspend fun verifierSpectacles() {}
    override suspend fun basculerSpectacleFavori(id: String) {}
    override suspend fun enregistrerTrainsFavoris(favoris: List<TrainFavori>) {}
    override suspend fun suivrePerturbationsTrains(zones: Set<String>, suivies: Boolean) {}
    override suspend fun armerAlerteBus(alerte: AlerteBus) {}
    override suspend fun annulerAlerteBus() {}
}

/** Comme sur Android : la messagerie s'ouvre avec un message prérempli, rien ne part tout seul. */
private fun ouvrirMail(contexte: ContexteSignalement) {
    val corps = buildString {
        appendLine("(Décrivez ici votre idée ou l'erreur constatée.)")
        appendLine()
        contexte.module?.let { appendLine("Module : $it") }
        contexte.details.forEach { appendLine(it) }
        appendLine("App : desktop")
    }
    val adresse = System.getProperty("cesson.contact").orEmpty()
    val uri = "mailto:$adresse?subject=${encoderFormulaire("Cesson'App : ${contexte.sujet}").replace("+", "%20")}" +
        "&body=${encoderFormulaire(corps).replace("+", "%20")}"
    runCatching { Desktop.getDesktop().mail(URI(uri)) }.onFailure { println("Signalement : $contexte") }
}
