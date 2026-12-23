package com.yogistudio.cesson.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.eau.vigicrues
import com.yogistudio.cesson.environnement.CouleurVigilance
import com.yogistudio.cesson.environnement.NiveauEpidemie
import com.yogistudio.cesson.environnement.epidemies
import com.yogistudio.cesson.environnement.episodesPollution
import com.yogistudio.cesson.environnement.mentionSource
import com.yogistudio.cesson.environnement.meteo
import com.yogistudio.cesson.environnement.pollens
import com.yogistudio.cesson.environnement.qualiteAir
import com.yogistudio.cesson.environnement.vigilanceMeteo
import com.yogistudio.cesson.pratique.bacsARappeler
import com.yogistudio.cesson.pratique.collecte
import com.yogistudio.cesson.rappels.AlertesTrains
import com.yogistudio.cesson.rappels.RappelsSpectacles
import com.yogistudio.cesson.transport.POLE_VIASILVA
import com.yogistudio.cesson.transport.trains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Instant

/** Tout ce que le widget affiche, pour ses deux tailles. */
data class ContenuWidget(val bandeau: BandeauWidget, val informations: List<TuileWidget> = emptyList())

/** Change à chaque demande d'actualisation : un widget en cours d'affichage relit alors le cache et les réglages. */
internal val versionWidget = MutableStateFlow(0)

/** Redessine les widgets avec les données en cache et les réglages du moment. */
suspend fun actualiserWidgets(context: Context) {
    versionWidget.update { it + 1 }
    runCatching { WidgetCesson().updateAll(context.applicationContext) }
}

private suspend fun <T> dispo(f: Flow<EtatModule<T>>): EtatModule.Disponible<T>? = f.first() as? EtatModule.Disponible

suspend fun lireContenu(app: CessonApp, maintenant: Instant = Clock.System.now()): ContenuWidget = withContext(Dispatchers.Default) {
    val d = app.depot
    val arret = app.preferences.arretSuivi.first() ?: POLE_VIASILVA
    val departs = withTimeoutOrNull(8_000) { runCatching { app.star.departs(arret) }.getOrNull() }
    ContenuWidget(
        construireBandeau(app, maintenant),
        informations(maintenant, departs, app.preferences.lignePreferee.first(), dispo(d.trains())?.fichier?.donnees,
            dispo(d.collecte())?.fichier?.donnees),
    )
}

/** Le contenu d'une ligne seulement, sans réseau (aperçu des Réglages). */
suspend fun lireBandeau(app: CessonApp, maintenant: Instant = Clock.System.now()): BandeauWidget = withContext(Dispatchers.Default) {
    construireBandeau(app, maintenant)
}

private suspend fun construireBandeau(app: CessonApp, maintenant: Instant): BandeauWidget {
    val vigilances = lireVigilances(app, maintenant)
    return bandeau(maintenant, dispo(app.depot.meteo())?.fichier?.donnees, vigilances?.first.orEmpty() + lireAlertes(app, maintenant), vigilances?.second)
}

/** Vigilances de Météo-France et leur mention de source, ou null s'il n'y en a pas. */
private suspend fun lireVigilances(app: CessonApp, maintenant: Instant): Pair<List<TuileWidget>, String>? {
    val p = app.preferences
    val d = dispo(app.depot.vigilanceMeteo())?.takeIf { !it.fraicheur.estPerimee(maintenant) }?.fichier?.donnees ?: return null
    // Sans notification de vigilance, le widget la montre quand même, dès le jaune.
    val seuil = if (p.alerteVigilanceActive.first()) runCatching { CouleurVigilance.valueOf(p.seuilVigilance.first()) }.getOrNull() else null
    return alertesVigilance(d, maintenant, seuil ?: CouleurVigilance.JAUNE).takeIf { it.isNotEmpty() }?.let { it to d.mentionSource() }
}

/**
 * Hors vigilance météo (voir lireVigilances) : la vigilance crues, toujours ; les autres alertes seulement si leur notification est activée, au seuil
 * choisi. Une donnée périmée n'alerte pas, comme pour les notifications.
 */
private suspend fun lireAlertes(app: CessonApp, maintenant: Instant): List<TuileWidget> {
    val p = app.preferences
    val d = app.depot
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    suspend fun <T> frais(f: Flow<EtatModule<T>>): T? = dispo(f)?.takeIf { !it.fraicheur.estPerimee(maintenant) }?.fichier?.donnees
    return buildList {
        frais(d.vigicrues())?.let(::alerteCrues)?.let(::add)
        if (p.alerteEpisodesActive.first()) frais(d.episodesPollution())?.let { alerteEpisode(it, aujourdhui) }?.let(::add)
        if (p.alerteQualiteAirActive.first()) frais(d.qualiteAir())?.let { alerteAir(it, aujourdhui, p.seuilQualiteAir.first()) }?.let(::add)
        if (p.alertePollensActive.first()) frais(d.pollens())?.let { alertePollens(it, aujourdhui, p.seuilPollens.first()) }?.let(::add)
        val maladies = p.alertesMaladiesVirales.first()
        if (maladies.isNotEmpty()) frais(d.epidemies())?.let {
            val niveau = runCatching { NiveauEpidemie.valueOf(p.seuilMaladiesVirales.first()) }.getOrDefault(NiveauEpidemie.TRES_ELEVE)
            addAll(alertesMaladies(it, maladies, niveau))
        }
        if (p.rappelCollecteActif.first()) dispo(d.collecte())?.let { alerteCollecte(bacsARappeler(it.fichier.donnees, maintenant)) }?.let(::add)
        AlertesTrains.enCours(app, maintenant).forEach { add(alerteTrain(it)) }
        RappelsSpectacles.enCours(app, maintenant).forEach { add(alerteFavori(it)) }
    }
}
