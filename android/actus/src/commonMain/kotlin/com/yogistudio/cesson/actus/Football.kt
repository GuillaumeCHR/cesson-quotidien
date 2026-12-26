package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import com.yogistudio.cesson.core.temps.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesFootball (backend/cesson/collecteurs/football.py) : l'équipe première de l'OC Cesson, en National 2. */
@Serializable
data class DonneesFootball(
    val saison: String,
    @SerialName("a_venir") override val aVenir: List<Match> = emptyList(), // à domicile seulement
    val dernier: DernierMatch? = null,
) : ProgrammeMatchs {
    override val club get() = ClubMatchs.FOOTBALL
}

/** Dernier match joué, à domicile ou à l'extérieur. */
@Serializable
data class DernierMatch(
    val date: JourCalendaire,
    val domicile: Boolean,
    val adversaire: String,
    val competition: String? = null,
    val tour: String,
    @SerialName("score_cesson") val scoreCesson: Int,
    @SerialName("score_adversaire") val scoreAdversaire: Int,
)

const val MODULE_FOOTBALL = "football"
const val URL_CLUB_FOOTBALL = "https://www.occessonfootball.com/wp/"

fun DepotModules.football(): StateFlow<EtatModule<DonneesFootball>> = suivre(MODULE_FOOTBALL, DonneesFootball.serializer())

private val JOUR_DERNIER = FormatFr("d MMM")

/** « Dernier match : défaite 1-2 contre Rennes B (12 déc.). » ; à l'extérieur, c'est dit. Une ligne sur un téléphone. */
fun phraseDernierMatch(m: DernierMatch): String {
    val issue = resultat(m.scoreCesson, m.scoreAdversaire, m.adversaire).replaceFirstChar { it.lowercase() }
    return "Dernier match : $issue (${if (m.domicile) "" else "à l'extérieur, "}${JOUR_DERNIER.format(m.date)})."
}
