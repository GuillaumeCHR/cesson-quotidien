package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.modele.JourCalendaire
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Train pris régulièrement (« le 7h08 vers Rennes, du lundi au vendredi ») : l'app prévient s'il est supprimé ou
 * en retard, rien sinon. Reconnu chaque jour par son heure de passage à la halte et sa direction (le numéro du TER
 * peut changer d'un jour à l'autre). Tout reste sur le téléphone.
 *
 * Quand la grille SNCF change (« le 7h08 passe à 7h06 à partir du 14/12 »), le favori suit le train déplacé à
 * partir de cette date : [nouvelleHeure] et [aPartirDu] le notent d'ici là (voir [suivreGrille]).
 */
@Serializable
data class TrainFavori(
    val heure: String, // « 07:08 », heure de Paris
    val direction: String, // « rennes », « est »
    val destination: String,
    val jours: List<Int> = JOURS_OUVRES, // 1 = lundi … 7 = dimanche
    @SerialName("nouvelle_heure") val nouvelleHeure: String? = null,
    @SerialName("a_partir_du") val aPartirDu: JourCalendaire? = null,
)

/** L'heure du train ce jour-là : la nouvelle à partir du changement de grille annoncé. */
fun TrainFavori.heureLe(jour: LocalDate): String =
    if (nouvelleHeure != null && aPartirDu != null && !jour.isBefore(aPartirDu)) nouvelleHeure else heure

/** Écart maximal entre l'ancienne et la nouvelle heure pour parler du même train (comme le serveur). */
const val ECART_MAX_GRILLE_MIN = 15

val JOURS_OUVRES = listOf(1, 2, 3, 4, 5)
const val RETARD_SIGNALE_MIN = 5
/**
 * Surveillance : de 60 min avant le départ prévu jusqu'au départ effectif, toutes les 5 min. Un train en retard ou
 * supprimé reste surveillé après son heure prévue, tant que le serveur l'affiche, au plus 90 min : un retard qui
 * s'aggrave ou une suppression annoncée tard sont ainsi signalés.
 */
val DEBUT_SURVEILLANCE: Duration = Duration.ofMinutes(60)
val PAS_SURVEILLANCE: Duration = Duration.ofMinutes(5)
val SURVEILLANCE_MAX_APRES: Duration = Duration.ofMinutes(90)

private val serialiseurFavoris = ListSerializer(TrainFavori.serializer())

fun lireTrainsFavoris(json: String?): List<TrainFavori> =
    json?.let { runCatching { JsonCesson.decodeFromString(serialiseurFavoris, it) }.getOrNull() }.orEmpty()

fun ecrireTrainsFavoris(favoris: List<TrainFavori>): String = JsonCesson.encodeToString(serialiseurFavoris, favoris)

/** « 7h08 » pour « 07:08 ». */
fun heureLisible(heure: String): String = heure.split(":").let { (h, m) -> "${h.toInt()}h$m" }

fun TrainFavori.estLe(t: DepartTrain): Boolean {
    val local = t.heureTheorique.atZone(FuseauCesson)
    return t.direction == direction && "%02d:%02d".format(local.hour, local.minute) == heureLe(local.toLocalDate())
}

fun TrainFavori.depart(jour: LocalDate): ZonedDateTime = LocalTime.parse(heureLe(jour)).atDate(jour).atZone(FuseauCesson)

/**
 * Prochain départ à surveiller, à partir d'aujourd'hui (sur 8 jours) : un jour choisi, pas férié, où le train
 * circule d'après les horaires publiés (au-delà de la semaine connue, on suppose qu'il circule ; un horaire absent
 * de la semaine connue ne circule pas), et pas encore parti.
 */
fun TrainFavori.prochainDepart(maintenant: Instant, horaires: List<HoraireTrain>, estFerie: (LocalDate) -> Boolean): ZonedDateTime? {
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val finConnue = horaires.flatMap { it.dates }.maxOrNull()
    fun circule(j: LocalDate) = finConnue == null || j.isAfter(finConnue) ||
        horaires.any { it.heure == heureLe(j) && it.direction == direction && j in it.dates }
    return (0L..8L).asSequence().map { aujourdhui.plusDays(it) }
        .filter { it.dayOfWeek.value in jours && !estFerie(it) }
        .filter(::circule)
        .map { depart(it) }
        .firstOrNull { it.toInstant().isAfter(maintenant) }
}

