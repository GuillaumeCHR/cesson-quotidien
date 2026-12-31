package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.distanceM
import kotlin.math.ceil
import com.yogistudio.cesson.core.texte.sansAccents
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Horodatage
import com.yogistudio.cesson.core.modele.JsonCesson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import com.yogistudio.cesson.core.donnees.avecParametre
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.io.IOException

// --- Lignes de Cesson (module lignes_star du backend) -------------------------------------------

/** Miroir de DonneesLignesStar (backend/cesson/collecteurs/lignes_star.py). */
@Serializable
data class DonneesLignesStar(
    val lignes: List<LigneStar> = emptyList(),
    val arrets: List<ArretStar> = emptyList(),
    /** Tous les arrêts du réseau, pour choisir la destination de « Mon trajet réseau Star » n'importe où. */
    val reseau: List<ArretStar> = emptyList(),
    /** Couleurs de toutes les lignes du réseau, par nom court ([lignes] ne donne que celles de Cesson). */
    val couleurs: Map<String, CouleurLigne> = emptyMap(),
)

@Serializable
data class CouleurLigne(val fond: String, val texte: String)

/** Couleur de chaque ligne par son nom court : tout le réseau, à défaut (données d'avant) les lignes de Cesson. */
fun DonneesLignesStar.couleursParLigne(): Map<String, CouleurLigne> =
    lignes.associate { it.nomCourt to CouleurLigne(it.couleur, it.couleurTexte) } + couleurs

/** Arrêt de Cesson, quais regroupés ; [nom] est celui des jeux temps réel. */
@Serializable
data class ArretStar(
    val nom: String,
    val modes: List<Mode> = emptyList(),
    val lignes: List<String> = emptyList(),
    /** [lat, lon] de chaque quai (arrêts du réseau). */
    val quais: List<List<Double>> = emptyList(),
)

/** Au-delà, un arrêt n'est plus « à proximité ». */
const val RAYON_PROXIMITE_M = 2000.0

/** Un arrêt à proximité : son quai le plus proche et la distance à vol d'oiseau jusqu'à lui. */
data class ArretProche(val arret: ArretStar, val quai: Coord, val distance: Double) {
    /** Marche estimée : 80 m par minute, et 30 % de détour par rapport à la ligne droite. */
    val minutesAPied: Int get() = ceil(distance * 1.3 / 80).toInt().coerceAtLeast(1)
}

/** Les [nombre] arrêts les plus proches, du plus proche au plus loin. */
fun arretsProches(reseau: List<ArretStar>, position: Coord, nombre: Int): List<ArretProche> =
    reseau.mapNotNull { a ->
        a.quais.filter { it.size == 2 }.map { (lat, lon) -> Coord(lat, lon) }
            .map { ArretProche(a, it, distanceM(position, it)) }.minByOrNull { it.distance }
    }.filter { it.distance <= RAYON_PROXIMITE_M }.sortedBy { it.distance }.take(nombre)

/** Itinéraire à pied dans l'app de cartes ; sur iPhone, l'app le convertit en lien d'Apple Plans. */
fun lienAPied(c: Coord): String = "google.navigation:q=${c.lat},${c.lon}&mode=w"

/** Recherche insensible aux accents, à la casse et aux tirets : « chene » trouve « Chêne Germain ». */
fun filtrerArrets(arrets: List<ArretStar>, recherche: String): List<ArretStar> {
    val r = normaliser(recherche)
    return if (r.isEmpty()) arrets else arrets.filter { normaliser(it.nom).contains(r) || it.lignes.any { l -> normaliser(l) == r } }
}

@Serializable
data class LigneStar(
    val id: String,
    @SerialName("nom_court") val nomCourt: String,
    @SerialName("nom_long") val nomLong: String,
    val mode: Mode = Mode.BUS,
    val famille: String? = null,
    val couleur: String,
    @SerialName("couleur_texte") val couleurTexte: String,
)

