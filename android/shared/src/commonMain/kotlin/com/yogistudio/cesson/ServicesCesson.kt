package com.yogistudio.cesson

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.preferences.PreferencesLocales
import com.yogistudio.cesson.pratique.EnvoiSignalement
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.transport.ClientStar
import com.yogistudio.cesson.transport.TrainFavori

/** Version et adresses de l'app, fixées à la compilation (BuildConfig sur Android). */
class InfosApp(
    val version: String,
    val build: Int,
    val debug: Boolean,
    val contact: String,
    val donneesUrl: String,
    /** Ce que notre serveur garde pour les alertes, dit dans le guide et « À propos » (iOS) ; null s'il ne garde rien. */
    val mentionAlertes: String? = null,
)

/** Infos de version pour les écrans (À propos, Générique), fournies par [com.yogistudio.cesson.ui.RacineCesson]. */
val LocalInfosApp = staticCompositionLocalOf<InfosApp> { error("InfosApp non fournies") }

/**
 * Notifications calculées sur l'appareil, que les écrans recalent quand un réglage change. Sur Android, WorkManager
 * (module app) ; sur iOS, notifications programmées et réveils silencieux (RappelsIos).
 */
interface Rappels {
    suspend fun planifierCollecte()
    suspend fun planifierMeteoMatin()
    suspend fun planifierAir()
    suspend fun verifierAir()
    suspend fun planifierSpectacles()
    suspend fun verifierSpectacles()
    /** Ajoute ou retire un favori (spectacle, match, séance), sans rappeler celui qu'on vient de choisir. */
    suspend fun basculerSpectacleFavori(id: String)
    suspend fun enregistrerTrainsFavoris(favoris: List<TrainFavori>)
    /** Notifications des perturbations SNCF, par zone (Bretagne, Paris). */
    suspend fun suivrePerturbationsTrains(zones: Set<String>, suivies: Boolean)
    suspend fun armerAlerteBus(alerte: AlerteBus)
    suspend fun annulerAlerteBus()
}

/** Conteneur de dépendances des écrans, sans framework : fourni par l'app de chaque plateforme. */
class ServicesCesson(
    val depot: DepotModules,
    val preferences: PreferencesLocales,
    val star: ClientStar,
    val envoiSignalement: EnvoiSignalement,
    val rappels: Rappels,
    val infos: InfosApp,
    /** Réglage du widget d'écran d'accueil, null sans widget (desktop). */
    val reglageWidget: (@Composable () -> Unit)? = null,
)