/** Départ d'un train favori en cours de surveillance, avec le train publié par le serveur qui lui correspond. */
data class DepartSurveille(val prevu: ZonedDateTime, val fin: Instant, val publie: DepartTrain?)

/**
 * Fin de surveillance d'un départ prévu à [prevu] : la fin d'affichage du train publié (départ réel d'un train en
 * retard, départ du suivant pour un train supprimé), sinon 2 min après l'heure prévue ; jamais plus de 90 min après.
 */
fun finSurveillance(prevu: Instant, publie: DepartTrain?): Instant {
    val fin = publie?.let { finAffichage(it.visibleJusquA, it.heureReelle, it.heureTheorique) } ?: prevu.plusSeconds(120)
    return minOf(maxOf(fin, prevu.plusSeconds(120)), prevu.plus(SURVEILLANCE_MAX_APRES))
}

/** Le départ du favori à surveiller à [maintenant] (une heure avant son horaire, jusqu'au départ effectif), ou null. */
fun TrainFavori.departSurveille(
    maintenant: Instant, horaires: List<HoraireTrain>, departs: List<DepartTrain>, estFerie: (LocalDate) -> Boolean,
): DepartSurveille? {
    // Une seconde de plus : prochainDepart ne garde que les départs strictement après l'instant donné.
    val prevu = prochainDepart(maintenant.minus(SURVEILLANCE_MAX_APRES).minusSeconds(1), horaires, estFerie) ?: return null
    val jour = prevu.toLocalDate()
    val publie = departs.firstOrNull { estLe(it) && it.heureTheorique.atZone(FuseauCesson).toLocalDate() == jour }
    val fin = finSurveillance(prevu.toInstant(), publie)
    val enCours = !maintenant.isBefore(prevu.toInstant().minus(DEBUT_SURVEILLANCE)) && !maintenant.isAfter(fin)
    return if (enCours) DepartSurveille(prevu, fin, publie) else null
}

/**
 * Prochain réveil des alertes : dans 5 min si un favori est en cours de surveillance, sinon une heure avant le
 * prochain départ d'un favori ; null s'il n'y a rien à surveiller.
 */
fun prochainReveil(
    favoris: List<TrainFavori>, maintenant: Instant, horaires: List<HoraireTrain>, departs: List<DepartTrain>,
    estFerie: (LocalDate) -> Boolean,
): Instant? {
    if (favoris.any { it.departSurveille(maintenant, horaires, departs, estFerie) != null }) return maintenant.plus(PAS_SURVEILLANCE)
    val prochain = favoris.mapNotNull { it.prochainDepart(maintenant, horaires, estFerie) }.minOrNull() ?: return null
    return maxOf(prochain.toInstant().minus(DEBUT_SURVEILLANCE), maintenant)
}

/** Ce qu'il faut dire d'un train favori, ou null si tout va bien (ou si l'information n'est pas encore là). */
data class AlerteTrain(val cle: String, val titre: String, val texte: String)

fun alerteTrain(f: TrainFavori, jour: LocalDate, t: DepartTrain, deja: Set<String>): AlerteTrain? {
    val base = "$jour|${f.heureLe(jour)}|${f.direction}"
    val heure = heureLisible(f.heureLe(jour))
    return when {
        t.statut == StatutTrain.SUPPRIME -> AlerteTrain("$base|supprime", "Train de $heure supprimé",
            "Le TER de $heure vers ${t.destination} ne circule pas aujourd'hui (SNCF, temps réel).")
        t.statut == StatutTrain.RETARD && (t.retardMin ?: 0) >= RETARD_SIGNALE_MIN -> {
            val retard = t.retardMin ?: 0
            // Une nouvelle alerte seulement si le retard s'aggrave d'au moins 5 min depuis la dernière.
            val dernier = deja.filter { it.startsWith("$base|retard:") }.maxOfOrNull { it.substringAfterLast(":").toInt() }
            if (dernier != null && retard < dernier + RETARD_SIGNALE_MIN) return null
            val reel = t.heureReelle?.atZone(FuseauCesson)?.let { "${it.hour}h%02d".format(it.minute) }
            AlerteTrain("$base|retard:$retard", "Train de $heure : +$retard min",
                "Le TER de $heure vers ${t.destination} part ${reel?.let { "vers $it" } ?: "en retard"} (SNCF, temps réel).")
        }
        else -> null
    }.takeIf { it == null || it.cle !in deja }
}

/** Libellé des jours : « du lundi au vendredi », « lundi, mercredi », « tous les jours ». */
fun libelleJours(jours: List<Int>): String {
    val tries = jours.distinct().sorted()
    val nom = { j: Int -> DayOfWeek.of(j).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.FRENCH) }
    return when {
        tries.size == 7 -> "tous les jours"
        tries.isEmpty() -> "aucun jour"
        tries.size >= 3 && tries.last() - tries.first() == tries.size - 1 -> "du ${nom(tries.first())} au ${nom(tries.last())}"
        else -> tries.joinToString(", ") { nom(it) }
    }
}

/** Le favori après prise en compte de la grille SNCF, et la notification à envoyer s'il y a lieu. */
data class SuiviGrille(val favori: TrainFavori, val alerte: AlerteTrain?)

private val FORMAT_JOUR = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

private fun minutes(heure: String) = heure.split(":").let { (h, m) -> h.toInt() * 60 + m.toInt() }

/**
 * Trains favoris face aux changements de grille SNCF :
 * - un changement annoncé par le serveur (« 7h08 → 7h06 à partir du 14/12 ») est noté dans le favori, qui suit le
 *   train déplacé à cette date ; une notification le dit. Un train supprimé sans remplaçant est seulement signalé ;
 * - la date passée, la nouvelle heure devient l'heure du favori ;
 * - changement déjà passé (téléphone éteint ce jour-là) : le serveur publie ceux des 60 derniers jours ; le favori
 *   absent de la semaine publiée prend directement la nouvelle heure ;
 * - filet de sécurité, seulement avec un ancien serveur (sans historique des changements) : un favori absent de toute
 *   la semaine publiée suit le départ le plus proche de la même direction (15 min au plus). Avec le serveur actuel,
 *   c'est lui qui décide (numéro du TER, écart), le téléphone n'applique que ce qu'il publie ;
 * - sinon, un favori absent de la semaine publiée est signalé comme disparu.
 * [deja] : clés des notifications déjà envoyées.
 */
