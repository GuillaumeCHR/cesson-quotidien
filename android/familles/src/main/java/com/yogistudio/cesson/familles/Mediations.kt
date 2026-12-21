package com.yogistudio.cesson.familles

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Miroir de DonneesMediations (backend/cesson/collecteurs/mediations.py). */
@Serializable
data class DonneesMediations(
    val annee: String,
    val page: String,
    val inscriptions: String = "",
    val guides: List<GuideMediations> = emptyList(),
    @SerialName("rendez_vous") val rendezVous: List<RendezVousScolaire> = emptyList(),
)

@Serializable
data class GuideMediations(val niveau: String, val lien: String)

@Serializable
data class RendezVousScolaire(
    val id: String,
    val titre: String,
    val type: String,
    val genre: String? = null,
    val par: String? = null,
    val entite: String,
    val niveaux: List<String> = emptyList(),
    val classes: String,
    val du: JourCalendaire,
    val au: JourCalendaire,
    val seances: List<JourCalendaire> = emptyList(),
    val horaires: String? = null,
    val precision: String? = null,
    @SerialName("sans_date") val sansDate: Boolean = false,
    val lieu: String? = null,
    val tarif: String? = null,
    val note: String? = null,
    @SerialName("a_confirmer") val aConfirmer: String? = null,
)

const val MODULE_MEDIATIONS = "mediations"

fun DepotModules.mediations(): StateFlow<EtatModule<DonneesMediations>> = suivre(MODULE_MEDIATIONS, DonneesMediations.serializer())

/** Niveaux scolaires (identifiant du serveur, libellé), dans l'ordre. */
val NIVEAUX_SCOLAIRES = listOf("maternelle" to "Maternelle", "elementaire" to "Élémentaire", "college" to "Collège", "lycee" to "Lycée")

fun libelleNiveau(id: String): String = NIVEAUX_SCOLAIRES.firstOrNull { it.first == id }?.second ?: id

/** Rendez-vous pas encore terminés, pour un niveau (null = tous) ; le serveur les a déjà triés. */
fun prochainesMediations(d: DonneesMediations, niveau: String?, aujourdhui: LocalDate): List<RendezVousScolaire> =
    d.rendezVous.filter { !it.au.isBefore(aujourdhui) && (niveau == null || niveau in it.niveaux) }

private val JOUR = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
private val JOUR_COURT = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)

/** « 11 et 12 mars », « 26 nov. et 3 déc. » : le mois n'est répété que quand il change. */
private fun jours(liste: List<LocalDate>): String {
    val textes = liste.mapIndexed { i, j ->
        if (i < liste.lastIndex && liste[i + 1].month == j.month) j.dayOfMonth.toString() else JOUR_COURT.format(j)
    }
    return if (textes.size == 1) textes[0] else textes.dropLast(1).joinToString(", ") + " et " + textes.last()
}

/**
 * Quand, toujours rapporté à l'ouverture (la liste est triée par date d'ouverture) : « Jeu. 4 févr. »,
 * « Du 4 nov. au 17 déc. », « Du 3 au 4 déc. », « Mi-novembre », « Dates à préciser ».
 */
fun quandMediation(r: RendezVousScolaire): String = when {
    r.sansDate -> "Dates à préciser"
    r.precision != null -> r.precision
    r.du == r.au -> JOUR.format(r.du).replaceFirstChar { it.uppercase() }
    r.du.month == r.au.month -> "Du ${r.du.dayOfMonth} au ${JOUR_COURT.format(r.au)}"
    else -> "Du ${JOUR_COURT.format(r.du)} au ${JOUR_COURT.format(r.au)}"
}

/** Séances encore à venir d'un rendez-vous sur plusieurs jours : « Séances les 10 et 17 déc. », ou null. */
fun seancesMediation(r: RendezVousScolaire, aujourdhui: LocalDate): String? {
    if (r.du == r.au) return null
    val restantes = r.seances.filter { !it.isBefore(aujourdhui) }.ifEmpty { return null }
    return if (restantes.size == 1) "Séance le ${JOUR.format(restantes[0])}" else "Séances les ${jours(restantes)}"
}

/** « Danse · Cie Les Bestioles » */
fun sousTitreMediation(r: RendezVousScolaire): String? = listOfNotNull(r.genre, r.par).joinToString(" · ").ifEmpty { null }

/** « Auditorium du Pont des Arts · 9h et 10h30 · 6 € par élève » */
fun detailsMediation(r: RendezVousScolaire): String? =
    listOfNotNull(r.lieu, r.horaires, r.tarif).joinToString(" · ").ifEmpty { null }
