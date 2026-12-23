package com.yogistudio.cesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.window.ComposeUIViewController
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.DossierIos
import com.yogistudio.cesson.core.donnees.clientHttpIos
import com.yogistudio.cesson.core.preferences.PreferencesLocales
import com.yogistudio.cesson.core.signalement.ContexteSignalement
import com.yogistudio.cesson.core.signalement.Signaleur
import com.yogistudio.cesson.core.texte.encoderFormulaire
import com.yogistudio.cesson.core.ui.CessonTheme
import com.yogistudio.cesson.position.LocaliserSiAutorise
import com.yogistudio.cesson.pratique.EnvoiSignalement
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.transport.ClientStar
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.ui.EcranCarte
import com.yogistudio.cesson.ui.RacineCesson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice
import platform.UIKit.UIViewController

/** Une seule instance par lancement : DataStore refuse d'ouvrir deux fois le même fichier. */
private val services: ServicesCesson by lazy(::creerServices)
private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/**
 * L'écran de l'app iOS (appelé par iosApp/iosApp/CessonApp.swift). Les données sont relues au lancement et à chaque
 * retour dans l'app.
 *
 * Captures de la CI : « -ecran environnement », « -ecran carte » ou « -ecran balade:cote-jardin » au lancement ouvre
 * cet écran, sans intro ni guide.
 */
fun CessonViewController(): UIViewController {
    val capture = NSUserDefaults.standardUserDefaults.stringForKey("ecran")
    if (capture != null) portee.launch {
        services.preferences.marquerGuideVu()
        services.preferences.enregistrerIntroDemarrage(false)
    }
    return ComposeUIViewController {
        LaunchedEffect(Unit) { services.depot.chargerCache() }
        LifecycleEventEffect(Lifecycle.Event.ON_START) { portee.launch { services.depot.rafraichir() } }
        val signaleur = remember { Signaleur(::ouvrirMail) }
        var onglet by remember { mutableStateOf(capture) }
        val liens = LocalUriHandler.current
        CompositionLocalProvider(LocalUriHandler provides remember(liens) { LiensIos(liens) }) {
            when {
                capture == "carte" -> CessonTheme(false) { LocaliserSiAutorise(); SousLaBarre { EcranCarte(services) } }
                capture?.startsWith("balade:") == true -> CessonTheme(false) { SousLaBarre { EcranCarte(services, capture.removePrefix("balade:")) } }
                else -> RacineCesson(services, signaleur, onglet) { onglet = null }
            }
        }
    }
}

/** Dans l'app, la carte est sous la barre de titre ; seule sur une capture, elle doit éviter l'heure et la batterie. */
@Composable
private fun SousLaBarre(contenu: @Composable () -> Unit) = Box(Modifier.statusBarsPadding()) { contenu() }

private fun info(cle: String): String = NSBundle.mainBundle.objectForInfoDictionaryKey(cle) as? String ?: ""

private fun creerServices(): ServicesCesson {
    val dossier = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    val client = clientHttpIos()
    val donneesUrl = info("CessonDonneesUrl")
    return ServicesCesson(
        depot = DepotModules(donneesUrl, DossierIos("$dossier/donnees"), client),
        preferences = PreferencesLocales(PreferenceDataStoreFactory.createWithPath { "$dossier/preferences.preferences_pb".toPath() }),
        star = ClientStar(client, cle = info("CessonStarCle").filter { it.isLetterOrDigit() }),
        envoiSignalement = EnvoiSignalement(clientHttpIos(delaiSecondes = 60.0)),
        rappels = SansRappels,
        infos = InfosApp(info("CFBundleShortVersionString"), info("CFBundleVersion").toIntOrNull() ?: 0, debug = false,
            contact = info("CessonContact"), donneesUrl = donneesUrl),
    )
}

/** « geo: » n'existe pas sur iOS : ces liens s'ouvrent dans Plans. */
private class LiensIos(private val systeme: UriHandler) : UriHandler {
    override fun openUri(uri: String) = systeme.openUri(if (uri.startsWith("geo:")) lienPlans(uri) else uri)
}

/** « geo:48.1,-1.6?q=48.1,-1.6(Mairie) » et « geo:0,0?q=pharmacie » (texte déjà encodé) en lien d'Apple Plans. */
internal fun lienPlans(geo: String): String {
    val point = geo.removePrefix("geo:").substringBefore('?')
    val q = geo.substringAfter("?q=", "")
    val nom = if ('(' in q) q.substringAfter('(').removeSuffix(")") else q
    return "https://maps.apple.com/?" + listOfNotNull(
        "ll=$point".takeIf { point != "0,0" },
        "q=${nom.ifEmpty { point }}",
    ).joinToString("&")
}

/** La messagerie s'ouvre avec un message prérempli : rien ne part sans action de l'utilisateur. */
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
        appendLine("App : ${services.infos.version} (${services.infos.build}), iOS ${UIDevice.currentDevice.systemVersion}")
    }
    fun encoder(s: String) = encoderFormulaire(s).replace("+", "%20")
    val url = NSURL.URLWithString("mailto:${services.infos.contact}?subject=${encoder("Cesson'App : ${contexte.sujet}")}&body=${encoder(corps)}") ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

/** Provisoire (étape 9 du portage) : aucune notification sur iOS, les favoris et réglages s'enregistrent seulement. */
private object SansRappels : Rappels {
    override suspend fun planifierCollecte() {}
    override suspend fun planifierMeteoMatin() {}
    override suspend fun planifierAir() {}
    override suspend fun verifierAir() {}
    override suspend fun planifierSpectacles() {}
    override suspend fun verifierSpectacles() {}
    override suspend fun basculerSpectacleFavori(id: String) = services.preferences.basculerSpectacleFavori(id)
    override suspend fun enregistrerTrainsFavoris(favoris: List<TrainFavori>) {}
    override suspend fun armerAlerteBus(alerte: AlerteBus) {}
    override suspend fun annulerAlerteBus() {}
}
