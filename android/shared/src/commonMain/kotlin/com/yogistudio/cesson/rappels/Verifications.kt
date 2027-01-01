package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.actus.Echeance
import com.yogistudio.cesson.actus.ProgrammeMatchs
import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.actus.agenda
import com.yogistudio.cesson.actus.cinema
import com.yogistudio.cesson.actus.cleFavori
import com.yogistudio.cesson.actus.debutSeanceFavorite
import com.yogistudio.cesson.actus.echeancesFavoris
import com.yogistudio.cesson.actus.estFavoriDate
import com.yogistudio.cesson.actus.estFavoriMatch
import com.yogistudio.cesson.actus.football
import com.yogistudio.cesson.actus.handball
import com.yogistudio.cesson.actus.mediatheque
import com.yogistudio.cesson.actus.rappelsMatchs
import com.yogistudio.cesson.actus.rappelsSpectacles
import com.yogistudio.cesson.actus.rappelsUneHeureAvant
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.environnement.CouleurVigilance
import com.yogistudio.cesson.environnement.NiveauEpidemie
import com.yogistudio.cesson.environnement.NotificationAir
import com.yogistudio.cesson.environnement.clesAirAGarder
import com.yogistudio.cesson.environnement.epidemies
import com.yogistudio.cesson.environnement.episodesPollution
import com.yogistudio.cesson.environnement.notificationsEpidemies
import com.yogistudio.cesson.environnement.notificationsEpisodes
import com.yogistudio.cesson.environnement.notificationsPollens
import com.yogistudio.cesson.environnement.notificationsQualiteAir
import com.yogistudio.cesson.environnement.notificationsVigilance
import com.yogistudio.cesson.environnement.pollens
import com.yogistudio.cesson.environnement.qualiteAir
import com.yogistudio.cesson.environnement.vigilanceMeteo
import com.yogistudio.cesson.pratique.estFerie
import com.yogistudio.cesson.transport.AlerteTrain
import com.yogistudio.cesson.transport.DonneesTrains
import com.yogistudio.cesson.transport.NotificationPerturbation
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.transport.alerteTrain
import com.yogistudio.cesson.transport.departSurveille
import com.yogistudio.cesson.transport.ecrireTrainsFavoris
import com.yogistudio.cesson.transport.lireTrainsFavoris
import com.yogistudio.cesson.transport.notificationsPerturbations
import com.yogistudio.cesson.transport.suivreGrille
import com.yogistudio.cesson.transport.trains
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/*
 * Vérifications des alertes, communes à Android et iOS : elles lisent les données en cache et les réglages, décident,
 * et se souviennent de ce qui est parti. Chaque plateforme choisit quand les lancer et affiche les notifications.
 * [autorisees] : les notifications de l'app sont permises ; « envoyer » rend vrai si la notification est partie.
 */

private suspend fun <T> disponible(f: Flow<EtatModule<T>>): EtatModule.Disponible<T>? = f.first() as? EtatModule.Disponible

/** Données à jour seulement : une information ancienne n'alerte pas. */
private suspend fun <T> aJour(f: Flow<EtatModule<T>>, maintenant: Instant): T? =
    disponible(f)?.takeIf { !it.fraicheur.estPerimee(maintenant) }?.fichier?.donnees

// --- Air, pollens, pollution, vigilance météo, maladies virales -----------------------------------

suspend fun verifierAlertesAir(app: ServicesCesson, maintenant: Instant, autorisees: Boolean, envoyer: (NotificationAir) -> Boolean) {
    val p = app.preferences
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val deja = p.alertesAirEnvoyees.first()
    val aEnvoyer = buildList {
        if (p.alerteQualiteAirActive.first()) {
            aJour(app.depot.qualiteAir(), maintenant)?.let { addAll(notificationsQualiteAir(it, aujourdhui, p.seuilQualiteAir.first(), deja)) }
        }
        if (p.alertePollensActive.first()) {
            aJour(app.depot.pollens(), maintenant)?.let { addAll(notificationsPollens(it, aujourdhui, p.seuilPollens.first(), deja)) }
        }
        if (p.alerteEpisodesActive.first()) {
            aJour(app.depot.episodesPollution(), maintenant)?.let { addAll(notificationsEpisodes(it, aujourdhui, deja)) }
        }
        if (p.alerteVigilanceActive.first()) {
            val seuil = runCatching { CouleurVigilance.valueOf(p.seuilVigilance.first()) }.getOrDefault(CouleurVigilance.JAUNE)
            aJour(app.depot.vigilanceMeteo(), maintenant)?.let { addAll(notificationsVigilance(it, maintenant, seuil, deja)) }
        }
    }
    // Maladies virales (grippe, Covid-19) : données hebdomadaires, contrôlées aux mêmes heures ; état à part.
    val maladies = p.alertesMaladiesVirales.first()
    if (maladies.isNotEmpty() && autorisees) {
        aJour(app.depot.epidemies(), maintenant)?.let {
            val seuil = runCatching { NiveauEpidemie.valueOf(p.seuilMaladiesVirales.first()) }.getOrDefault(NiveauEpidemie.TRES_ELEVE)
            val decision = notificationsEpidemies(it, maladies, seuil, p.etatMaladiesVirales.first())
            decision.notifications.forEach { n -> envoyer(n) }
            p.enregistrerEtatMaladiesVirales(decision.etat)
        }
    }
    if (aEnvoyer.isEmpty() || !autorisees) return
    val envoyees = aEnvoyer.filter(envoyer).map { it.cle }
    p.enregistrerAlertesAirEnvoyees(clesAirAGarder(deja + envoyees, aujourdhui))
}

