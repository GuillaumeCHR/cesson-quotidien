package com.yogistudio.cesson.transport

import kotlin.time.Duration
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Horodatage
import com.yogistudio.cesson.core.modele.JourCalendaire
import com.yogistudio.cesson.core.modele.Lieu
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.formaterHeure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesTrains (backend/cesson/collecteurs/trains.py). */
@Serializable
data class DonneesTrains(
    val halte: Lieu,
    val directions: List<DirectionTrain> = emptyList(),
    val departs: List<DepartTrain> = emptyList(),
    @SerialName("temps_reel_disponible") val tempsReelDisponible: Boolean = false,
    val horaires: List<HoraireTrain> = emptyList(),
    /** Changements à venir, et ceux des 60 derniers jours quand [historiqueChangements] (serveur du 14/12/2026). */
    val changements: List<ChangementGrille> = emptyList(),
    /** Vrai : le serveur publie aussi les changements passés ; le téléphone n'a plus à deviner un train déplacé. */
    @SerialName("historique_changements") val historiqueChangements: Boolean = false,
    /** Message du serveur pour la carte (nouvelle grille SNCF, travaux…), affiché tel quel. */
    val annonce: String? = null,
    /** Perturbations générales en Bretagne et vers Paris-Montparnasse, avec le texte de la SNCF. */
    val perturbations: List<PerturbationTrains> = emptyList(),
    /** Toutes les perturbations en une ligne : « Tempête : trains perturbés en Bretagne et vers Paris ». */
    @SerialName("resume_perturbations") val resumePerturbations: String? = null,
    /** Vrai : [annonce] ne fait que reprendre [perturbations], pour les versions qui ne les connaissent pas. */
    @SerialName("annonce_perturbation") val annoncePerturbation: Boolean = false,
)

/**
 * Changement durable de la grille SNCF dans les cinq semaines : train déplacé (avant et après), supprimé (sans
 * après) ou nouveau (sans avant). Heures de Paris, « 07:08 ».
 */
@Serializable
data class ChangementGrille(
    val direction: String,
    val avant: String? = null,
    val apres: String? = null,
    val destination: String = "",
    @SerialName("a_partir_du") val aPartirDu: JourCalendaire,
    val jours: List<Int> = emptyList(),
    val numero: String? = null,
)

/**
 * Départ régulier de la halte (« 07:08 » vers Rennes) et ses jours de circulation de la semaine à venir. [precision] :
 * texte du serveur (« dès le 14/12 », « jusqu'au 13/12 ») la semaine d'un changement de grille.
 */
@Serializable
data class HoraireTrain(
    val heure: String,
    val direction: String,
    val destination: String,
    val dates: List<JourCalendaire> = emptyList(),
    val numeros: List<String> = emptyList(),
    val precision: String? = null,
)

@Serializable
data class DirectionTrain(val id: String, val libelle: String)

@Serializable
data class DepartTrain(
    val ligne: String,
    val destination: String,
    @SerialName("heure_theorique") val heureTheorique: Horodatage,
    @SerialName("heure_reelle") val heureReelle: Horodatage? = null,
    val statut: StatutTrain = StatutTrain.THEORIQUE,
    val numero: String,
    val direction: String,
    @SerialName("retard_min") val retardMin: Int? = null,
    /** Fin d'affichage fixée par le serveur : départ réel d'un train en retard, train suivant pour un supprimé. */
    @SerialName("visible_jusqu_a") val visibleJusquA: Horodatage? = null,
)

@Serializable
enum class StatutTrain {
    @SerialName("a_l_heure") A_L_HEURE,
    @SerialName("retard") RETARD,
    @SerialName("supprime") SUPPRIME,
    @SerialName("theorique") THEORIQUE,
}

const val MODULE_TRAINS = "trains"

fun DepotModules.trains(): StateFlow<EtatModule<DonneesTrains>> = suivre(MODULE_TRAINS, DonneesTrains.serializer())

/** Les cartes montrent les trains des 24 heures à venir : le soir, ceux du lendemain matin. */
val HORIZON_TRAINS: Duration = Duration.ofHours(24)

/**
 * Départs encore visibles dans une direction, sur les 24 heures à venir ; un train supprimé reste
 * affiché, barré, jusqu'au départ du train suivant.
 */
fun departsDeLaDirection(d: DonneesTrains, direction: String, maintenant: Instant): List<DepartTrain> {
    val limite = maintenant.plus(HORIZON_TRAINS)
    return d.departs.filter { it.direction == direction }
        .filter { it.heureTheorique.isBefore(limite) }
        .filter { finAffichage(it.visibleJusquA, it.heureReelle, it.heureTheorique).isAfter(maintenant) }
        .sortedBy { it.heureTheorique }
}

/** « 21h12 » aujourd'hui, « demain 06h43 » ensuite : sur 24 heures, un train ne peut être que de l'un ou de l'autre. */
fun formaterHeureTrain(instant: Instant, maintenant: Instant): String {
    val jour = instant.atZone(FuseauCesson).toLocalDate()
    val demain = jour == maintenant.atZone(FuseauCesson).toLocalDate().plusDays(1)
    return if (demain) "demain ${formaterHeure(instant, instant)}" else formaterHeure(instant, maintenant)
}

/** Fin d'affichage d'un départ : celle du serveur, sinon 2 min après son départ (données d'un ancien serveur). */
fun finAffichage(visibleJusquA: Instant?, reelle: Instant?, theorique: Instant): Instant =
    visibleJusquA ?: (reelle ?: theorique).plusSeconds(120)

/**
 * Les [n] prochains départs, plus ceux dont l'horaire prévu est passé (en retard, ou supprimés) : gardés par le
 * serveur pour ne pas perdre l'information, ils ne prennent pas la place des prochains.
 */
fun <T> prochainsEtPasses(departs: List<T>, n: Int, maintenant: Instant, theorique: (T) -> Instant): List<T> {
    val (passes, aVenir) = departs.partition { theorique(it).isBefore(maintenant) }
    return passes + aVenir.take(n)
}

/** Libellé du statut, toujours en texte : la couleur ne porte jamais seule l'information. */
fun libelleStatut(t: DepartTrain): String = when (t.statut) {
    StatutTrain.A_L_HEURE -> "à l'heure"
    StatutTrain.RETARD -> "+${t.retardMin ?: 0} min"
    StatutTrain.SUPPRIME -> "supprimé"
    StatutTrain.THEORIQUE -> "horaire prévu"
}
