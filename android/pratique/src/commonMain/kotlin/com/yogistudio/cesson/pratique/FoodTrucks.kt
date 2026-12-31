package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.distanceM
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.texte.deuxChiffres
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.JourCalendaire
import com.yogistudio.cesson.core.modele.Lieu
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Miroir de backend/cesson/collecteurs/food_trucks.py : une semaine type (jours et heures habituels),
// avec la date du prochain service et les absences quand HelloTrucks les connaît.

const val MODULE_FOOD_TRUCKS = "food_trucks"

@Serializable
data class DonneesFoodTrucks(
    val camions: List<Camion> = emptyList(),
    val passages: List<PassageCamion> = emptyList(),
    @SerialName("jours_feries") val joursFeries: List<JourFerie> = emptyList(),
)

@Serializable
data class Camion(
    val id: String, val nom: String, val cuisines: List<String> = emptyList(), val lien: String,
    val vignette: String? = null,
)

/** [fin] : dernier jour compris ; null si le retour n'est pas annoncé. */
@Serializable
data class AbsenceCamion(val debut: JourCalendaire, val fin: JourCalendaire? = null)

/**
 * Passage habituel, chaque semaine sauf [periodicite] (« en semaine paire ») ; [jour] : 1 lundi, 7 dimanche. [fin] avant
 * [debut] : service fini après minuit. [prochain] : date du service en cours ou du prochain, absences déjà déduites.
 */
@Serializable
data class PassageCamion(
    val camion: String,
    val jour: Int,
    val debut: String,
    val fin: String,
    val lieu: Lieu,
    val marche: Boolean = false,
    val periodicite: String? = null,
    val prochain: JourCalendaire? = null,
    val absences: List<AbsenceCamion> = emptyList(),
) {
    /** Le camion vient-il ce jour-là ? La prochaine date fait foi ; au-delà, le rythme habituel hors absences. */
    fun aLieu(date: LocalDate): Boolean = when {
        date.dayOfWeek.value != jour -> false
        prochain != null && date <= prochain -> date == prochain
        prochain != null && periodicite != null -> false  // date suivante inconnue
        else -> absences.none { date >= it.debut && (it.fin == null || date <= it.fin) }
    }
}

@Serializable
data class JourFerie(val jour: JourCalendaire, val nom: String)

fun DepotModules.foodTrucks(): StateFlow<EtatModule<DonneesFoodTrucks>> = suivre(MODULE_FOOD_TRUCKS, DonneesFoodTrucks.serializer())

/** Un camion à un endroit, un jour donné. */
data class Service(
    val camion: Camion, val lieu: Lieu, val debut: LocalDateTime, val fin: LocalDateTime, val marche: Boolean,
    val periodicite: String? = null,
)

/** [ferie] : nom du jour férié ; les horaires habituels n'y valent pas, la carte le dit au lieu de les montrer. */
data class JourneeFoodTrucks(val jour: LocalDate, val services: List<Service>, val ferie: String? = null)

/** Une ligne de la carte : un camion, ou tout le marché (ses camions sont côte à côte). */
data class LigneFoodTrucks(val services: List<Service>, val distance: Double?) {
    val marche: Boolean get() = services.first().marche
    val lieu: Lieu get() = services.first().lieu
    val debut: LocalDateTime get() = services.minOf { it.debut }
    val fin: LocalDateTime get() = services.maxOf { it.fin }
}

