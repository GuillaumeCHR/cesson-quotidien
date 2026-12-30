package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Horodatage
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesCinema (backend/cesson/collecteurs/cinema.py). */
@Serializable
data class DonneesCinema(
    val salle: String,
    val adresse: String? = null,
    val films: List<Film> = emptyList(),
    val annonces: List<String> = emptyList(),
    val tarifs: String? = null,
    val grille: String,
)

@Serializable
data class Film(
    val titre: String,
    val vo: Boolean = false,
    @SerialName("sortie_nationale") val sortieNationale: Boolean = false, // séances du jour de la sortie
    @SerialName("avant_premiere") val avantPremiere: Boolean = false, // séances d'avant la sortie
    val seances: List<Seance> = emptyList(),
    val fiche: Fiche? = null,
    @SerialName("page_salle") val pageSalle: String? = null, // page du film sur le site du cinéma (réservation)
)

/** Miroir de Fiche (backend/cesson/collecteurs/fiches_films.py) : TMDB et Wikidata, facultative. */
@Serializable
data class Fiche(
    val tmdb: Int,
    val titre: String,
    @SerialName("titre_original") val titreOriginal: String? = null,
    val annee: Int? = null,
    val realisateurs: List<String> = emptyList(),
    val distribution: List<String> = emptyList(),
    @SerialName("duree_min") val dureeMin: Int? = null,
    val genres: List<String> = emptyList(),
    val synopsis: String? = null,
    val resume: String? = null,
    val classification: String? = null,
    val affiche: String? = null,
    val wikipedia: String? = null,
    val allocine: String? = null,
    @SerialName("page_tmdb") val pageTmdb: String,
)

/** « 1h54 », « 52 min ». */
fun duree(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60}h${deuxChiffres(minutes % 60)}"

/** Ligne sous le titre : « Martin Scorsese · 1h54 · Crime ». */
fun ligneFiche(f: Fiche): String = listOfNotNull(
    f.realisateurs.firstOrNull(), f.dureeMin?.let(::duree), f.genres.firstOrNull(),
).joinToString(" · ")

@Serializable
data class Seance(
    val debut: Horodatage,
    val tarif: String? = null,
    val note: String? = null,
    val version: String? = null,
    val reservation: String? = null, // billetterie de la séance, quand elle est en vente
)

const val MODULE_CINEMA = "cinema"

fun DepotModules.cinema(): StateFlow<EtatModule<DonneesCinema>> = suivre(MODULE_CINEMA, DonneesCinema.serializer())

/** Séances d'un jour, film par film, dans l'ordre de l'horaire. */
fun seancesDuJour(d: DonneesCinema, jour: LocalDate, maintenant: Instant): List<Pair<Film, List<Seance>>> =
    d.films.mapNotNull { f ->
        f.seances.filter { it.debut.atZone(FuseauCesson).toLocalDate() == jour && !it.debut.isBefore(maintenant.minusSeconds(15 * 60)) }
            .takeIf { it.isNotEmpty() }?.let { f to it }
    }.sortedBy { it.second.first().debut }

/**
 * Note des séances d'un jour (« Présenté par… »). Le serveur y répète « Avant-première » pour les versions de l'app
 * sans l'étiquette : seule, elle ferait doublon, et ne doit pas cacher la vraie note d'une séance suivante.
 */
fun noteDuJour(film: Film, seances: List<Seance>): String? =
    seances.mapNotNull { it.note }
        .filterNot { film.avantPremiere && it == "Avant-première" }
        .firstOrNull()?.let { if (film.avantPremiere) it.removePrefix("Avant-première. ") else it }

/** Jours qui ont au moins une séance à venir, à partir d'aujourd'hui. */
fun joursDeSeance(d: DonneesCinema, maintenant: Instant): List<LocalDate> {
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    return d.films.flatMap { f -> f.seances.map { it.debut.atZone(FuseauCesson).toLocalDate() } }
        .filter { !it.isBefore(aujourdhui) }.distinct().sorted()
        .filter { j -> seancesDuJour(d, j, maintenant).isNotEmpty() }
}