// --- Trains favoris -------------------------------------------------------------------------------

suspend fun trainsFavoris(app: ServicesCesson): List<TrainFavori> = lireTrainsFavoris(app.preferences.trainsFavoris.first())

/**
 * Suit la grille SNCF, puis compare les trains favoris du jour (dans l'heure qui précède leur départ) aux trains publiés.
 * [grilleSuivie] : appelée quand un favori a changé d'heure (les réveils prévus ne sont plus les bons).
 */
suspend fun verifierTrainsFavoris(
    app: ServicesCesson, maintenant: Instant, autorisees: Boolean, grilleSuivie: suspend () -> Unit = {}, envoyer: (AlerteTrain) -> Boolean,
) {
    if (trainsFavoris(app).isEmpty()) return
    suivreLaGrille(app, maintenant, autorisees, grilleSuivie, envoyer)
    val favoris = trainsFavoris(app)
    val donnees = aJour(app.depot.trains(), maintenant) ?: return // info ancienne : on se tait
    val deja = app.preferences.alertesTrainsEnvoyees.first()
    val alertes = alertesTrains(favoris, donnees, maintenant, deja)
    if (alertes.isEmpty() || !autorisees) return
    val envoyees = alertes.filter(envoyer).map { it.cle }
    // On garde les clés des trois derniers jours.
    val limite = maintenant.atZone(FuseauCesson).toLocalDate().minusDays(3)
    app.preferences.enregistrerAlertesTrainsEnvoyees((deja + envoyees).filter {
        runCatching { !LocalDate.parse(it.substringBefore("|")).isBefore(limite) }.getOrDefault(false)
    }.toSet())
}

private fun alertesTrains(favoris: List<TrainFavori>, donnees: DonneesTrains, maintenant: Instant, deja: Set<String>): List<AlerteTrain> =
    favoris.mapNotNull { f ->
        val suivi = f.departSurveille(maintenant, donnees.horaires, donnees.departs, ::estFerie) ?: return@mapNotNull null
        suivi.publie?.let { alerteTrain(f, suivi.prevu.toLocalDate(), it, deja) }
    }

/** Trains favoris supprimés ou en retard à [maintenant], déjà notifiés ou non (widget). [luLe] : heure de lecture des données. */
suspend fun trainsFavorisPerturbes(app: ServicesCesson, maintenant: Instant, luLe: Instant = maintenant): List<AlerteTrain> {
    val favoris = trainsFavoris(app).ifEmpty { return emptyList() }
    return alertesTrains(favoris, aJour(app.depot.trains(), luLe) ?: return emptyList(), maintenant, emptySet())
}

/** Épisodes gardés en mémoire : bien plus qu'il n'y en a en même temps. */
private const val EPISODES_GARDES = 20

/** Perturbations générales de la SNCF, si l'utilisateur a demandé à en être informé : une notification par épisode. */
suspend fun verifierPerturbationsTrains(app: ServicesCesson, maintenant: Instant, autorisees: Boolean, envoyer: (NotificationPerturbation) -> Boolean) {
    val p = app.preferences
    val zones = p.zonesPerturbationsTrains.first()
    if (zones.isEmpty() || !autorisees) return
    val donnees = aJour(app.depot.trains(), maintenant) ?: return
    val deja = p.perturbationsTrainsEnvoyees.first()
    val envoyees = notificationsPerturbations(donnees, zones, deja).filter(envoyer).map { it.cle }
    if (envoyees.isNotEmpty()) p.enregistrerPerturbationsTrainsEnvoyees((deja + envoyees).sortedDescending().take(EPISODES_GARDES).toSet())
}

/** Changements de grille SNCF : met à jour les favoris concernés et prévient (une fois par changement). */
private suspend fun suivreLaGrille(
    app: ServicesCesson, maintenant: Instant, autorisees: Boolean, grilleSuivie: suspend () -> Unit, envoyer: (AlerteTrain) -> Boolean,
) {
    // La grille change rarement : des données un peu anciennes suffisent.
    val donnees = disponible(app.depot.trains())?.fichier?.donnees ?: return
    val favoris = trainsFavoris(app)
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val deja = app.preferences.alertesTrainsEnvoyees.first()
    val suivis = favoris.map { it.suivreGrille(aujourdhui, donnees, deja) }
    if (suivis.map { it.favori } != favoris) {
        app.preferences.enregistrerTrainsFavoris(ecrireTrainsFavoris(suivis.map { it.favori }.distinctBy { it.heure to it.direction }))
        grilleSuivie()
    }
    val alertes = suivis.mapNotNull { it.alerte }
    if (alertes.isEmpty() || !autorisees) return
    val envoyees = alertes.filter(envoyer).map { it.cle }
    app.preferences.enregistrerAlertesTrainsEnvoyees(deja + envoyees)
}

