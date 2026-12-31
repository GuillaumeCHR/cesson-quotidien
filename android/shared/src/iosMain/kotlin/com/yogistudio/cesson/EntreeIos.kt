package com.yogistudio.cesson

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.yogistudio.cesson.rappels.EssaiRappels
import com.yogistudio.cesson.rappels.NotificationsIos
import com.yogistudio.cesson.transport.ClientStar
import com.yogistudio.cesson.ui.EcranCarte
import com.yogistudio.cesson.ui.RacineCesson
import com.yogistudio.cesson.widget.AideWidget
import com.yogistudio.cesson.widget.WidgetIos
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
import kotlin.experimental.ExperimentalNativeApi

/**
 * L'écran de l'app iOS (appelé par iosApp/iosApp/CessonApp.swift). Les données sont relues au lancement et à chaque
 * retour dans l'app.
 *
 * Captures de la CI : « -ecran environnement », « -ecran carte » ou « -ecran balade:cote-jardin » au lancement ouvre
 * cet écran, sans intro ni guide.
 */
@OptIn(ExperimentalNativeApi::class)
fun CessonViewController(): UIViewController {
    val services = AppIos.services
    val portee = AppIos.portee
    val capture = NSUserDefaults.standardUserDefaults.stringForKey("ecran")
    if (capture != null) portee.launch {
        services.preferences.marquerGuideVu()
        services.preferences.enregistrerIntroDemarrage(false)
    }
    return ComposeUIViewController {
        LaunchedEffect(Unit) { services.depot.chargerCache() }
        LifecycleEventEffect(Lifecycle.Event.ON_START) {
            portee.launch {
                NotificationsIos.lireAutorisation() // peut avoir changé dans Réglages
                services.depot.rafraichir()
                AppIos.rappels.passer(arrierePlan = false)
            }
        }
        // On quitte l'app : le widget reprend les réglages et les données du moment.
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { portee.launch { WidgetIos.actualiser(services) } }
        val signaleur = remember { Signaleur(::ouvrirMail) }
        var onglet by remember { mutableStateOf(capture) }
        val touchee by NotificationsIos.ongletDemande.collectAsState()
        LaunchedEffect(touchee) { touchee?.let { onglet = it; NotificationsIos.ongletDemande.value = null } }
        val liens = LocalUriHandler.current
        CompositionLocalProvider(LocalUriHandler provides remember(liens) { LiensIos(liens) }) {
            when {
                capture == "carte" -> CessonTheme(false) { LocaliserSiAutorise(); SousLaBarre { EcranCarte(services) } }
                capture?.startsWith("balade:") == true -> CessonTheme(false) { SousLaBarre { EcranCarte(services, capture.removePrefix("balade:")) } }
                capture == "rappels" && Platform.isDebugBinary -> CessonTheme(false) { SousLaBarre { EssaiRappels(services) } }
                else -> RacineCesson(services, signaleur, onglet) { onglet = null }
            }
        }
    }
}

/** Vie privée : dite telle quelle dans « À propos » (voir backend/cesson/reveils). */
private const val MENTION_ALERTES = "Pour les alertes et le widget, iOS a besoin que notre serveur réveille l'app. Il garde pour cela " +
    "un numéro anonyme donné par Apple, sans savoir qui vous êtes ni quelles alertes vous suivez. Il l'efface quand vous les coupez."

/** Dans l'app, la carte est sous la barre de titre ; seule sur une capture, elle doit éviter l'heure et la batterie. */
@Composable
private fun SousLaBarre(contenu: @Composable () -> Unit) = Box(Modifier.statusBarsPadding()) { contenu() }

private fun info(cle: String): String = NSBundle.mainBundle.objectForInfoDictionaryKey(cle) as? String ?: ""

internal fun creerServices(rappels: Rappels): ServicesCesson {
    val dossier = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    val client = clientHttpIos()
    val donneesUrl = info("CessonDonneesUrl")
    return ServicesCesson(
        depot = DepotModules(donneesUrl, DossierIos("$dossier/donnees"), client),
        preferences = PreferencesLocales(PreferenceDataStoreFactory.createWithPath { "$dossier/preferences.preferences_pb".toPath() }),
        star = ClientStar(client, cle = info("CessonStarCle").filter { it.isLetterOrDigit() }),
        envoiSignalement = EnvoiSignalement(clientHttpIos(delaiSecondes = 60.0)),
        rappels = rappels,
        infos = InfosApp(info("CFBundleShortVersionString"), info("CFBundleVersion").toIntOrNull() ?: 0, debug = false,
            contact = info("CessonContact"), donneesUrl = donneesUrl, mentionAlertes = MENTION_ALERTES),
        reglageWidget = { AideWidget() },
    )
}

/** « geo: » et « google.navigation: » n'existent pas sur iOS : ces liens s'ouvrent dans Plans. */
private class LiensIos(private val systeme: UriHandler) : UriHandler {
    override fun openUri(uri: String) = systeme.openUri(when {
        uri.startsWith("geo:") -> lienPlans(uri)
        uri.startsWith("google.navigation:") -> lienPlansAPied(uri)
        else -> uri
    })
}

/** « google.navigation:q=48.1,-1.6&mode=w » (lienAPied) en itinéraire à pied dans Apple Plans. */
internal fun lienPlansAPied(navigation: String): String =
    "https://maps.apple.com/?daddr=${navigation.substringAfter("q=").substringBefore('&')}&dirflg=w"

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
        appendLine("App : ${AppIos.services.infos.version} (${AppIos.services.infos.build}), iOS ${UIDevice.currentDevice.systemVersion}")
    }
    fun encoder(s: String) = encoderFormulaire(s).replace("+", "%20")
    val url = NSURL.URLWithString("mailto:${AppIos.services.infos.contact}?subject=${encoder("Cesson'App : ${contexte.sujet}")}&body=${encoder(corps)}") ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}
