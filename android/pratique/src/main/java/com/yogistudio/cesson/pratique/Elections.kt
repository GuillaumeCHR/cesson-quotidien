package com.yogistudio.cesson.pratique

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Miroir de DonneesElections (backend/cesson/collecteurs/elections.py) : fiches de Service-Public.fr. */
@Serializable
data class DonneesElections(
    val elections: List<Election> = emptyList(),
    val inscription: InscriptionListes? = null,
    val liens: LiensElections,
)

@Serializable
data class Election(
    val nom: String, // « Élection présidentielle »
    val prochain: String, // tel que publié : « 18 avril et 2 mai 2027 », « Mars 2028 », « 2029 »
    val tours: List<JourCalendaire> = emptyList(),
    val mois: Int? = null,
    val annee: Int,
    val precedent: String? = null,
)

@Serializable
data class InscriptionListes(
    val titre: String,
    @SerialName("date_limite") val dateLimite: JourCalendaire,
    @SerialName("date_cas_particuliers") val dateCasParticuliers: JourCalendaire? = null,
    val lien: String,
)

@Serializable
data class LiensElections(
    val situation: String,
    val inscription: String,
    val procuration: String,
    val calendrier: String,
    val ville: String,
)

const val MODULE_ELECTIONS = "elections"

fun DepotModules.elections(): StateFlow<EtatModule<DonneesElections>> = suivre(MODULE_ELECTIONS, DonneesElections.serializer())

/** « Présidentielle », « Départementales », « Législatives ». */
val Election.nomCourt: String
    get() = nom.replace(Regex("""^[ÉE]lections?\s+"""), "").replace(Regex("""\s*\(.*\)"""), "")
        .replaceFirstChar { it.uppercase() }

private val JOUR = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)
private val JOUR_SANS_ANNEE = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
private val MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

/** « dimanche 18 avril 2027 », « vendredi 1er mars ». */
fun jourElection(d: LocalDate, annee: Boolean = true): String =
    (if (annee) JOUR else JOUR_SANS_ANNEE).format(d).replace(Regex("""^(\S+) 1 """), "$1 1er ")

/** Quand a lieu l'élection : « dimanche 18 avril 2027 », « mars 2028 », « 2029 ». */
fun Election.quand(): String = when {
    tours.size == 1 -> jourElection(tours[0])
    tours.isNotEmpty() -> "${jourElection(tours[0], annee = false)} et ${jourElection(tours.last())}"
    mois != null -> MOIS.format(LocalDate.of(annee, mois, 1))
    else -> "$annee"
}

/** Dernier jour possible du vote. */
fun Election.fin(): LocalDate = tours.lastOrNull()
    ?: mois?.let { LocalDate.of(annee, it, 1).plusMonths(1).minusDays(1) } ?: LocalDate.of(annee, 12, 31)

fun prochaines(d: DonneesElections, aujourdhui: LocalDate): List<Election> = d.elections.filter { !it.fin().isBefore(aujourdhui) }

/** Les élections suivantes, réunies quand elles ont lieu ensemble : « Départementales et régionales » en mars 2028. */
fun regroupees(elections: List<Election>): List<Pair<String, String>> =
    elections.groupBy { it.prochain.lowercase() }.values.map { g ->
        val noms = g.map { it.nomCourt }
        val nom = if (noms.size == 1) noms[0] else noms.dropLast(1).joinToString(", ") + " et " + noms.last().lowercase()
        nom to g[0].quand()
    }

/** Le prochain tour à venir (ou du jour) : son numéro (1, 2) et sa date. */
fun prochainTour(e: Election, aujourdhui: LocalDate): Pair<Int, LocalDate>? =
    e.tours.withIndex().firstOrNull { !it.value.isBefore(aujourdhui) }?.let { it.index + 1 to it.value }

/** « Aujourd'hui », « Demain », « Dans 134 jours ». */
fun dans(jours: Long): String = when (jours) {
    0L -> "Aujourd'hui"
    1L -> "Demain"
    else -> "Dans $jours jours"
}

/** Où en est l'inscription sur les listes électorales pour le prochain scrutin. */
sealed interface EtatInscription {
    data class Ouverte(val jusquau: LocalDate, val joursRestants: Long) : EtatInscription
    data class CasParticuliers(val jusquau: LocalDate) : EtatInscription
    data object Close : EtatInscription
}

fun etatInscription(i: InscriptionListes, aujourdhui: LocalDate): EtatInscription = when {
    !aujourdhui.isAfter(i.dateLimite) -> EtatInscription.Ouverte(i.dateLimite, ChronoUnit.DAYS.between(aujourdhui, i.dateLimite))
    i.dateCasParticuliers != null && !aujourdhui.isAfter(i.dateCasParticuliers) -> EtatInscription.CasParticuliers(i.dateCasParticuliers)
    else -> EtatInscription.Close
}

/** Le dernier mois, la date limite d'inscription passe en alerte. */
const val JOURS_ALERTE_INSCRIPTION = 30L