/** Les journées avec des food trucks, sur une semaine. Aujourd'hui : sans les services terminés, et absent s'ils le sont tous. */
fun journeesFoodTrucks(d: DonneesFoodTrucks, maintenant: LocalDateTime): List<JourneeFoodTrucks> {
    val camions = d.camions.associateBy { it.id }
    val feries = d.joursFeries.associate { it.jour to it.nom }
    return (0L..6L).mapNotNull { n ->
        val jour = maintenant.toLocalDate().plusDays(n)
        val services = d.passages.filter { it.aLieu(jour) }.mapNotNull { p ->
            val camion = camions[p.camion] ?: return@mapNotNull null
            val debut = jour.atTime(LocalTime.parse(p.debut))
            val fin = jour.atTime(LocalTime.parse(p.fin)).let { if (it.isAfter(debut)) it else it.plusDays(1) }
            Service(camion, p.lieu, debut, fin, p.marche, p.periodicite)
        }.filter { it.fin.isAfter(maintenant) }
        if (services.isEmpty()) null else JourneeFoodTrucks(jour, services, feries[jour])
    }
}

/** Du plus proche au plus loin si la position est connue, sinon par heure de début. Le marché tient sur une ligne. */
fun lignesFoodTrucks(services: List<Service>, position: Coord?): List<LigneFoodTrucks> {
    val (marche, ailleurs) = services.partition { it.marche }
    val groupes = ailleurs.map { listOf(it) } + listOf(marche.sortedBy { it.camion.nom.lowercase() }).filter { it.isNotEmpty() }
    val lignes = groupes.map { g ->
        LigneFoodTrucks(g, position?.let { p -> g.mapNotNull { it.lieu.coord }.minOfOrNull { distanceM(p, it) } })
    }
    val parHeure = compareBy<LigneFoodTrucks>({ it.debut }, { it.fin }, { it.services.first().camion.nom })
    return lignes.sortedWith(if (position == null) parHeure else compareBy<LigneFoodTrucks> { it.distance ?: Double.MAX_VALUE }.then(parHeure))
}

private val JOUR_LONG = FormatFr("EEEE d MMMM")

/** « Aujourd'hui », « Demain, mercredi 16 décembre », « Lundi 21 décembre ». */
fun libelleJournee(jour: LocalDate, aujourdhui: LocalDate): String = when (jour) {
    aujourdhui -> "Aujourd'hui"
    aujourdhui.plusDays(1) -> "Demain, ${JOUR_LONG.format(jour)}"
    else -> JOUR_LONG.format(jour).replaceFirstChar { it.uppercase() }
}

/**
 * Quand la carte s'ouvre sur un autre jour : « Plus de food truck aujourd'hui. Prochain passage : demain, mercredi 16
 * décembre. » ; « Pas de food truck » si aucun ne passe ce jour de la semaine. Null si [prochaine] est aujourd'hui.
 */
fun texteRienAujourdhui(d: DonneesFoodTrucks, prochaine: JourneeFoodTrucks, aujourdhui: LocalDate): String? {
    if (prochaine.jour == aujourdhui) return null
    val passes = d.passages.any { it.aLieu(aujourdhui) } && d.joursFeries.none { it.jour == aujourdhui }
    val debut = "${if (passes) "Plus" else "Pas"} de food truck aujourd'hui."
    // Jour férié : l'avertissement qui suit nomme déjà le jour, sans promettre de passage.
    if (prochaine.ferie != null) return debut
    return "$debut Prochain passage : ${libelleJournee(prochaine.jour, aujourdhui).replaceFirstChar { it.lowercase() }}."
}

/** « 11h30 », « 14h ». */
private fun heure(t: LocalDateTime): String = if (t.minute == 0) "${t.hour}h" else "${t.hour}h${deuxChiffres(t.minute)}"

/** « 11h30 – 14h » ; pendant le service, « jusqu'à 14h ». */
fun horairesLigne(debut: LocalDateTime, fin: LocalDateTime, maintenant: LocalDateTime): String =
    if (debut.isAfter(maintenant)) "${heure(debut)} – ${heure(fin)}" else "jusqu'à ${heure(fin)}"

fun texteFerie(j: JourneeFoodTrucks, aujourdhui: LocalDate): String =
    "${libelleJournee(j.jour, aujourdhui)} : jour férié (${j.ferie}). Les camions ne suivent peut-être pas leurs horaires habituels, " +
        "vérifiez sur leur fiche HelloTrucks."
