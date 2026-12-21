package com.yogistudio.cesson.pratique

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Lieu
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesVelo (backend/cesson/collecteurs/velo.py). */
@Serializable
data class DonneesVelo(
    val parkings: List<ParkingVelo> = emptyList(),
    val gonflages: List<StationGonflage> = emptyList(),
    val pistes: List<Piste> = emptyList(),
)

@Serializable
enum class TypeParking(val libelle: String) {
    @SerialName("arceaux") ARCEAUX("Arceaux"),
    @SerialName("abrite") ABRITE("Abrité"),
    @SerialName("box") BOX("Box"),
    @SerialName("securise") SECURISE("Sécurisé"),
}

@Serializable
data class ParkingVelo(
    val lieu: Lieu,
    val type: TypeParking,
    val places: Int,
    /** « Abonnement Korrigo » ; absent quand l'accès est libre. */
    val acces: String? = null,
)

@Serializable
data class StationGonflage(val lieu: Lieu, val reparation: Boolean = false)

@Serializable
enum class TypePiste(val libelle: String) {
    @SerialName("piste") PISTE("Piste séparée"),
    @SerialName("partagee") PARTAGEE("Partagée avec les piétons"),
    @SerialName("chaussee") CHAUSSEE("Sur la chaussée"),
}

/** Un tronçon : ses points (latitude, longitude). */
@Serializable
data class Piste(val type: TypePiste, val trace: List<List<Double>>)

const val MODULE_VELO = "velo"

fun DepotModules.velo(): StateFlow<EtatModule<DonneesVelo>> = suivre(MODULE_VELO, DonneesVelo.serializer())

/** Couvert ou fermé : mieux qu'un arceau pour la journée. */
val ParkingVelo.protege: Boolean get() = type != TypeParking.ARCEAUX

/** « 34 places », « 100 places · Abonnement Korrigo ». */
fun ParkingVelo.detail(): String = listOfNotNull("$places place${if (places > 1) "s" else ""}", acces).joinToString(" · ")

fun StationGonflage.detail(): String = if (reparation) "Gonflage et outils de réparation" else "Gonflage"
