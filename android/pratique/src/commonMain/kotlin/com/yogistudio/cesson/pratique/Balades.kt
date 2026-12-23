package com.yogistudio.cesson.pratique

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Lieu
import com.yogistudio.cesson.core.texte.decimales
import com.yogistudio.cesson.core.texte.deuxChiffres
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesBalades (backend/cesson/collecteurs/balades.py). */
@Serializable
data class DonneesBalades(val balades: List<Balade> = emptyList())

@Serializable
enum class ModeBalade(val libelle: String) {
    @SerialName("pied") PIED("À pied"),
    @SerialName("velo") VELO("À vélo"),
}

@Serializable
data class Balade(
    val id: String,
    val nom: String,
    val mode: ModeBalade,
    /** Absente : Cesson-Sévigné. */
    val commune: String? = null,
    @SerialName("longueur_km") val longueurKm: Double,
    @SerialName("duree_min") val dureeMin: Int,
    val depart: Lieu,
    val description: String? = null,
    /** Couleur du balisage, « Jaune ». */
    val balisage: String? = null,
    val lien: String? = null,
    /** Morceaux du tracé, en points (latitude, longitude) ; vide quand seuls le départ et la distance sont connus. */
    val traces: List<List<List<Double>>> = emptyList(),
)

const val MODULE_BALADES = "balades"

fun DepotModules.balades(): StateFlow<EtatModule<DonneesBalades>> = suivre(MODULE_BALADES, DonneesBalades.serializer())

/** « 12 km », « 9,5 km ». */
fun formaterKm(km: Double): String =
    if (km % 1.0 == 0.0) "${km.toInt()} km" else "${decimales(km, 1)} km"

/** « 15 min », « 3 h », « 1 h 15 ». */
fun formaterDuree(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${deuxChiffres(minutes % 60)}"
}

/** « 12 km · environ 3 h ». */
fun Balade.resume(): String = "${formaterKm(longueurKm)} · environ ${formaterDuree(dureeMin)}"

/** Le tracé au format GPX 1.1, lu par OsmAnd, Organic Maps ou une montre ; les morceaux séparés restent séparés. */
fun Balade.gpx(): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    append("<gpx version=\"1.1\" creator=\"Cesson'App\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
    append("<metadata><name>${xml(nom)}</name><copyright author=\"OpenStreetMap contributors\">")
    append("<license>https://opendatacommons.org/licenses/odbl/1-0/</license></copyright></metadata>\n")
    depart.coord?.let { append("<wpt lat=\"${it.lat}\" lon=\"${it.lon}\"><name>${xml("Départ : ${depart.nom}")}</name></wpt>\n") }
    append("<trk><name>${xml(nom)}</name>\n")
    traces.forEach { morceau ->
        append("<trkseg>")
        morceau.forEach { (lat, lon) -> append("<trkpt lat=\"$lat\" lon=\"$lon\"/>") }
        append("</trkseg>\n")
    }
    append("</trk>\n</gpx>\n")
}

private fun xml(texte: String): String =
    texte.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