fun TrainFavori.suivreGrille(aujourdhui: LocalDate, d: DonneesTrains, deja: Set<String>): SuiviGrille {
    var f = this
    if (f.nouvelleHeure != null && f.aPartirDu != null && !aujourdhui.isBefore(f.aPartirDu)) {
        f = f.copy(heure = f.nouvelleHeure!!, nouvelleHeure = null, aPartirDu = null)
    }
    if (f.nouvelleHeure != null) return SuiviGrille(f, null)
    val ancienne = heureLisible(f.heure)
    val changement = d.changements
        .filter { it.direction == f.direction && it.avant == f.heure && it.aPartirDu.isAfter(aujourdhui) }
        .filter { c -> c.jours.isEmpty() || c.jours.any { it in f.jours } }
        .minByOrNull { it.aPartirDu }
    if (changement != null) {
        val quand = changement.aPartirDu.format(FORMAT_JOUR)
        val apres = changement.apres
        val partiel = changement.jours.isNotEmpty() && !changement.jours.containsAll(f.jours)
        val jours = if (partiel) " (le ${libelleJours(changement.jours.filter { it in f.jours })})" else ""
        if (apres == null) {
            val cle = "${changement.aPartirDu}|${f.heure}|${f.direction}|grille-supprime"
            return SuiviGrille(f, AlerteTrain(cle, "Le train de $ancienne ne circulera plus",
                "À partir du $quand$jours, la SNCF ne prévoit plus de TER à $ancienne vers ${f.destination} à Cesson. " +
                    "Choisissez un autre train dans Réglages, Mes trains.").takeIf { cle !in deja })
        }
        val suivi = f.copy(nouvelleHeure = apres, aPartirDu = changement.aPartirDu,
            destination = changement.destination.ifEmpty { f.destination })
        return SuiviGrille(suivi, AlerteTrain("${changement.aPartirDu}|${f.heure}|${f.direction}|grille",
            "Votre train de $ancienne passe à ${heureLisible(apres)}",
            "Nouvelle grille SNCF : à partir du $quand$jours, le TER vers ${suivi.destination} part de Cesson à " +
                "${heureLisible(apres)}. Vos alertes suivent ce train."))
    }
    // Le favori ne figure plus dans la semaine publiée.
    val semaine = d.horaires.filter { h -> h.direction == f.direction && h.dates.any { it.dayOfWeek.value in f.jours } }
    if (semaine.isEmpty() || semaine.any { it.heure == f.heure }) return SuiviGrille(f, null)
    // Changement passé, publié par le serveur : le plus récent qui concerne ce train et ces jours.
    val passe = d.changements
        .filter { it.direction == f.direction && it.avant == f.heure && !it.aPartirDu.isAfter(aujourdhui) }
        .filter { c -> c.jours.isEmpty() || c.jours.any { it in f.jours } }
        .maxByOrNull { it.aPartirDu }
    if (passe != null) {
        val apres = passe.apres
        if (apres == null) {
            val cle = "${passe.aPartirDu}|${f.heure}|${f.direction}|grille-supprime"
            return SuiviGrille(f, AlerteTrain(cle, "Le train de $ancienne ne circule plus",
                "Depuis le ${passe.aPartirDu.format(FORMAT_JOUR)}, la SNCF ne prévoit plus de TER à $ancienne vers " +
                    "${f.destination} à Cesson. Choisissez un autre train dans Réglages, Mes trains.").takeIf { cle !in deja })
        }
        val suivi = f.copy(heure = apres, destination = passe.destination.ifEmpty { f.destination })
        val cle = "${passe.aPartirDu}|${f.heure}|${f.direction}|grille"
        return SuiviGrille(suivi, AlerteTrain(cle, "Votre train de $ancienne passe à ${heureLisible(apres)}",
            "Nouvelle grille SNCF depuis le ${passe.aPartirDu.format(FORMAT_JOUR)} : le TER vers ${suivi.destination} " +
                "part de Cesson à ${heureLisible(apres)}. Vos alertes suivent ce train.").takeIf { cle !in deja })
    }
    // Filet de sécurité d'un ancien serveur, qui ne publiait pas les changements passés.
    val proche = if (d.historiqueChangements) null else semaine.map { it to abs(minutes(it.heure) - minutes(f.heure)) }
        .filter { it.second <= ECART_MAX_GRILLE_MIN }
        .minByOrNull { it.second }?.first
    if (proche != null) {
        val suivi = f.copy(heure = proche.heure, destination = proche.destination)
        return SuiviGrille(suivi, AlerteTrain("$aujourdhui|${f.heure}|${f.direction}|grille",
            "Votre train de $ancienne passe à ${heureLisible(proche.heure)}",
            "Nouvelle grille SNCF : le TER vers ${suivi.destination} part désormais de Cesson à " +
                "${heureLisible(proche.heure)}. Vos alertes suivent ce train."))
    }
    val suffixe = "|${f.heure}|${f.direction}|disparu"
    if (deja.any { it.endsWith(suffixe) }) return SuiviGrille(f, null)
    // Clé datée d'un mois : gardée assez longtemps pour ne pas répéter l'avis chaque jour.
    return SuiviGrille(f, AlerteTrain("${aujourdhui.plusDays(30)}$suffixe", "Le train de $ancienne ne circule plus",
        "La SNCF ne prévoit plus de TER à $ancienne vers ${f.destination} à Cesson cette semaine. " +
            "Choisissez un autre train dans Réglages, Mes trains."))
}
