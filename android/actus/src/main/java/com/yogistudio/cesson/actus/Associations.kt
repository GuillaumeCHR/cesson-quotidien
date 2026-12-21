package com.yogistudio.cesson.actus

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

/** Miroir de DonneesAssociations (backend/cesson/collecteurs/associations.py) : sans aucune coordonnée de contact. */
@Serializable
data class DonneesAssociations(
    val associations: List<Association> = emptyList(),
    val publics: List<String> = emptyList(),
    val annuaire: String,
)

@Serializable
data class Association(
    val id: String,
    val nom: String,
    val activites: List<String> = emptyList(),
    val publics: List<String> = emptyList(),
    val presentation: String? = null,
    val site: String? = null,
    val logo: String? = null, // chemin sur le serveur de l'app
    @SerialName("mis_a_jour") val misAJour: String,
)

const val MODULE_ASSOCIATIONS = "associations"

fun DepotModules.associations(): StateFlow<EtatModule<DonneesAssociations>> = suivre(MODULE_ASSOCIATIONS, DonneesAssociations.serializer())

/** Libellé court d'un public : « Adultes », « Enfants et ados », « Moins de 5 ans ». */
fun libellePublic(p: String): String = when {
    p.contains("jeunes", ignoreCase = true) || p.contains("5 ans") -> "Moins de 5 ans"
    p.contains("enfant", ignoreCase = true) || p.contains("ado", ignoreCase = true) -> "Enfants et ados"
    else -> p
}

private fun sansAccents(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.FRANCE)

/** Associations dont le nom, une activité ou la présentation contient chaque mot cherché, pour un public (null = tous). */
fun filtrerAssociations(liste: List<Association>, recherche: String, public: String?): List<Association> {
    val mots = sansAccents(recherche).split(Regex("\\s+")).filter { it.isNotBlank() }
    return liste.filter { a ->
        (public == null || public in a.publics) &&
            sansAccents(listOf(a.nom, a.activites.joinToString(" "), a.presentation.orEmpty()).joinToString(" ")).let { t ->
                mots.all { it in t }
            }
    }.sortedBy { a ->
        // Le nom et l'activité passent avant un mot trouvé dans la présentation.
        if (mots.isEmpty() || mots.all { it in sansAccents(a.nom + " " + a.activites.joinToString(" ")) }) 0 else 1
    }
}

/** « Danses de salon, rock » : les activités, la première avec une majuscule. */
fun libelleActivites(a: Association): String = a.activites.joinToString(", ").replaceFirstChar { it.uppercase() }