@Serializable
enum class Mode {
    @SerialName("bus") BUS,
    @SerialName("metro") METRO,
    @SerialName("train") TRAIN,
}

const val MODULE_LIGNES_STAR = "lignes_star"

fun DepotModules.lignesStar(): StateFlow<EtatModule<DonneesLignesStar>> =
    suivre(MODULE_LIGNES_STAR, DonneesLignesStar.serializer())

// --- Prochains départs, demandés directement à STAR -----------------------------------------------

enum class StatutDepart { TEMPS_REEL, THEORIQUE }

/** Un départ, au format du modèle commun (entité Depart). */
data class Depart(
    val arret: String,
    val ligne: String,
    val mode: Mode,
    val destination: String,
    val heure: Instant, // heure réelle si connue, sinon théorique
    val heureTheorique: Instant?,
    val statut: StatutDepart,
)

/** Pôle d'échanges suivi : nom de l'arrêt dans les jeux STAR (bus et métro portent le même nom). */
const val POLE_VIASILVA = "Cesson - Viasilva"

@Serializable
private data class Reponse<T>(val results: List<T> = emptyList())

@Serializable
private data class PassageBus(
    val nomcourtligne: String,
    val destination: String,
    val nomarret: String,
    val depart: Horodatage? = null,
    val departtheorique: Horodatage? = null,
    val precision: String? = null,
    val visibilite: String? = null,
)

@Serializable
private data class PassageMetro(
    val nomcourtligne: String,
    val destination: String,
    val nomarret: String,
    val depart: Horodatage? = null,
    // Chaîne seule pour le bus, liste pour le métro : on accepte les deux.
    val precision: JsonElement? = null,
)

private fun JsonElement?.contientTempsReel(): Boolean = when (this) {
    null -> false
    is JsonPrimitive -> content == TEMPS_REEL
    else -> runCatching { jsonArray.any { it.jsonPrimitive.content == TEMPS_REEL } }.getOrDefault(false)
}

private const val TEMPS_REEL = "Temps réel"

/** « Cesson - Viasilva » et « Cesson-Viasilva » désignent le même lieu. */
internal fun normaliser(nom: String): String =
    sansAccents(nom).replace(Regex("[^A-Za-z0-9]"), "").lowercase()

fun decoderBus(json: String): List<Depart> =
    JsonCesson.decodeFromString(Reponse.serializer(PassageBus.serializer()), json).results
        .filter { it.visibilite == null || it.visibilite == "Grand public" }
        .mapNotNull { p ->
            val heure = p.depart ?: p.departtheorique ?: return@mapNotNull null
            Depart(p.nomarret, p.nomcourtligne, Mode.BUS, p.destination, heure, p.departtheorique,
                if (p.precision == TEMPS_REEL) StatutDepart.TEMPS_REEL else StatutDepart.THEORIQUE)
        }

fun decoderMetro(json: String): List<Depart> =
    JsonCesson.decodeFromString(Reponse.serializer(PassageMetro.serializer()), json).results
        .mapNotNull { p ->
            val heure = p.depart ?: return@mapNotNull null
            Depart(p.nomarret, p.nomcourtligne, Mode.METRO, p.destination, heure, null,
                if (p.precision.contientTempsReel()) StatutDepart.TEMPS_REEL else StatutDepart.THEORIQUE)
        }

/** La ligne préférée d'abord (ses directions dans leur ordre), puis les autres, ordre inchangé. */
fun prioriser(directions: List<Direction>, lignePreferee: String?): List<Direction> =
    if (lignePreferee == null) directions else directions.sortedBy { if (it.ligne == lignePreferee) 0 else 1 }

/**
 * Départs utiles à afficher : ni déjà passés, ni arrivées au terminus (un bus dont la destination
 * est l'arrêt lui-même ne prend personne), triés par heure.
 */
fun departsUtiles(departs: List<Depart>, maintenant: Instant): List<Depart> =
    departs
        .filter { normaliser(it.destination) != normaliser(it.arret) }
        .filter { !it.heure.isBefore(maintenant.minusSeconds(30)) }
        .sortedBy { it.heure }

