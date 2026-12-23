package com.yogistudio.cesson.eau

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesEauPotable (backend/cesson/collecteurs/eau_potable.py). */
@Serializable
data class DonneesEauPotable(
    val secteurs: List<SecteurEau> = emptyList(),
    val lien: String? = null,
)

/** Un réseau de distribution qui dessert une partie de Cesson (« Nord », « Sud »). */
@Serializable
data class SecteurEau(
    val quartier: String,
    val reseau: String,
    @SerialName("nom_reseau") val nomReseau: String,
    val exploitant: String? = null,
    @SerialName("dernier_prelevement") val dernierPrelevement: JourCalendaire,
    /** Commune du prélèvement retenu quand ce n'est pas Cesson (réseau partagé avec Rennes). */
    @SerialName("lieu_prelevement") val lieuPrelevement: String? = null,
    val conforme: Boolean,
    @SerialName("references_respectees") val referencesRespectees: Boolean = true,
    /** Conclusion sanitaire de l'ARS, telle quelle. */
    val conclusion: String,
    @SerialName("prelevements_12_mois") val prelevements12Mois: Int = 0,
    @SerialName("non_conformes_12_mois") val nonConformes12Mois: Int = 0,
    val mesures: List<MesureEau> = emptyList(),
)

@Serializable
data class MesureEau(
    val code: String,
    val nom: String,
    val valeur: String,
    val nombre: Double? = null,
    val limite: String? = null,
    val date: JourCalendaire,
)

const val MODULE_EAU_POTABLE = "eau_potable"

fun DepotModules.eauPotable(): StateFlow<EtatModule<DonneesEauPotable>> = suivre(MODULE_EAU_POTABLE, DonneesEauPotable.serializer())

/** Dureté en degrés français : « eau douce » à « eau très dure » (échelle usuelle). */
fun qualifierDurete(degres: Double): String = when {
    degres < 7 -> "eau très douce"
    degres < 15 -> "eau douce"
    degres < 25 -> "eau moyennement dure"
    degres < 42 -> "eau dure"
    else -> "eau très dure"
}

/** « Nord de Cesson », « Toute la commune ». */
fun SecteurEau.titre(): String = if (quartier.startsWith("Toute")) quartier else "$quartier de Cesson"

/** « 21 analyses du réseau en 12 mois, toutes conformes », « …, dont 1 non conforme ». */
fun SecteurEau.bilan(): String {
    val n = prelevements12Mois
    val analyses = if (n == 1) "1 analyse" else "$n analyses"
    return when (nonConformes12Mois) {
        0 -> if (n == 1) "$analyses du réseau en 12 mois, conforme" else "$analyses du réseau en 12 mois, toutes conformes"
        1 -> "$analyses du réseau en 12 mois, dont 1 non conforme"
        else -> "$analyses du réseau en 12 mois, dont $nonConformes12Mois non conformes"
    }
}
