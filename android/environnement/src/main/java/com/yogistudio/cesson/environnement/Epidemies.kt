package com.yogistudio.cesson.environnement

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import com.yogistudio.cesson.core.modele.Tendance
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

// Miroir de backend/cesson/collecteurs/epidemies.py. Tendance et niveau sont calculés sur le serveur (méthode décrite
// dans ce fichier) : l'app les affiche et décide seulement des notifications.

const val MODULE_EPIDEMIES = "epidemies"
/** Nom affiché : « maladies virales », jamais « épidémies » (choix de l'utilisateur, 13/12/2026). */
const val TITRE_MALADIES_VIRALES = "Maladies virales : grippe et Covid-19"
const val URL_ODISSE = "https://odisse.santepubliquefrance.fr/"
const val MENTION_EPIDEMIES = "Information à titre indicatif. Pour toute question de santé, consultez un professionnel."

@Serializable
data class DonneesEpidemies(val indicateurs: List<IndicateurEpidemie>)

@Serializable
enum class NiveauEpidemie {
    @SerialName("faible") FAIBLE,
    @SerialName("modere") MODERE,
    @SerialName("eleve") ELEVE,
    @SerialName("tres_eleve") TRES_ELEVE,
    @SerialName("inconnu") INCONNU,
}

@Serializable
data class PointEpidemie(val semaine: String, val debut: JourCalendaire, val valeur: Double)

@Serializable
data class IndicateurEpidemie(
    val id: String,
    val maladie: String,
    val titre: String,
    val explication: String,
    val zone: String,
    val unite: String,
    @SerialName("pour_cent_mille") val pourCentMille: Boolean,
    @SerialName("url_source") val urlSource: String,
    val semaine: String,
    @SerialName("debut_semaine") val debutSemaine: JourCalendaire,
    val valeur: Double,
    val tendance: Tendance,
    val variation: Double? = null,
    val niveau: NiveauEpidemie,
    val seuils: List<Double> = emptyList(),
    @SerialName("meme_semaine_saison_precedente") val memeSemaineSaisonPrecedente: Double? = null,
    val saison: List<PointEpidemie>,
    val notifiable: Boolean,
)

fun DepotModules.epidemies(): StateFlow<EtatModule<DonneesEpidemies>> = suivre(MODULE_EPIDEMIES, DonneesEpidemies.serializer())

/** Maladies qu'on peut suivre en notification (urgences d'Ille-et-Vilaine), dans l'ordre d'affichage. */
val MALADIES_NOTIFIABLES: List<Pair<String, String>> = listOf("grippe" to "Grippe", "covid" to "Covid-19")

fun libelleNiveau(n: NiveauEpidemie): String = when (n) {
    NiveauEpidemie.FAIBLE -> "faible"
    NiveauEpidemie.MODERE -> "modéré"
    NiveauEpidemie.ELEVE -> "élevé"
    NiveauEpidemie.TRES_ELEVE -> "très élevé"
    NiveauEpidemie.INCONNU -> "inconnu"
}

/** Accordé avec « circulation » : « très élevée », « modérée », « faible ». */
fun libelleNiveauFeminin(n: NiveauEpidemie): String = libelleNiveau(n).let { if (it.endsWith("é")) it + "e" else it }

/** « en hausse », « stable »… ; la flèche l'accompagne à l'écran, jamais seule. */
fun libelleTendanceEpidemie(t: Tendance): String = when (t) {
    Tendance.HAUSSE -> "en hausse"
    Tendance.BAISSE -> "en baisse"
    Tendance.STABLE -> "stable"
    Tendance.INCONNUE -> "tendance inconnue"
}

fun flecheTendance(t: Tendance): String = when (t) {
    Tendance.HAUSSE -> "↑"
    Tendance.BAISSE -> "↓"
    Tendance.STABLE -> "→"
    Tendance.INCONNUE -> ""
}

/** « S49 » pour « 2026-S49 ». */
fun numeroSemaine(semaine: String): String = semaine.substringAfter("-")

private val FormatJourMois = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)

/** « semaine du 30 novembre ». */
fun libelleSemaine(i: IndicateurEpidemie): String = "semaine du ${FormatJourMois.format(i.debutSemaine)}"

/**
 * Valeur lisible : un taux pour 100 000 passages devient un pourcentage (« 0,6 % des passages aux urgences ») ;
 * l'indicateur des eaux usées, sans unité parlante, reste un nombre entier.
 */
fun valeurLisible(valeur: Double, pourCentMille: Boolean): String =
    if (pourCentMille) String.format(Locale.FRANCE, "%.1f %%", valeur / 1000) else String.format(Locale.FRANCE, "%,d", valeur.roundToInt())

/** « Grippe : en hausse ↑ – 0,6 % des passages aux urgences (Ille-et-Vilaine, S49) – niveau élevé ». */
fun ligneCompacte(i: IndicateurEpidemie): String = buildString {
    append(i.maladie).append(" : ").append(libelleTendanceEpidemie(i.tendance))
    flecheTendance(i.tendance).takeIf { it.isNotEmpty() }?.let { append(" ").append(it) }
    append(" – ")
    if (i.pourCentMille) append(valeurLisible(i.valeur, true)).append(" des passages aux urgences (")
    else append("eaux usées (")
    append(i.zone).append(", ").append(numeroSemaine(i.semaine)).append(")")
    if (i.niveau != NiveauEpidemie.INCONNU) append(" – niveau ").append(libelleNiveau(i.niveau))
}

// --- Notifications ------------------------------------------------------------------------------

/** Seuils proposés : prévenir dès « élevé », ou seulement en « très élevé » (par défaut). */
val SEUILS_EPIDEMIES: List<NiveauEpidemie> = listOf(NiveauEpidemie.ELEVE, NiveauEpidemie.TRES_ELEVE)

private fun NiveauEpidemie.rang() = when (this) {
    NiveauEpidemie.INCONNU -> -1
    NiveauEpidemie.FAIBLE -> 0
    NiveauEpidemie.MODERE -> 1
    NiveauEpidemie.ELEVE -> 2
    NiveauEpidemie.TRES_ELEVE -> 3
}

/** Décision des notifications : celles à envoyer et le nouvel état à garder sur le téléphone. */
data class DecisionEpidemies(val notifications: List<NotificationAir>, val etat: Set<String>)

/**
 * Alerte d'une maladie suivie quand son niveau atteint [seuil] (« très élevé » par défaut, au-dessus du P90 historique).
 *
 * - Au plus une notification par maladie et par semaine épidémiologique (clé « envoye:grippe:2026-S49 »).
 * - Pas de nouvelle notification tant que le niveau ne redescend pas sous le seuil (« au-dessus:grippe » posé à
 *   l'envoi, retiré quand le niveau repasse dessous) : une épidémie qui dure n'envoie pas un message par semaine.
 * - Niveau inconnu (historique trop court) : rien, et l'état ne change pas.
 *
 * [etat] ne garde que la dernière semaine envoyée par maladie.
 */
fun notificationsEpidemies(
    d: DonneesEpidemies,
    suivies: Set<String>,
    seuil: NiveauEpidemie,
    etat: Set<String>,
): DecisionEpidemies {
    val nouvelEtat = etat.toMutableSet()
    val notifications = mutableListOf<NotificationAir>()
    d.indicateurs.filter { it.notifiable && it.id in suivies && it.niveau != NiveauEpidemie.INCONNU }.forEach { i ->
        val auDessus = "au-dessus:${i.id}"
        val envoye = "envoye:${i.id}:${i.semaine}"
        if (i.niveau.rang() < seuil.rang()) {
            nouvelEtat -= auDessus // redescendu : la prochaine montée sera signalée
            return@forEach
        }
        if (auDessus in nouvelEtat || envoye in nouvelEtat) return@forEach
        notifications += NotificationAir(
            cle = "epidemie:${i.id}:${i.semaine}",
            titre = "${i.maladie} : circulation ${libelleNiveauFeminin(i.niveau)} en ${i.zone}",
            texte = "D'après les passages aux urgences, ${libelleSemaine(i)}. Pensez aux gestes barrières. " +
                "Source : Santé publique France.",
        )
        nouvelEtat.removeAll { it.startsWith("envoye:${i.id}:") }
        nouvelEtat += envoye
        nouvelEtat += auDessus
    }
    return DecisionEpidemies(notifications, nouvelEtat)
}