// --- Favoris : spectacles, matchs, séances --------------------------------------------------------

/** Matchs des clubs suivis (handball, football), quand ils sont disponibles. */
suspend fun programmesMatchs(app: ServicesCesson): List<EtatModule.Disponible<out ProgrammeMatchs>> =
    listOfNotNull(disponible(app.depot.handball()), disponible(app.depot.football()))

/** Favoris à venir dont l'heure de début est connue. */
suspend fun echeancesDesFavoris(app: ServicesCesson, favoris: Set<String>): List<Echeance> = echeancesFavoris(
    favoris,
    agenda = disponible(app.depot.agenda())?.fichier?.donnees,
    matchs = programmesMatchs(app).map { it.fichier.donnees },
    cinema = disponible(app.depot.cinema())?.fichier?.donnees,
    mediatheque = disponible(app.depot.mediatheque())?.fichier?.donnees,
)

/** [silencieux] : favori qu'on vient de choisir ; ses rappels déjà dus sont notés comme envoyés, sans notification. */
suspend fun verifierFavoris(
    app: ServicesCesson, maintenant: Instant, autorisees: Boolean, silencieux: String? = null, envoyer: (RappelSpectacle) -> Boolean,
) {
    val p = app.preferences
    val favoris = p.spectaclesFavoris.first()
    if (favoris.isEmpty()) return
    val ici = maintenant.atZone(FuseauCesson)
    val deja = p.rappelsSpectaclesEnvoyes.first()
    val actifs = p.rappelsFavorisActifs.first()
    val rappels = mutableListOf<RappelSpectacle>()
    val matchs = favoris.filter(::estFavoriMatch).toSet()
    val seances = favoris.filter(::estFavoriDate).toSet() // cinéma et médiathèque
    val spectacles = favoris - matchs - seances
    // Favoris passés ou retirés de leur source : on les oublie (seulement avec une source à jour).
    var gardes = favoris - seances.filter { debutSeanceFavorite(it)?.isBefore(maintenant) != false }.toSet()
    disponible(app.depot.agenda())?.let { etat ->
        val d = etat.fichier.donnees
        if (!etat.fraicheur.estPerimee(maintenant)) {
            val encore = d.evenements.filter { !it.au.isBefore(ici.toLocalDate()) }.map { it.id }.toSet()
            gardes = gardes - spectacles.filter { it !in encore }.toSet()
        }
        if (actifs) rappels += rappelsSpectacles(d, spectacles, ici, deja)
    }
    programmesMatchs(app).forEach { etat ->
        val d = etat.fichier.donnees
        if (!etat.fraicheur.estPerimee(maintenant)) {
            val encore = d.aVenir.map { it.cleFavori(d.club) }.toSet()
            gardes = gardes - matchs.filter { it.startsWith(d.club.prefixe) && it !in encore }.toSet()
        }
        if (actifs) rappels += rappelsMatchs(d, matchs, ici, deja)
    }
    if (actifs) rappels += rappelsUneHeureAvant(echeancesDesFavoris(app, favoris), maintenant, deja)
    if (gardes != favoris) p.enregistrerSpectaclesFavoris(gardes)
    if (rappels.isEmpty()) return
    val (muets, aEnvoyer) = rappels.partition { silencieux != null && it.cle.substringBefore("|") == silencieux }
    val envoyes = if (autorisees) aEnvoyer.filter(envoyer).map { it.cle } else emptyList()
    if (envoyes.isEmpty() && muets.isEmpty()) return
    val ids = p.spectaclesFavoris.first()
    p.enregistrerRappelsSpectaclesEnvoyes((deja + envoyes + muets.map { it.cle }).filter { it.substringBefore("|") in ids }.toSet())
}

/** Rappels de favoris qui valent à [maintenant], déjà notifiés ou non (widget). */
suspend fun rappelsFavorisEnCours(app: ServicesCesson, maintenant: Instant): List<RappelSpectacle> {
    val favoris = app.preferences.spectaclesFavoris.first()
    if (favoris.isEmpty() || !app.preferences.rappelsFavorisActifs.first()) return emptyList()
    val ici = maintenant.atZone(FuseauCesson)
    val matchs = favoris.filter(::estFavoriMatch).toSet()
    return buildList {
        disponible(app.depot.agenda())?.let {
            addAll(rappelsSpectacles(it.fichier.donnees, favoris - matchs - favoris.filter(::estFavoriDate).toSet(), ici, emptySet()))
        }
        programmesMatchs(app).forEach { addAll(rappelsMatchs(it.fichier.donnees, matchs, ici, emptySet())) }
        addAll(rappelsUneHeureAvant(echeancesDesFavoris(app, favoris), maintenant, emptySet()))
    }
}
