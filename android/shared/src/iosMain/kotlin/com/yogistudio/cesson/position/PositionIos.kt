package com.yogistudio.cesson.position

import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.ui.LocalMessages
import com.yogistudio.cesson.ui.ouvrir
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Instant
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyHundredMeters
import platform.Foundation.NSError
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeIntervalSinceNow
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.NSObject

/**
 * Localisation sur iOS (CoreLocation), un relevé à la fois et seulement pendant l'utilisation de l'app. Tout se passe
 * sur le fil principal, où iOS rend ses réponses.
 */
@OptIn(ExperimentalForeignApi::class)
private object Localisation {
    private var reponse: CompletableDeferred<Unit>? = null
    private var releve: CompletableDeferred<CLLocation?>? = null

    // CLLocationManager ne garde pas son délégué en mémoire : c'est cet objet qui le retient.
    private val delegue = object : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            // Appelé aussi à la création, avant toute réponse.
            if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) reponse?.complete(Unit)
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            releve?.complete(didUpdateLocations.lastOrNull() as? CLLocation)
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            releve?.complete(null)
        }
    }

    private val gestionnaire = CLLocationManager().apply {
        desiredAccuracy = kCLLocationAccuracyHundredMeters // assez pour trier les lieux d'une commune
        delegate = delegue
    }

    fun autorisee(): Boolean = gestionnaire.authorizationStatus.let {
        it == kCLAuthorizationStatusAuthorizedWhenInUse || it == kCLAuthorizationStatusAuthorizedAlways
    }

    /** Pose la question d'iOS, une seule fois dans la vie de l'app : ensuite, le choix se change dans Réglages. */
    suspend fun demanderAutorisation() {
        if (gestionnaire.authorizationStatus != kCLAuthorizationStatusNotDetermined) return
        val attente = reponse?.takeIf { it.isActive } ?: CompletableDeferred<Unit>().also {
            reponse = it
            gestionnaire.requestWhenInUseAuthorization()
        }
        attente.await()
    }

    /** Vrai si une position a été obtenue. */
    suspend fun localiser(ageMaxS: Int = AGE_MAX_TRI_S): Boolean {
        if (!autorisee()) return false
        val recente = gestionnaire.location?.takeIf { it.timestamp.timeIntervalSinceNow > -ageMaxS.toDouble() }
        val lieu = recente ?: withTimeoutOrNull(15_000) { relever() }
            ?: gestionnaire.location?.takeIf { ageMaxS >= AGE_MAX_TRI_S } ?: return false
        Position.retenir(lieu.coordinate.useContents { Coord(latitude, longitude) },
            Instant.fromEpochMilliseconds((lieu.timestamp.timeIntervalSince1970 * 1000).toLong()))
        return true
    }

    /** Plusieurs cartes peuvent demander la position en même temps : elles attendent le même relevé. */
    private suspend fun relever(): CLLocation? {
        val attente = releve?.takeIf { it.isActive } ?: CompletableDeferred<CLLocation?>().also { releve = it }
        gestionnaire.requestLocation()
        return attente.await()
    }
}

@Composable
actual fun rememberDemandePosition(ageMaxS: Int): DemandePosition {
    val portee = rememberCoroutineScope()
    val messages = LocalMessages.current
    var enCours by remember { mutableStateOf(false) }
    var echec by remember { mutableStateOf(false) }
    return DemandePosition(enCours, echec) {
        portee.launch {
            echec = false
            Localisation.demanderAutorisation()
            if (!Localisation.autorisee()) {
                echec = true
                // iOS ne repose jamais la question : seul Réglages permet de revenir sur un refus.
                val choix = messages?.showSnackbar("La localisation est refusée à Cesson'App.", actionLabel = "Réglages")
                if (choix == SnackbarResult.ActionPerformed) ouvrir(UIApplicationOpenSettingsURLString)
                return@launch
            }
            enCours = true
            try { echec = !Localisation.localiser(ageMaxS) } finally { enCours = false }
        }
    }
}

/** Relève la position sans rien demander, si l'autorisation est déjà donnée et la position pas encore connue. */
@Composable
actual fun LocaliserSiAutorise() {
    LaunchedEffect(Unit) { if (Position.actuelle.value == null) Localisation.localiser() }
}
