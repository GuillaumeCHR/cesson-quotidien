package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Horodatage
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesHandball (backend/cesson/collecteurs/handball.py). */
@Serializable
data class DonneesHandball(
    val saison: String,
    @SerialName("a_venir") override val aVenir: List<Match> = emptyList(),
    val dernier: Match? = null,
) : ProgrammeMatchs {
    override val club get() = ClubMatchs.HANDBALL
}

/** Les clubs dont on suit les matchs à domicile. Leurs favoris partagent la liste des spectacles favoris, avec ce préfixe. */
enum class ClubMatchs(val prefixe: String, val sport: String) {
    HANDBALL("handball:", "Handball"),
    FOOTBALL("football:", "Football"),
}

/** Matchs à domicile d'un club : mêmes favoris et mêmes rappels pour tous. */
interface ProgrammeMatchs {
    val club: ClubMatchs
    val aVenir: List<Match>
}

@Serializable
data class Match(
    val id: String, // stable si le match est déplacé
    val debut: Horodatage,
    @SerialName("horaire_a_confirmer") val horaireAConfirmer: Boolean = false,
    val adversaire: String,
    val competition: String? = null,
    val tour: String,
    val salle: String,
    @SerialName("score_cesson") val scoreCesson: Int? = null,
    @SerialName("score_adversaire") val scoreAdversaire: Int? = null,
    val billetterie: String? = null,
)

const val MODULE_HANDBALL = "handball"
const val URL_CLUB_HANDBALL = "https://www.cesson-handball.com/pro/saison"

fun Match.cleFavori(club: ClubMatchs) = club.prefixe + id

/** Favori d'un match, quel que soit le club. */
fun estFavoriMatch(cle: String): Boolean = ClubMatchs.entries.any { cle.startsWith(it.prefixe) }

/** « Handball, 16e journée, à la Glaz Arena. Allez Cesson ! », « Football, 12e journée, au stade Roger Belliard… ». */
fun texteRappelMatch(club: ClubMatchs, m: Match): String {
    val lieu = if (m.salle.startsWith("Stade")) "au ${m.salle.replaceFirstChar { it.lowercase() }}" else "à la ${m.salle}"
    return "${club.sport}, ${m.tour}, $lieu. Allez Cesson !"
}

fun DepotModules.handball(): StateFlow<EtatModule<DonneesHandball>> = suivre(MODULE_HANDBALL, DonneesHandball.serializer())

/** Un match reste affiché jusqu'à 2 h après le coup d'envoi (la fiche du serveur peut dater de quelques heures). */
private val DUREE_MATCH = Duration.ofHours(2)

fun prochainsMatchs(d: ProgrammeMatchs, maintenant: Instant): List<Match> =
    d.aVenir.filter { it.debut.plus(DUREE_MATCH).isAfter(maintenant) }.sortedBy { it.debut }

/** Les matchs du club repris par l'agenda de la ville (« Cesson Rennes Métropole Handball : match ») : ils ont leur carte. */
fun estMatchDuClub(e: Evenement): Boolean = e.titre.startsWith("Cesson Rennes Métropole Handball", ignoreCase = true)

private val HEURE = FormatFr("H'h'mm")

/** « 20h30 », « 20h », ou « horaire à confirmer ». */
fun heureMatch(m: Match): String =
    if (m.horaireAConfirmer) "horaire à confirmer" else HEURE.format(m.debut.atZone(FuseauCesson)).removeSuffix("00")

/** « Victoire 29-28 contre Aix-en-Provence », « Défaite… », « Match nul… ». */
fun resultat(m: Match): String? = resultat(m.scoreCesson ?: return null, m.scoreAdversaire ?: return null, m.adversaire)

fun resultat(c: Int, a: Int, adversaire: String): String {
    val issue = when {
        c > a -> "Victoire"
        c < a -> "Défaite"
        else -> "Match nul"
    }
    return "$issue $c-$a contre $adversaire"
}

/** Rappel d'un match favori, la veille à partir de 18h, comme les spectacles. La clé change si le match est déplacé. */
fun rappelsMatchs(d: ProgrammeMatchs, favoris: Set<String>, maintenant: ZonedDateTime, deja: Set<String>): List<RappelSpectacle> {
    val demain = maintenant.toLocalDate().plusDays(1)
    if (maintenant.hour < HEURE_RAPPEL_VEILLE) return emptyList()
    return d.aVenir.filter { it.cleFavori(d.club) in favoris && it.debut.atZone(FuseauCesson).toLocalDate() == demain }.map { m ->
        val heure = if (m.horaireAConfirmer) "" else " ${heureMatch(m)}"
        RappelSpectacle("${m.cleFavori(d.club)}|veille|${m.debut}", "Demain$heure : Cesson – ${m.adversaire}",
            texteRappelMatch(d.club, m))
    }.filter { it.cle !in deja }
}