/** Une ligne et une direction, avec leurs prochains départs : c'est ainsi que la carte les montre. */
data class Direction(val ligne: String, val mode: Mode, val destination: String, val departs: List<Depart>)

/** Métro d'abord, puis par prochain départ ; au plus [parDirection] horaires par direction. */
fun regrouper(departs: List<Depart>, parDirection: Int = 3): List<Direction> =
    departs.groupBy { it.ligne to it.destination }
        .map { (cle, d) -> Direction(cle.first, d.first().mode, cle.second, d.sortedBy { it.heure }.take(parDirection)) }
        .sortedWith(compareBy({ it.mode != Mode.METRO }, { it.departs.first().heure }))

/** « 1 min », « 12 min », puis l'heure au-delà d'une heure. « Maintenant » sous la minute. */
fun formaterAttente(heure: Instant, maintenant: Instant, heureLocale: (Instant) -> String): String {
    val minutes = Duration.between(maintenant, heure).toMinutes()
    return when {
        minutes < 1 -> "maintenant"
        minutes < 60 -> "$minutes min"
        else -> heureLocale(heure)
    }
}

class ErreurStar(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Client des jeux temps réel de data.explore.star.fr (ODbL). L'app l'interroge directement : seuls le nom de
 * l'arrêt et l'adresse IP du téléphone parviennent à STAR.
 *
 * Avec [cle] (clé d'API gratuite du portail, injectée à la compilation), les appels comptent sur le quota du compte
 * (2 millions par jour) au lieu du quota anonyme commun à tout le portail (150 000 par jour, épuisé certains soirs).
 * Si la clé est refusée ou son quota épuisé, on retente sans elle : la clé n'est jamais un point de panne.
 */
class ClientStar(
    internal val client: HttpClient,
    internal val base: String = "https://data.explore.star.fr/api/explore/v2.1/catalog/datasets",
    private val cle: String = "",
) {
    suspend fun departs(nomArret: String): List<Depart> = withContext(Dispatchers.Default) {
        coroutineScope {
            val bus = async { lire("tco-bus-circulation-passages-tr", nomArret, ::decoderBus) }
            val metro = async { lire("tco-metro-circulation-passages-tr", nomArret, ::decoderMetro) }
            metro.await() + bus.await()
        }
    }

    private suspend fun lire(jeu: String, nomArret: String, decoder: (String) -> List<Depart>): List<Depart> {
        val url = avecParametre(avecParametre(avecParametre("$base/$jeu/records",
            "where", "nomarret=\"${nomArret.replace("\"", "")}\""), "order_by", "depart"), "limit", "100")
        return decoder(appeler(url), decoder)
    }

    /**
     * GET sans cache (un horaire temps réel d'il y a deux minutes est faux), avec la clé si elle existe. Clé refusée
     * (401, 403) ou quota du compte épuisé (429) : une seconde tentative anonyme.
     */
    internal suspend fun appeler(url: String): String {
        suspend fun requete(avecCle: Boolean) = client.get(url) {
            header("Cache-Control", "no-cache")
            if (avecCle) header("Authorization", "Apikey $cle")
        }
        try {
            var r = requete(cle.isNotBlank())
            if (cle.isNotBlank() && r.status.value in setOf(401, 403, 429)) r = requete(false)
            if (!r.status.isSuccess()) throw ErreurStar("STAR a répondu ${r.status.value}")
            return r.bodyAsText()
        } catch (e: ErreurStar) {
            throw e
        } catch (e: IOException) {
            throw ErreurStar("STAR injoignable", e)
        }
    }

    internal fun <T> decoder(json: String, lecture: (String) -> T): T = try {
        lecture(json)
    } catch (e: IllegalArgumentException) {
        throw ErreurStar("réponse STAR illisible", e) // SerializationException en hérite
    }
}
