package com.yogistudio.cesson.pratique

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Locale

// Miroir de backend/cesson/collecteurs/deliberations.py. Les objets arrivent déjà en casse normale, les noms de
// particuliers déjà remplacés par « un particulier » sur le serveur.

const val MODULE_DELIBERATIONS = "deliberations"

@Serializable
data class DonneesDeliberations(
    val seances: List<SeanceConseil>,
    @SerialName("url_jeu") val urlJeu: String,
)

@Serializable
data class SeanceConseil(val date: JourCalendaire, val deliberations: List<Deliberation>)

@Serializable
data class Deliberation(
    val numero: String,
    val objet: String,
    val matiere: String? = null,
    @SerialName("url_pdf") val urlPdf: String? = null,
)

fun DepotModules.deliberations(): StateFlow<EtatModule<DonneesDeliberations>> =
    suivre(MODULE_DELIBERATIONS, DonneesDeliberations.serializer())

private val FormatDateLongue = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE)

/** « Dernier conseil : 20 novembre 2026 – 11 délibérations ». */
fun resumeDernierConseil(s: SeanceConseil): String {
    val n = s.deliberations.size
    return "Dernier conseil : ${FormatDateLongue.format(s.date)} – $n délibération${if (n > 1) "s" else ""}"
}

fun dateSeance(s: SeanceConseil): String = "Conseil du ${FormatDateLongue.format(s.date)}"

/** Les [n] objets les plus récents : derniers numéros de la dernière séance d'abord. */
fun derniersObjets(d: DonneesDeliberations, n: Int = 3): List<Deliberation> =
    d.seances.firstOrNull()?.deliberations?.sortedByDescending { it.numero }?.take(n).orEmpty()
