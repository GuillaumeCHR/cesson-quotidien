package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesAgenda (backend/cesson/collecteurs/agenda.py). */
@Serializable
data class DonneesAgenda(val evenements: List<Evenement> = emptyList())

@Serializable
data class Evenement(
    val id: String,
    val titre: String,
    val categorie: String? = null,
    val du: JourCalendaire,
    val au: JourCalendaire,
    val horaires: String? = null,
    val lieu: String? = null,
    val conditions: String? = null,
    val resume: String? = null,
    val lien: String,
    val theme: String? = null,
    val saison: Boolean = false,
    val famille: String = "autre",
    val vignette: String? = null,
    @SerialName("credit_photo") val creditPhoto: String? = null,
    val statut: String? = null,
)

const val MODULE_AGENDA = "agenda"

fun DepotModules.agenda(): StateFlow<EtatModule<DonneesAgenda>> = suivre(MODULE_AGENDA, DonneesAgenda.serializer())

/** Filtres de l'agenda (hors saison culturelle, qui a sa carte) : famille (null = tout) et libellé. */
val FILTRES_AGENDA = listOf(null to "Tout", "associations" to "Associations", "culture" to "Culture libre",
    "sport" to "Sport et Glaz Arena", "mediatheque" to "Médiathèque")

/**
 * Événements de l'agenda encore en cours ou à venir, filtrés par famille, groupés par jour. Sans la saison culturelle, ni
 * les matchs du club de handball, ni les animations de la médiathèque publiées sur Billetweb : elles ont leur carte.
 */
fun agendaParJour(
    d: DonneesAgenda, famille: String?, aujourdhui: LocalDate, animations: List<Animation> = emptyList(),
): List<Pair<LocalDate, List<Evenement>>> =
    grouper(d.evenements.filter {
        !it.saison && !estMatchDuClub(it) && !estAnimationMediatheque(it, animations) && (famille == null || it.famille == famille)
    }, aujourdhui)

/** Spectacles de la saison culturelle à venir, groupés par jour. */
fun saisonParJour(d: DonneesAgenda, aujourdhui: LocalDate): List<Pair<LocalDate, List<Evenement>>> =
    grouper(d.evenements.filter { it.saison }, aujourdhui)

private fun grouper(evenements: List<Evenement>, aujourdhui: LocalDate): List<Pair<LocalDate, List<Evenement>>> =
    evenements
        .filter { !it.au.isBefore(aujourdhui) }
        .groupBy { maxOf(it.du, aujourdhui) }
        .toList()
        .sortedBy { it.first }

/** « Aujourd'hui », « Demain », « Jeudi 19 novembre ». */
fun libelleJour(j: LocalDate, aujourdhui: LocalDate): String = when (j) {
    aujourdhui -> "Aujourd'hui"
    aujourdhui.plusDays(1) -> "Demain"
    else -> j.dayOfWeek.nomFr().replaceFirstChar { it.uppercase() } +
        " ${j.dayOfMonth} ${j.month.nomFr()}"
}

/** Pour un événement sur plusieurs jours : « jusqu'au 18 déc. ». */
fun libelleJusquau(e: Evenement): String? =
    if (e.au == e.du) null else "jusqu'au ${e.au.dayOfMonth} ${e.au.month.nomCourtFr()}"

/** Rappel d'un spectacle favori : la veille à partir de 18h, ou dès que la Ville l'annonce annulé, reporté ou déplacé. */
data class RappelSpectacle(val cle: String, val titre: String, val texte: String)

const val HEURE_RAPPEL_VEILLE = 18

fun rappelsSpectacles(d: DonneesAgenda, favoris: Set<String>, maintenant: ZonedDateTime, deja: Set<String>): List<RappelSpectacle> {
    val demain = maintenant.toLocalDate().plusDays(1)
    return d.evenements.filter { it.id in favoris && !it.au.isBefore(maintenant.toLocalDate()) }.mapNotNull { e ->
        val titre = titreSpectacle(e.titre)
        val ou = e.lieu?.let { " au $it" }.orEmpty().replace(" au Auditorium", " à l'Auditorium").replace(" au Médiathèque", " à la Médiathèque")
        when {
            e.statut != null -> RappelSpectacle("${e.id}|${e.statut}", "$titre : ${e.statut.lowercase()}",
                "La Ville indique « ${e.statut} » pour ce spectacle. Plus d'informations sur sa page.")
            e.du == demain && maintenant.hour >= HEURE_RAPPEL_VEILLE -> RappelSpectacle("${e.id}|veille|${e.du}",
                "Demain${e.horaires?.substringBefore(" ")?.let { " $it" }.orEmpty()} : $titre", "Spectacle$ou. Bon spectacle !")
            else -> null
        }
    }.filter { it.cle !in deja }
}
