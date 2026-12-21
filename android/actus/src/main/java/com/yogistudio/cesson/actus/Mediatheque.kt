package com.yogistudio.cesson.actus

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Horodatage
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Miroir de DonneesMediatheque (backend/cesson/collecteurs/mediatheque.py). */
@Serializable
data class DonneesMediatheque(val animations: List<Animation> = emptyList())

@Serializable
data class Animation(
    val id: String,
    val titre: String,
    val seances: List<SeanceAnimation> = emptyList(),
    val description: String? = null,
    @SerialName("mots_cles") val motsCles: List<String> = emptyList(),
    val lien: String,
    val vignette: String? = null,
)

@Serializable
data class SeanceAnimation(val debut: Horodatage, val fin: Horodatage? = null)

const val MODULE_MEDIATHEQUE = "mediatheque"
const val URL_ANIMATIONS_MEDIATHEQUE = "https://www.billetweb.fr/pro/nos-rdvs"

fun DepotModules.mediatheque(): StateFlow<EtatModule<DonneesMediatheque>> = suivre(MODULE_MEDIATHEQUE, DonneesMediatheque.serializer())

/** Sans heure de fin, une séance reste affichée une heure après son début. */
private val DUREE_PAR_DEFAUT = Duration.ofHours(1)

/** Animations qui ont encore une séance à venir (ou en cours), avec leurs seules séances à venir, par prochaine séance. */
fun prochainesAnimations(d: DonneesMediatheque, maintenant: Instant): List<Animation> =
    d.animations.mapNotNull { a ->
        val seances = a.seances.filter { (it.fin ?: it.debut.plus(DUREE_PAR_DEFAUT)).isAfter(maintenant) }.sortedBy { it.debut }
        if (seances.isEmpty()) null else a.copy(seances = seances)
    }.sortedBy { it.seances.first().debut }

private val JOUR = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
private val JOUR_COURT = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
private val HEURE = DateTimeFormatter.ofPattern("H'h'mm", Locale.FRENCH)

private fun heure(i: Instant) = HEURE.format(i.atZone(FuseauCesson)).removeSuffix("00")

/** « Mar. 8 déc. · 18h30-20h30 », « Mer. 23 déc. · 15h ». */
fun libelleSeance(s: SeanceAnimation): String {
    val jour = JOUR.format(s.debut.atZone(FuseauCesson)).replaceFirstChar { it.uppercase() }
    return "$jour · ${heure(s.debut)}" + (s.fin?.let { "-${heure(it)}" } ?: "")
}

/** « Aussi le 5 janv., le 2 févr. et le 16 mars » pour les séances suivantes, ou null. */
fun autresSeances(a: Animation, max: Int = 3): String? {
    val dates = a.seances.drop(1).take(max).map { "le " + JOUR_COURT.format(it.debut.atZone(FuseauCesson)) }
    return when (dates.size) {
        0 -> null
        1 -> "Aussi ${dates[0]}"
        else -> "Aussi ${dates.dropLast(1).joinToString(", ")} et ${dates.last()}"
    }
}

private fun cleTitre(t: String): String =
    java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
        .replace(Regex("[^a-z0-9]+"), " ").trim()

/**
 * Un événement de l'agenda de la ville qui reprend une animation Billetweb (« Atelier d'écriture » pour « Atelier
 * d'écriture créative ») : à la médiathèque, un jour de séance, et l'un des titres commence par l'autre.
 */
fun estAnimationMediatheque(e: Evenement, animations: List<Animation>): Boolean {
    if (e.famille != "mediatheque" && e.lieu?.contains("médiathèque", ignoreCase = true) != true) return false
    val titre = cleTitre(e.titre).takeIf { it.isNotEmpty() } ?: return false
    return animations.any { a ->
        val autre = cleTitre(a.titre)
        (autre.startsWith(titre) || titre.startsWith(autre)) && a.seances.any {
            val jour = it.debut.atZone(FuseauCesson).toLocalDate()
            !jour.isBefore(e.du) && !jour.isAfter(e.au)
        }
    }
}
