package com.yogistudio.cesson.transport

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Miroir de DonneesTravaux (backend/cesson/collecteurs/travaux.py). */
@Serializable
data class DonneesTravaux(val chantiers: List<Chantier> = emptyList())

@Serializable
data class Chantier(
    val id: Int,
    val lieu: String,
    val nature: String? = null,
    val mesures: List<String> = emptyList(),
    /** Circulation interdite, au moins en partie : la rue est barrée. */
    val fermeture: Boolean = false,
    val gene: Gene = Gene.NULLE,
    val nuit: Boolean = false,
    val debut: JourCalendaire,
    /** Dernier jour du chantier, inclus. */
    val fin: JourCalendaire,
    val lat: Double? = null,
    val lon: Double? = null,
)

/** Gêne annoncée par Rennes Métropole, de la plus faible à la plus forte. */
@Serializable
enum class Gene {
    @SerialName("nulle") NULLE,
    @SerialName("limitee") LIMITEE,
    @SerialName("difficile") DIFFICILE,
    @SerialName("a_eviter") A_EVITER,
}

const val MODULE_TRAVAUX = "travaux"
const val URL_PLAN_TRAVAUX = "https://travaux.rennesmetropole.fr/"

fun DepotModules.travaux(): StateFlow<EtatModule<DonneesTravaux>> = suivre(MODULE_TRAVAUX, DonneesTravaux.serializer())

fun Chantier.enCours(aujourdhui: LocalDate): Boolean = !debut.isAfter(aujourdhui) && !fin.isBefore(aujourdhui)

/** Chantier qui mérite d'être vu en carte compacte : rue barrée, ou gêne au moins limitée. */
fun Chantier.notable(): Boolean = fermeture || gene >= Gene.LIMITEE

/** Chantiers en cours et à venir ; ceux dont le dernier jour est passé (données de la veille) sont retirés. */
data class VueTravaux(val enCours: List<Chantier>, val aVenir: List<Chantier>)

fun vueTravaux(d: DonneesTravaux, aujourdhui: LocalDate): VueTravaux {
    val actuels = d.chantiers.filter { !it.fin.isBefore(aujourdhui) }
    return VueTravaux(
        enCours = actuels.filter { it.enCours(aujourdhui) }
            .sortedWith(compareByDescending<Chantier> { it.gene }.thenByDescending { it.fermeture }),
        aVenir = actuels.filter { it.debut.isAfter(aujourdhui) }.sortedBy { it.debut },
    )
}

/**
 * Les [max] chantiers montrés sur la carte, parmi les gênants en cours ou qui commencent d'ici [horizon] jours : les
 * « Secteur à éviter » d'abord, même à venir, puis ceux en cours, puis les prochains.
 */
fun VueTravaux.pourCarte(aujourdhui: LocalDate, horizon: Long, max: Int): VueTravaux {
    val proches = aVenir.filter { !it.debut.isAfter(aujourdhui.plusDays(horizon)) }
    val choisis = (enCours + proches).filter { it.notable() }
        .sortedByDescending { it.gene == Gene.A_EVITER }  // tri stable : le reste garde son ordre
        .take(max).toSet()
    return VueTravaux(enCours.filter { it in choisis }, proches.filter { it in choisis })
}

/** « 2 rues barrées, 5 autres chantiers » ; « Aucun chantier » quand la commune est tranquille. */
fun resumeTravaux(enCours: List<Chantier>): String {
    if (enCours.isEmpty()) return "Aucun chantier sur la voirie de Cesson aujourd'hui."
    val barrees = enCours.count { it.fermeture }
    val autres = enCours.size - barrees
    return listOfNotNull(
        when (barrees) { 0 -> null; 1 -> "1 rue barrée"; else -> "$barrees rues barrées" },
        when (autres) {
            0 -> null
            1 -> if (barrees > 0) "1 autre chantier" else "1 chantier"
            else -> if (barrees > 0) "$autres autres chantiers" else "$autres chantiers"
        },
    ).joinToString(", ").replaceFirstChar { it.uppercase() } + " aujourd'hui."
}

private val JOUR = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
private val JOUR_SEUL = DateTimeFormatter.ofPattern("d", Locale.FRENCH)
private val JOUR_MOIS = DateTimeFormatter.ofPattern("d MMMM", Locale.FRENCH)

private fun premier(texte: String, d: LocalDate) = if (d.dayOfMonth == 1) texte.replaceFirst(Regex("\\b1\\b"), "1er") else texte
private fun jourLong(d: LocalDate) = premier(JOUR.format(d), d)
private fun jourMois(d: LocalDate) = premier(JOUR_MOIS.format(d), d)

/** Période lisible : « jusqu'au vendredi 18 décembre », « mercredi 9 décembre », « du 10 au 11 décembre »… */
fun periode(c: Chantier, aujourdhui: LocalDate): String {
    val demain = aujourdhui.plusDays(1)
    return when {
        c.enCours(aujourdhui) -> when (c.fin) {
            aujourdhui -> "aujourd'hui seulement"
            demain -> "jusqu'à demain"
            else -> "jusqu'au ${jourLong(c.fin)}"
        }
        c.debut == c.fin -> if (c.debut == demain) "demain" else jourLong(c.debut)
        c.debut == demain -> "à partir de demain, jusqu'au ${jourLong(c.fin)}"
        c.debut.month == c.fin.month && c.debut.year == c.fin.year -> "du ${premier(JOUR_SEUL.format(c.debut), c.debut)} au ${jourMois(c.fin)}"
        else -> "du ${jourMois(c.debut)} au ${jourMois(c.fin)}"
    }
}

fun Gene.libelle(): String? = when (this) {
    Gene.A_EVITER -> "Secteur à éviter"
    Gene.DIFFICILE -> "Circulation difficile"
    Gene.LIMITEE, Gene.NULLE -> null
}
