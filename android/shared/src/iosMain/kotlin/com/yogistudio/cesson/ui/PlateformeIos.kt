package com.yogistudio.cesson.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.yogistudio.cesson.rappels.NotificationsIos
import kotlinx.coroutines.launch
import platform.Foundation.NSURL
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString

actual val NOM_SYSTEME: String = "iOS"

@Composable
actual fun rememberAutorisationNotifications(onResultat: (Boolean) -> Unit): AutorisationNotifications {
    val portee = rememberCoroutineScope()
    val reponse by rememberUpdatedState(onResultat)
    return remember(portee) {
        object : AutorisationNotifications {
            // Réponse d'iOS pas encore arrivée : pas de faux avertissement.
            override fun autorisees() = NotificationsIos.autorisees.value ?: true
            override fun demander() {
                portee.launch { reponse(NotificationsIos.demander()) }
            }
            override fun ouvrirReglages() = ouvrir(UIApplicationOpenNotificationSettingsURLString)
        }
    }
}

/** Ouvre la page de l'app dans Réglages. */
internal fun ouvrir(reglages: String) {
    val url = NSURL.URLWithString(reglages) ?: return
    UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any>(), completionHandler = null)
}

/** Sur iOS, l'app suit seule le thème choisi : le système n'a pas de réglage par app. */
@Composable
actual fun rememberAffichageSysteme(): (String) -> Unit = remember { { _ -> } }

@Composable
actual fun rememberReducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }
