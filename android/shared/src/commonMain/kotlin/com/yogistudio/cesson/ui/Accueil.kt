package com.yogistudio.cesson.ui

import androidx.compose.material.icons.rounded.NearMe
import com.yogistudio.cesson.transport.CarteArretsProches
import com.yogistudio.cesson.LocalInfosApp
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Instant
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import com.yogistudio.cesson.actus.cinema
import com.yogistudio.cesson.environnement.CarteEphemeride
import com.yogistudio.cesson.environnement.CarteEpidemies
import com.yogistudio.cesson.environnement.epidemies
import com.yogistudio.cesson.pratique.CarteDeliberations
import com.yogistudio.cesson.pratique.CarteFoodTrucks
import com.yogistudio.cesson.pratique.foodTrucks
import com.yogistudio.cesson.pratique.CarteBalades
import com.yogistudio.cesson.pratique.CarteVelo
import com.yogistudio.cesson.pratique.balades
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import com.yogistudio.cesson.pratique.velo
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.LunchDining
import com.yogistudio.cesson.pratique.deliberations
import androidx.compose.material.icons.rounded.Coronavirus
import androidx.compose.material.icons.rounded.Today
import com.yogistudio.cesson.actus.CarteCinema
import com.yogistudio.cesson.transport.CarteParcRelais
import androidx.compose.material.icons.rounded.LocalParking
import com.yogistudio.cesson.actus.CarteSaison
import com.yogistudio.cesson.actus.CarteFootball
import com.yogistudio.cesson.actus.CarteHandball
import com.yogistudio.cesson.actus.CarteMediatheque
import com.yogistudio.cesson.actus.mediatheque
import com.yogistudio.cesson.actus.football
import com.yogistudio.cesson.actus.handball
import androidx.compose.material.icons.rounded.SportsHandball
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.LocalLibrary
import com.yogistudio.cesson.pratique.CartePharmacieGarde
import com.yogistudio.cesson.pratique.pharmacies
import com.yogistudio.cesson.pratique.CarteUrgences
import com.yogistudio.cesson.pratique.CarteAccessibilite
import com.yogistudio.cesson.pratique.InfosDecheterie
import com.yogistudio.cesson.pratique.decheterie
import com.yogistudio.cesson.pratique.accessibilite
import androidx.compose.material.icons.rounded.Accessible
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.TheaterComedy
import com.yogistudio.cesson.familles.CarteVacances
import com.yogistudio.cesson.familles.CartePortailFamilles
import com.yogistudio.cesson.familles.CarteMediations
import com.yogistudio.cesson.familles.mediations
import com.yogistudio.cesson.familles.vacancesScolaires
import com.yogistudio.cesson.familles.familles
import com.yogistudio.cesson.familles.CarteMenus
import com.yogistudio.cesson.familles.CarteActusFamilles
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Movie
import com.yogistudio.cesson.equipements.SERVICES_A_PART
import com.yogistudio.cesson.actus.agenda
import com.yogistudio.cesson.actus.CarteAgenda
import androidx.compose.material.icons.rounded.Event
import com.yogistudio.cesson.pratique.defibrillateurs
import com.yogistudio.cesson.pratique.bornes
import com.yogistudio.cesson.pratique.CarteDefibrillateurs
import com.yogistudio.cesson.pratique.CarteBornes
import com.yogistudio.cesson.position.rememberDemandePosition
import com.yogistudio.cesson.position.LocaliserSiAutorise
import com.yogistudio.cesson.position.Position
import androidx.compose.material.icons.rounded.ElectricCar
import androidx.compose.material.icons.rounded.Favorite
import com.yogistudio.cesson.transport.circulation
import com.yogistudio.cesson.transport.CarteCirculation
import com.yogistudio.cesson.transport.CarteTravaux
import com.yogistudio.cesson.pratique.CarteSignalement
import androidx.compose.material.icons.rounded.ReportProblem
import com.yogistudio.cesson.transport.travaux
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.DirectionsCar
import com.yogistudio.cesson.eau.usagesEau
import com.yogistudio.cesson.eau.CarteUsagesEau
import com.yogistudio.cesson.eau.CarteEauPotable
import com.yogistudio.cesson.eau.eauPotable
import androidx.compose.material.icons.rounded.LocalDrink
import com.yogistudio.cesson.actus.actus
import com.yogistudio.cesson.actus.FLUX_VILLE
import com.yogistudio.cesson.actus.CarteActus
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Newspaper
import com.yogistudio.cesson.transport.departAViser
import com.yogistudio.cesson.transport.Direction
import com.yogistudio.cesson.transport.DELAI_ALERTE_DEFAUT
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.core.ui.formaterHeure
import com.yogistudio.cesson.core.modele.JsonCesson
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import com.yogistudio.cesson.actus.associations
import com.yogistudio.cesson.actus.CarteAssociations
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.Groups
import com.yogistudio.cesson.pratique.elections
import com.yogistudio.cesson.pratique.CarteElections
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Recycling
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Water
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.preferences.ACCUEIL
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.eau.BandeauCrue
import com.yogistudio.cesson.eau.CarteVilaine
import com.yogistudio.cesson.eau.enAlerte
import com.yogistudio.cesson.eau.vigicrues
import com.yogistudio.cesson.eau.vilaine
import com.yogistudio.cesson.environnement.CarteMeteo
import com.yogistudio.cesson.environnement.BandeauPollution
import com.yogistudio.cesson.environnement.BandeauVigilanceMeteo
import com.yogistudio.cesson.environnement.enVigilance
import com.yogistudio.cesson.environnement.vigilanceMeteo
import com.yogistudio.cesson.rappels.ReglageAlerteVigilance
import com.yogistudio.cesson.environnement.CarteEpisodes
import com.yogistudio.cesson.environnement.CartePollens
import com.yogistudio.cesson.environnement.CarteQualiteAir
import com.yogistudio.cesson.environnement.episodesPollution
import com.yogistudio.cesson.environnement.pollens
import com.yogistudio.cesson.environnement.qualiteAir
import com.yogistudio.cesson.environnement.enAlerte as episodeEnAlerte
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.rememberMaintenant
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Masks
import com.yogistudio.cesson.environnement.meteo
import com.yogistudio.cesson.equipements.CarteEquipements
import com.yogistudio.cesson.equipements.DECHETERIES
import com.yogistudio.cesson.equipements.Equipement
import com.yogistudio.cesson.equipements.equipements
import com.yogistudio.cesson.pratique.CarteCarburants
import com.yogistudio.cesson.pratique.CarteCollecte
import com.yogistudio.cesson.pratique.carburants
import com.yogistudio.cesson.pratique.collecte
import com.yogistudio.cesson.rappels.ReglageRappelCollecte
import com.yogistudio.cesson.rappels.ReglageAlerteEpisodes
import com.yogistudio.cesson.rappels.ReglageAlertePollens
import com.yogistudio.cesson.rappels.ReglageAlerteQualiteAir
import com.yogistudio.cesson.transport.CarteDeparts
import com.yogistudio.cesson.transport.CarteMonArret
import com.yogistudio.cesson.transport.CarteTrains
import com.yogistudio.cesson.transport.trainsRetour
import com.yogistudio.cesson.transport.lignesStar
import com.yogistudio.cesson.transport.trains
import kotlinx.coroutines.launch

// --- Cartes, partagées entre les onglets -----------------------------------------------------

private val METEO = Tuile("meteo", "Météo", Icons.Rounded.WbCloudy) { app ->
    val etat by remember(app) { app.depot.meteo() }.collectAsStateWithLifecycle()
    val vigilance by remember(app) { app.depot.vigilanceMeteo() }.collectAsStateWithLifecycle()
    CarteMeteo(etat, vigilance = vigilance, reglageAlerte = { ReglageAlerteVigilance(app) })
}
// Calculée sur le téléphone : aucune donnée du serveur.
private val EPHEMERIDE = Tuile("ephemeride", "Éphéméride", Icons.Rounded.Today) { CarteEphemeride() }
private val VILAINE = Tuile("vilaine", "La Vilaine et les crues", Icons.Rounded.Water) { app ->
    val etat by remember(app) { app.depot.vilaine() }.collectAsStateWithLifecycle()
    val vigilance by remember(app) { app.depot.vigicrues() }.collectAsStateWithLifecycle()
    CarteVilaine(etat, vigilance)
}
private val VIASILVA = Tuile("arrets", "Métro et bus ViaSilva", Icons.Rounded.DirectionsBus) { DepartsViaSilva(it) }
private val PARC_RELAIS = Tuile("parc_relais", "Parc relais ViaSilva", Icons.Rounded.LocalParking) { CarteParcRelais(it.star) }
private val MON_ARRET = Tuile("mon_arret", "Mon trajet réseau Star", Icons.Rounded.DirectionsBus) { MonArret(it) }
// Position fraîche (15 s au plus, un bus parcourt 800 m en une minute) : la carte sert en déplacement. Rien n'est demandé sans un appui.
private val ARRETS_PROCHES = Tuile("arrets_proches", "Arrêts à proximité", Icons.Rounded.NearMe) { app ->
    val lignes by remember(app) { app.depot.lignesStar() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val mesureeA by Position.mesureeA.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition(ageMaxS = 15)
    CarteArretsProches(app.star, (lignes as? EtatModule.Disponible)?.fichier?.donnees, position, mesureeA,
        demande.enCours, demande.echec, demande.demander)
}
private val TRAINS = Tuile("trains", "Mon trajet en train", Icons.Rounded.Train) { TrainsHalte(it) }
private val COLLECTE = Tuile("collecte", "Ma collecte de déchets", Icons.Rounded.DeleteOutline) { CollecteCesson(it) }
private val CARBURANTS = Tuile("carburants", "Prix des carburants", Icons.Rounded.LocalGasStation) { CarburantsCesson(it) }
private val CIRCULATION = Tuile("circulation", "Circulation", Icons.Rounded.DirectionsCar) { app ->
    val etat by remember(app) { app.depot.circulation() }.collectAsStateWithLifecycle()
    CarteCirculation(etat)
}
private val TRAVAUX = Tuile("travaux", "Travaux et rues fermées", Icons.Rounded.Construction) { app ->
    val etat by remember(app) { app.depot.travaux() }.collectAsStateWithLifecycle()
    CarteTravaux(etat)
}
private val AIR = Tuile("air", "Qualité de l'air", Icons.Rounded.Air) { app ->
    val etat by remember(app) { app.depot.qualiteAir() }.collectAsStateWithLifecycle()
    CarteQualiteAir(etat, reglageAlerte = { ReglageAlerteQualiteAir(app) })
}
private val MALADIES_VIRALES = Tuile("maladies_virales", "Maladies virales", Icons.Rounded.Coronavirus) { app ->
    val etat by remember(app) { app.depot.epidemies() }.collectAsStateWithLifecycle()
    CarteEpidemies(etat, reglageAlerte = { com.yogistudio.cesson.rappels.ReglageAlerteMaladiesVirales(app) })
}
private val DELIBERATIONS = Tuile("deliberations", "Délibérations du conseil municipal", Icons.Rounded.Groups) { app ->
    val etat by remember(app) { app.depot.deliberations() }.collectAsStateWithLifecycle()
    CarteDeliberations(etat)
}
private val POLLENS = Tuile("pollens", "Indice pollen", Icons.Rounded.LocalFlorist) { app ->
    val etat by remember(app) { app.depot.pollens() }.collectAsStateWithLifecycle()
    CartePollens(etat, reglageAlerte = { ReglageAlertePollens(app) })
}
private val EPISODES = Tuile("episodes_pollution", "Épisodes de pollution", Icons.Rounded.Masks) { app ->
    val etat by remember(app) { app.depot.episodesPollution() }.collectAsStateWithLifecycle()
    CarteEpisodes(etat, reglageAlerte = { ReglageAlerteEpisodes(app) })
}
private val EQUIPEMENTS_LOISIRS = Tuile("equipements", "Équipements", Icons.Rounded.Pool) { MesEquipements(it) }
// Cesson et les deux déchetteries voisines, ouvertes ou fermées maintenant ; les déchets acceptés à Cesson en pied.
private val DECHETERIE_TUILE = Tuile("decheterie", "Déchetteries", Icons.Rounded.Recycling) { app ->
    val dechets by remember(app) { app.depot.decheterie() }.collectAsStateWithLifecycle()
    EquipementsCesson(app, titre = "Déchetteries", icone = Icons.Rounded.Recycling, garder = { it.lieu.id in DECHETERIES },
        pied = (dechets as? EtatModule.Disponible)?.let { d -> { InfosDecheterie(d.fichier.donnees) } })
}

private val DEFIBRILLATEURS = Tuile("defibrillateurs", "Défibrillateurs", Icons.Rounded.Favorite) { app ->
    val etat by remember(app) { app.depot.defibrillateurs() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    CarteDefibrillateurs(etat, position, demande.enCours, demande.demander)
}
private val BORNES = Tuile("bornes", "Bornes de recharge", Icons.Rounded.ElectricCar) { app ->
    val etat by remember(app) { app.depot.bornes() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    CarteBornes(etat, position, demande.enCours, demande.demander)
}
private val VELO = Tuile("velo", "À vélo", Icons.AutoMirrored.Rounded.DirectionsBike) { app ->
    val etat by remember(app) { app.depot.velo() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    CarteVelo(etat, position, demande.enCours, demande.demander)
}
private val ACTUS_VILLE = Tuile("actus_ville", "Actualités de la ville", Icons.Rounded.Newspaper) { ActusCesson(it, FLUX_VILLE) }
private val FOOD_TRUCKS = Tuile("food_trucks", "Food trucks", Icons.Rounded.LunchDining) { app ->
    val etat by remember(app) { app.depot.foodTrucks() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    LocaliserSiAutorise()
    CarteFoodTrucks(etat, position, demande.enCours, demande.demander, image = { app.depot.image(it) })
}
// Les actualités de la ville sont à l'accueil : c'est ce qui se passe aujourd'hui à Cesson. Les épisodes de pollution
// et la vigilance crues y restent par leurs bandeaux ; leurs cartes sont dans l'onglet Env. / Santé.
val ONGLET_ACCUEIL = OngletTuiles(ACCUEIL, "l'accueil",
    listOf(METEO, EPHEMERIDE, MON_ARRET, TRAINS, CIRCULATION, VELO, AIR, FOOD_TRUCKS, ACTUS_VILLE),
    masqueesParDefaut = setOf(VELO.id))  // à l'accueil, seulement pour qui se déplace à vélo
val ONGLET_BOUGER = OngletTuiles("bouger", "l'onglet Se déplacer", listOf(VIASILVA, PARC_RELAIS, TRAINS, MON_ARRET, ARRETS_PROCHES, VELO, CIRCULATION, TRAVAUX, CARBURANTS, BORNES))
private val AGENDA = Tuile("agenda", "Agenda", Icons.Rounded.Event) { app ->
    val etat by remember(app) { app.depot.agenda() }.collectAsStateWithLifecycle()
    val mediatheque by remember(app) { app.depot.mediatheque() }.collectAsStateWithLifecycle()
    CarteAgenda(etat, animations = (mediatheque as? EtatModule.Disponible)?.fichier?.donnees?.animations.orEmpty())
}
private val CINEMA = Tuile("cinema", "Cinéma Le Sévigné", Icons.Rounded.Movie) { app ->
    val etat by remember(app) { app.depot.cinema() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.spectaclesFavoris.collectAsStateWithLifecycle()
    val portee = androidx.compose.runtime.rememberCoroutineScope()
    CarteCinema(etat, affiche = { app.depot.image(it) }, favoris = favoris,
        basculerFavori = { id -> portee.launch { app.rappels.basculerSpectacleFavori(id) } })
}
private val SAISON = Tuile("saison", "Saison culturelle", Icons.Rounded.TheaterComedy) { app ->
    val etat by remember(app) { app.depot.agenda() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.spectaclesFavoris.collectAsStateWithLifecycle()
    val portee = androidx.compose.runtime.rememberCoroutineScope()
    CarteSaison(etat, image = { app.depot.image(it) }, favoris = favoris,
        basculerFavori = { id -> portee.launch { app.rappels.basculerSpectacleFavori(id) } })
}
private val HANDBALL = Tuile("handball", "Handball à la Glaz Arena", Icons.Rounded.SportsHandball) { app ->
    val etat by remember(app) { app.depot.handball() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.spectaclesFavoris.collectAsStateWithLifecycle()
    val portee = androidx.compose.runtime.rememberCoroutineScope()
    CarteHandball(etat, favoris = favoris,
        basculerFavori = { id -> portee.launch { app.rappels.basculerSpectacleFavori(id) } })
}
private val FOOTBALL = Tuile("football", "Football au stade Roger Belliard", Icons.Rounded.SportsSoccer) { app ->
    val etat by remember(app) { app.depot.football() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.spectaclesFavoris.collectAsStateWithLifecycle()
    val portee = androidx.compose.runtime.rememberCoroutineScope()
    CarteFootball(etat, favoris = favoris,
        basculerFavori = { id -> portee.launch { app.rappels.basculerSpectacleFavori(id) } })
}
private val MEDIATHEQUE = Tuile("mediatheque", "Animations de la médiathèque", Icons.Rounded.LocalLibrary) { app ->
    val etat by remember(app) { app.depot.mediatheque() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.spectaclesFavoris.collectAsStateWithLifecycle()
    val portee = androidx.compose.runtime.rememberCoroutineScope()
    CarteMediatheque(etat, image = { app.depot.image(it) }, favoris = favoris,
        basculerFavori = { id -> portee.launch { app.rappels.basculerSpectacleFavori(id) } })
}
private val ASSOCIATIONS = Tuile("associations", "Associations", Icons.Rounded.Diversity3) { app ->
    val etat by remember(app) { app.depot.associations() }.collectAsStateWithLifecycle()
    CarteAssociations(etat, logo = { app.depot.image(it) })
}
private val BALADES = Tuile("balades", "Balades", Icons.AutoMirrored.Rounded.DirectionsWalk) { app ->
    val etat by remember(app) { app.depot.balades() }.collectAsStateWithLifecycle()
    CarteBalades(etat)
}
val ONGLET_SORTIR = OngletTuiles("sortir", "l'onglet Sortir", listOf(SAISON, AGENDA, MEDIATHEQUE, HANDBALL, FOOTBALL, CINEMA, BALADES, EQUIPEMENTS_LOISIRS))
private val USAGES_EAU = Tuile("usages_eau", "Usage de l'eau", Icons.Rounded.WaterDrop) { app ->
    val etat by remember(app) { app.depot.usagesEau() }.collectAsStateWithLifecycle()
    CarteUsagesEau(etat)
}
private val EAU_POTABLE = Tuile("eau_potable", "Eau du robinet", Icons.Rounded.LocalDrink) { app ->
    val etat by remember(app) { app.depot.eauPotable() }.collectAsStateWithLifecycle()
    CarteEauPotable(etat)
}
private val DEMARCHES = Tuile("demarches", "Démarches", Icons.Rounded.AccountBalance) { CarteDemarches(it) }
private val ELECTIONS = Tuile("elections", "Élections", Icons.Rounded.HowToVote) { app ->
    val etat by remember(app) { app.depot.elections() }.collectAsStateWithLifecycle()
    CarteElections(etat)
}
private val PHARMACIE_GARDE = Tuile("pharmacie_garde", "Pharmacies", Icons.Rounded.LocalPharmacy) { app ->
    val etat by remember(app) { app.depot.pharmacies() }.collectAsStateWithLifecycle()
    CartePharmacieGarde(etat)
}
private val SIGNALEMENT = Tuile("signalement", "Signaler un problème", Icons.Rounded.ReportProblem) { app ->
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    val coordonnees by app.preferences.coordonneesSignalement.collectAsStateWithLifecycle()
    CarteSignalement(position, demande.enCours, demande.demander, app.envoiSignalement, coordonnees,
        retenirCoordonnees = app.preferences::enregistrerCoordonneesSignalement)
}
private val URGENCES = Tuile("urgences", "Urgences", Icons.Rounded.LocalHospital) { CarteUrgences() }
private val ACCESSIBILITE = Tuile("accessibilite", "Accessibilité des lieux", Icons.Rounded.Accessible) { app ->
    val etat by remember(app) { app.depot.accessibilite() }.collectAsStateWithLifecycle()
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    CarteAccessibilite(etat, position, demande.enCours, demande.demander)
}
val ONGLET_PRATIQUE = OngletTuiles("pratique", "l'onglet Pratique",
    listOf(DEMARCHES, ELECTIONS, DELIBERATIONS, SIGNALEMENT, COLLECTE, DECHETERIE_TUILE, ACCESSIBILITE, ASSOCIATIONS))
// L'environnement et la santé : air, pollens, pollution, maladies virales, pharmacies, urgences, défibrillateurs, Vilaine
// et eau ; la collecte des déchets et les déchetteries sont des services, dans Pratique. Après les cartes qu'il réunit
// (ordre d'initialisation).
val ONGLET_ENVIRONNEMENT = OngletTuiles("environnement", "l'onglet Env. / Santé",
    listOf(AIR, POLLENS, EPISODES, MALADIES_VIRALES, PHARMACIE_GARDE, URGENCES, DEFIBRILLATEURS, VILAINE, USAGES_EAU, EAU_POTABLE))
private val VACANCES = Tuile("vacances", "Vacances scolaires", Icons.Rounded.BeachAccess) { app ->
    val etat by remember(app) { app.depot.vacancesScolaires() }.collectAsStateWithLifecycle()
    CarteVacances(etat)
}
private val MEDIATIONS = Tuile("mediations", "Sorties au Pont des Arts", Icons.Rounded.LocalLibrary) { app ->
    val etat by remember(app) { app.depot.mediations() }.collectAsStateWithLifecycle()
    CarteMediations(etat)
}
private val PORTAIL_FAMILLES = Tuile("portail_familles", "Portail familles", Icons.Rounded.FamilyRestroom) { CartePortailFamilles() }
private val MENUS = Tuile("menus", "Menus de la cantine", Icons.Rounded.Restaurant) { app ->
    val etat by remember(app) { app.depot.familles() }.collectAsStateWithLifecycle()
    val vacances by remember(app) { app.depot.vacancesScolaires() }.collectAsStateWithLifecycle()
    CarteMenus(etat, vacances = (vacances as? EtatModule.Disponible)?.fichier?.donnees)
}
private val ACTUS_FAMILLES = Tuile("actus_familles", "Infos familles", Icons.Rounded.Campaign) { app ->
    val etat by remember(app) { app.depot.familles() }.collectAsStateWithLifecycle()
    CarteActusFamilles(etat)
}
val ONGLET_FAMILLES = OngletTuiles("familles", "l'onglet Écoles", listOf(MENUS, VACANCES, ACTUS_FAMILLES, PORTAIL_FAMILLES, MEDIATIONS))

val ONGLETS_PERSONNALISABLES = listOf(ONGLET_ACCUEIL, ONGLET_BOUGER, ONGLET_SORTIR, ONGLET_FAMILLES, ONGLET_ENVIRONNEMENT, ONGLET_PRATIQUE)

@Composable
fun ActusCesson(app: ServicesCesson, flux: String) {
    val etat by remember(app) { app.depot.actus() }.collectAsStateWithLifecycle()
    CarteActus(etat, flux)
}

// --- Branchement des cartes sur les données et les préférences --------------------------------

/** Carte des prochains départs, avec les couleurs des lignes publiées par notre backend. */
@Composable
fun DepartsViaSilva(app: ServicesCesson) {
    val lignes by remember(app) { app.depot.lignesStar() }.collectAsStateWithLifecycle()
    CarteDeparts(app.star, (lignes as? EtatModule.Disponible)?.fichier?.donnees)
}

@Composable
fun EquipementsCesson(
    app: ServicesCesson,
    titre: String = "Mes équipements",
    icone: ImageVector = Icons.Rounded.Pool,
    garder: (Equipement) -> Boolean = { true },
    pied: (@Composable () -> Unit)? = null,
) {
    val etat by remember(app) { app.depot.equipements() }.collectAsStateWithLifecycle()
    CarteEquipements(etat, titre = titre, icone = icone, garder = garder, pied = pied)
}

/**
 * Équipements de loisirs (onglet Sortir) : sans ceux que l'utilisateur a retirés, dans le guide de démarrage ou dans
 * Réglages → Mes équipements.
 */
@Composable
fun MesEquipements(app: ServicesCesson, titre: String = "Équipements") {
    val masques by app.preferences.equipementsMasques.collectAsStateWithLifecycle()
    EquipementsCesson(app, titre = titre, garder = { it.lieu.id !in masques && it.lieu.id !in SERVICES_A_PART })
}

/** Choix des équipements affichés (guide de démarrage et Réglages) : un interrupteur par équipement. */
@Composable
fun ReglageEquipements(app: ServicesCesson) {
    val portee = rememberCoroutineScope()
    val equipements by remember(app) { app.depot.equipements() }.collectAsStateWithLifecycle()
    val liste = (equipements as? EtatModule.Disponible)?.fichier?.donnees?.equipements.orEmpty()
        .filter { it.lieu.id !in SERVICES_A_PART }
    val masques by app.preferences.equipementsMasques.collectAsStateWithLifecycle()
    if (liste.isEmpty()) {
        Text("Liste des équipements pas encore reçue.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    Column {
        liste.forEach { e ->
            val affiche = e.lieu.id !in masques
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().toggleable(value = affiche, role = Role.Switch) { garder ->
                    portee.launch { app.preferences.enregistrerEquipementsMasques(if (garder) masques - e.lieu.id else masques + e.lieu.id) }
                }.padding(vertical = 4.dp),
            ) {
                Text(e.lieu.nom, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = affiche, onCheckedChange = null)
            }
        }
    }
}

@Composable
fun CollecteCesson(app: ServicesCesson) {
    val etat by remember(app) { app.depot.collecte() }.collectAsStateWithLifecycle()
    CarteCollecte(etat, reglageRappel = { ReglageRappelCollecte(app) })
}

@Composable
fun CarburantsCesson(app: ServicesCesson) {
    val etat by remember(app) { app.depot.carburants() }.collectAsStateWithLifecycle()
    val suivi by app.preferences.carburantSuivi.collectAsStateWithLifecycle()
    val portee = rememberCoroutineScope()
    CarteCarburants(etat, suivi, onChoisir = { portee.launch { app.preferences.enregistrerCarburant(it) } })
}

/**
 * « Mon trajet en train » : l'aller depuis la halte de Cesson, le retour depuis la gare de destination choisie. Données
 * du backend, relues toutes les 2 min tant que la carte est visible ; la gare reste dans les préférences du téléphone.
 */
@Composable
fun TrainsHalte(app: ServicesCesson) {
    val etat by remember(app) { app.depot.trains() }.collectAsStateWithLifecycle()
    val retour by remember(app) { app.depot.trainsRetour() }.collectAsStateWithLifecycle()
    val favoris by app.preferences.trainsFavoris.collectAsStateWithLifecycle()
    val gare by app.preferences.gareDestination.collectAsStateWithLifecycle()
    val portee = rememberCoroutineScope()
    CarteTrains(etat, rafraichir = { app.depot.rafraichir() }, favoris = com.yogistudio.cesson.transport.lireTrainsFavoris(favoris),
        reglageFavoris = { com.yogistudio.cesson.rappels.ReglageTrainsFavoris(app) },
        reglagePerturbations = { com.yogistudio.cesson.rappels.ReglagePerturbationsTrains(app) },
        retour = (retour as? EtatModule.Disponible)?.fichier?.donnees, gare = gare,
        onChoisirGare = { g -> portee.launch { app.preferences.enregistrerGareDestination(g) } })
}

/**
 * Carte « Mon trajet réseau Star » : l'arrêt choisi et l'alerte de passage restent dans les préférences du téléphone.
 * Armer une alerte demande la permission de notification (Android 13+) la première fois.
 */
@Composable
fun MonArret(app: ServicesCesson) {
    val lignes by remember(app) { app.depot.lignesStar() }.collectAsStateWithLifecycle()
    val arret by app.preferences.arretSuivi.collectAsStateWithLifecycle()
    val alerteJson by app.preferences.alerteBus.collectAsStateWithLifecycle()
    val alerte = remember(alerteJson) { alerteJson?.let { runCatching { JsonCesson.decodeFromString(AlerteBus.serializer(), it) }.getOrNull() } }
    val delai by app.preferences.delaiAlerteBus.collectAsStateWithLifecycle()
    val lignePreferee by app.preferences.lignePreferee.collectAsStateWithLifecycle()
    val destination by app.preferences.destinationSuivie.collectAsStateWithLifecycle()
    val portee = rememberCoroutineScope()
    val messages = LocalMessages.current
    var enAttente by remember { mutableStateOf<Direction?>(null) }

    fun armer(d: Direction) {
        // Au retour, l'alerte vise l'arrêt de destination d'où part le bus.
        val a = d.departs.firstOrNull()?.arret ?: arret ?: return
        val bus = departAViser(d.departs, d.ligne, d.destination, delai, Clock.System.now())
        portee.launch {
            if (bus == null) {
                messages?.showSnackbar("Aucun ${d.ligne} vers ${d.destination} à plus de $delai min pour l'instant.")
                return@launch
            }
            app.rappels.armerAlerteBus(AlerteBus(a, d.ligne, d.destination, bus.heure.epochSecond, delai))
            messages?.showSnackbar("Alerte armée : $delai min avant le ${d.ligne} de ${formaterHeure(bus.heure, Clock.System.now())}.")
        }
    }
    val notifications = rememberAutorisationNotifications { accordee ->
        val d = enAttente
        enAttente = null
        if (accordee && d != null) armer(d)
        else if (!accordee) portee.launch { messages?.showSnackbar("Notifications refusées : l'alerte ne peut pas vous prévenir.") }
    }
    CarteMonArret(
        app.star, (lignes as? EtatModule.Disponible)?.fichier?.donnees, arret,
        onChoisir = { nouveau ->
            portee.launch {
                app.preferences.enregistrerArret(nouveau)
                if (alerte != null && alerte.arret != nouveau) app.rappels.annulerAlerteBus() // l'alerte visait l'ancien arrêt
            }
        },
        alerte = alerte,
        delaiAlerte = delai,
        lignePreferee = lignePreferee,
        onLignePreferee = { l -> portee.launch { app.preferences.enregistrerLignePreferee(l) } },
        destination = destination,
        onDestination = { d -> portee.launch { app.preferences.enregistrerDestination(d) } },
        onAlerter = { d ->
            when {
                alerte?.ligne == d.ligne && alerte.destination == d.destination -> portee.launch { app.rappels.annulerAlerteBus() }
                notifications.autorisees() -> armer(d)
                else -> { enAttente = d; notifications.demander() }
            }
        },
        onAnnulerAlerte = { portee.launch { app.rappels.annulerAlerteBus() } },
        onDelaiAlerte = { portee.launch { app.preferences.enregistrerDelaiAlerteBus(it) } },
    )
}

// --- Écrans des onglets ----------------------------------------------------------------------

@Composable
fun EcranFamilles(app: ServicesCesson, onPersonnaliser: () -> Unit) =
    EcranTuiles(app, ONGLET_FAMILLES, onPersonnaliser)

@Composable
fun EcranAujourdhui(app: ServicesCesson, onPersonnaliser: () -> Unit) {
    val vigilance by remember(app) { app.depot.vigicrues() }.collectAsStateWithLifecycle()
    val pollution by remember(app) { app.depot.episodesPollution() }.collectAsStateWithLifecycle()
    val meteo by remember(app) { app.depot.vigilanceMeteo() }.collectAsStateWithLifecycle()
    val maintenant = rememberMaintenant()
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val crue = vigilance.enAlerte()
    val vigilanceMeteo = meteo.enVigilance(maintenant)
    val episode = pollution.episodeEnAlerte(aujourdhui)
    // Vigilance crues ou météo jaune ou plus, procédure de pollution aujourd'hui ou demain : toujours en tête,
    // hors des cartes personnalisables.
    EcranTuiles(app, ONGLET_ACCUEIL, onPersonnaliser,
        entete = if (crue || vigilanceMeteo || episode) ({
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (crue) BandeauCrue(vigilance)
                if (vigilanceMeteo) BandeauVigilanceMeteo(meteo)
                if (episode) BandeauPollution(pollution)
            }
        }) else null)
}

@Composable
fun EcranBouger(app: ServicesCesson, onPersonnaliser: () -> Unit) =
    EcranTuiles(app, ONGLET_BOUGER, onPersonnaliser)

@Composable
fun EcranSortir(app: ServicesCesson, onPersonnaliser: () -> Unit) =
    EcranTuiles(app, ONGLET_SORTIR, onPersonnaliser)

@Composable
fun EcranEnvironnement(app: ServicesCesson, onPersonnaliser: () -> Unit) =
    EcranTuiles(app, ONGLET_ENVIRONNEMENT, onPersonnaliser)

@Composable
fun EcranPratique(app: ServicesCesson, onPersonnaliser: () -> Unit) =
    EcranTuiles(app, ONGLET_PRATIQUE, onPersonnaliser)

private const val PROMESSE = "Aucun compte, aucune publicité, aucune donnée collectée."

/** Sur iPhone, notre serveur garde un numéro anonyme pour les alertes : la promesse ne dit que ce qui reste vrai. */
private const val PROMESSE_AVEC_ALERTES = "Aucun compte, aucune publicité, aucun suivi."

/** La promesse et, s'il y a lieu, ce que notre serveur garde. Au début du guide et de « À propos ». */
@Composable
fun Promesse() {
    val mention = LocalInfosApp.current.mentionAlertes
    Text(if (mention == null) PROMESSE else PROMESSE_AVEC_ALERTES, style = MaterialTheme.typography.titleMedium)
    if (mention != null) Text(mention, style = MaterialTheme.typography.bodyMedium)
}
