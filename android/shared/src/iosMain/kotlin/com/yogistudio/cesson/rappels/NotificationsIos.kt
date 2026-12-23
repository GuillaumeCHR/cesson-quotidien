package com.yogistudio.cesson.rappels

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionProvisional
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume
import kotlin.time.Duration

/** Le centre de notifications d'iOS : autorisation, envoi immédiat ou programmé, ouverture depuis une notification. */
internal object NotificationsIos {
    private const val CLE_ONGLET = "onglet"
    private val centre = UNUserNotificationCenter.currentNotificationCenter()

    /** Dernière réponse connue ; null tant qu'iOS n'a pas répondu (il ne répond qu'en différé). */
    val autorisees = mutableStateOf<Boolean?>(null)

    /** Onglet à ouvrir, demandé par la notification touchée. */
    val ongletDemande = MutableStateFlow<String?>(null)

    // Le centre ne garde pas son délégué en mémoire : c'est cet objet qui le retient.
    private val delegue = object : NSObject(), UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter, willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
        ) = withCompletionHandler( // app ouverte : iOS tairait la notification
            UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)

        override fun userNotificationCenter(
            center: UNUserNotificationCenter, didReceiveNotificationResponse: UNNotificationResponse, withCompletionHandler: () -> Unit,
        ) {
            ongletDemande.value = didReceiveNotificationResponse.notification.request.content.userInfo[CLE_ONGLET] as? String
            withCompletionHandler()
        }
    }

    /** À appeler avant la fin du lancement, sinon la notification qui a ouvert l'app est perdue. */
    fun demarrer() {
        centre.delegate = delegue
    }

    private suspend fun statut(): Long = suspendCancellableCoroutine { suite ->
        centre.getNotificationSettingsWithCompletionHandler { suite.resume(it?.authorizationStatus ?: UNAuthorizationStatusNotDetermined) }
    }

    suspend fun lireAutorisation(): Boolean {
        val ok = statut() in listOf(UNAuthorizationStatusAuthorized, UNAuthorizationStatusProvisional, UNAuthorizationStatusEphemeral)
        surLePrincipal { autorisees.value = ok }
        return ok
    }

    /** Pose la question d'iOS, une seule fois dans la vie de l'app : après un refus, elle rend faux sans rien montrer. */
    suspend fun demander(discretes: Boolean = false): Boolean {
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionSound or (if (discretes) UNAuthorizationOptionProvisional else 0u)
        val ok = suspendCancellableCoroutine { suite ->
            centre.requestAuthorizationWithOptions(options) { accordee, _ -> suite.resume(accordee) }
        }
        surLePrincipal { autorisees.value = ok }
        return ok
    }

    /** Une notification de même [id] remplace la précédente. [dans] : délai, ou null pour tout de suite. */
    fun envoyer(id: String, titre: String, texte: String, groupe: String, onglet: String? = null, dans: Duration? = null) {
        val contenu = UNMutableNotificationContent().apply {
            setTitle(titre)
            setBody(texte)
            setSound(UNNotificationSound.defaultSound)
            setThreadIdentifier(groupe)
            if (onglet != null) setUserInfo(mapOf(CLE_ONGLET to onglet))
        }
        val quand = dans?.let { UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(maxOf(1.0, it.inWholeMilliseconds / 1000.0), repeats = false) }
        centre.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, contenu, quand), withCompletionHandler = null)
    }

    /** Notifications programmées, pas encore affichées. */
    suspend fun programmees(): List<UNNotificationRequest> = suspendCancellableCoroutine { suite ->
        centre.getPendingNotificationRequestsWithCompletionHandler { suite.resume(it.orEmpty().filterIsInstance<UNNotificationRequest>()) }
    }

    fun deprogrammer(ids: List<String>) = centre.removePendingNotificationRequestsWithIdentifiers(ids)

    private fun surLePrincipal(bloc: () -> Unit) = dispatch_async(dispatch_get_main_queue(), bloc)
}
