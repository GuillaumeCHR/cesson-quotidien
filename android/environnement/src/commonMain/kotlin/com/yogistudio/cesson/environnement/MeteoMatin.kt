package com.yogistudio.cesson.environnement

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlin.math.roundToInt

/**
 * Notification « Météo du matin » : de quoi choisir sa tenue avant de sortir. Températures du matin et de
 * l'après-midi, pluie heure par heure, vent fort, une ligne « À prévoir » et la vigilance Météo-France du jour.
 * Calculée sur le téléphone à partir des modules météo et vigilance, sans serveur.
 */
data class ResumeMatin(val titre: String, val texte: String)

private val Paris: TimeZone = FuseauParis

/** Une heure compte comme pluvieuse à partir de ce cumul (la bruine la plus faible reste en dessous). */
const val SEUIL_PLUIE_MM = 0.2

/** Au-delà, le vent est mentionné (rafales). */
const val SEUIL_VENT_MATIN_KMH = 40.0

/** Fin de la journée prise en compte : la soirée après 21 h ne change pas la tenue du matin. */
private const val HEURE_FIN = 21

/** Au-delà de cet âge, la prévision n'est plus celle du jour : pas de notification plutôt qu'une prévision fausse. */
private val AGE_MAX_PREVISION: Duration = Duration.ofHours(6)

/** Sous cette température du matin (réelle, pas ressentie), bonnet et gants avec le manteau. */
const val SEUIL_BONNET = 7.0

/** À partir de ce maximum, conseils de fortes chaleurs, même sans vigilance canicule. */
const val SEUIL_CANICULE = 30.0

/** Identifiants des phénomènes de vigilance Météo-France. */
private const val PHENOMENE_VENT = "1"
private const val PHENOMENE_CANICULE = "6"
private const val PHENOMENE_GRAND_FROID = "7"

/** Vagues-submersion : la côte (Saint-Malo, Cancale), pas Cesson. Le collecteur l'écarte déjà, par sécurité. */
private const val PHENOMENE_VAGUES_SUBMERSION = "9"

/**
 * En orange ou rouge, le conseil Météo-France le plus utile pour sortir de chez soi (pages « Conséquences et
 * conseils » de vigilance.meteofrance.fr). En jaune, Météo-France ne donne pas de conseil : les nôtres suffisent.
 * Canicule : la phrase « Fortes chaleurs » les reprend déjà.
 */
private val CONSEILS_ORANGE = mapOf(
    PHENOMENE_VENT to "limitez vos déplacements, attention aux chutes d'arbres",
    "2" to "ne vous engagez pas sur une route inondée",
    "3" to "abritez-vous dans un bâtiment, loin des arbres",
    "5" to "limitez vos déplacements",
    PHENOMENE_GRAND_FROID to "habillez-vous en plusieurs couches",
)

private val CODES_NEIGE = setOf(71, 73, 75, 77, 85, 86)
private val CODES_ORAGE = setOf(95, 96, 99)

/** Rafales arrondies à 5 km/h : la prévision n'est pas plus précise. */
private fun kmh(v: Double) = "${(v / 5).roundToInt() * 5} km/h"

/**
 * Résumé du jour, ou null si la prévision du jour manque (téléphone resté hors connexion) : mieux vaut pas de
 * notification qu'une prévision de la veille.
 */
fun resumeMatin(
    meteo: DonneesMeteo, vigilance: DonneesVigilanceMeteo?, maintenant: Instant, ageMax: Duration = AGE_MAX_PREVISION,
): ResumeMatin? {
    val aujourdhui = maintenant.atZone(Paris).toLocalDate()
    val heures = meteo.heures.filter {
        val z = it.horodatage.atZone(Paris)
        z.toLocalDate() == aujourdhui && z.hour <= HEURE_FIN && !it.horodatage.isBefore(maintenant.minus(Duration.ofHours(1)))
    }
    val premiere = meteo.heures.firstOrNull() ?: return null
    if (heures.isEmpty() || Duration.between(premiere.horodatage, maintenant) > ageMax) return null
    val jour = meteo.jours.firstOrNull { it.date == aujourdhui }

    // Matin : 8 h, ou la première heure disponible si la notification part plus tard.
    val matin = heures.firstOrNull { it.horodatage.atZone(Paris).hour >= 8 } ?: heures.first()
    val apresMidi = heures.filter { it.horodatage.atZone(Paris).hour in 12..18 }
    val max = (apresMidi.ifEmpty { heures }).maxOf { it.temperature }
    val ressentiMatin = matin.ressentie ?: matin.temperature

    // Pluie : plages d'heures consécutives au-dessus du seuil.
    val pluvieuses = heures.filter { it.precipitationMm >= SEUIL_PLUIE_MM }
    val plages = plagesHoraires(pluvieuses.map { it.horodatage.atZone(Paris).hour })
    val cumul = pluvieuses.sumOf { it.precipitationMm }
    val neige = pluvieuses.any { it.code in CODES_NEIGE }
    val orage = heures.any { it.code in CODES_ORAGE }
    val nomPluie = if (neige) "neige" else "pluie"
    val pluie = when {
        plages.isEmpty() -> null
        pluvieuses.size >= 8 -> "$nomPluie une bonne partie de la journée"
        else -> "$nomPluie " + plages.joinToString(" et ") { (d, f) -> if (f == d + 1) "vers ${d}h" else "de ${d}h à ${f}h" }
    }

    val rafales = heures.mapNotNull { it.rafalesKmh }.maxOrNull() ?: jour?.rafalesMaxKmh ?: 0.0
    val verglas = heures.any { it.temperature <= 1.0 } && (pluvieuses.isNotEmpty() || heures.any { it.code in setOf(56, 57, 66, 67, 48) })
    val ensoleille = apresMidi.count { it.code <= 1 } >= (apresMidi.size + 1) / 2 && apresMidi.isNotEmpty()

    // Vigilance Météo-France du jour (jaune ou plus, hors crues qui ont leur bandeau).
    val vigJour = vigilance?.jours?.firstOrNull { it.date() == aujourdhui && it.fin.isAfter(maintenant) }
    val phenomenes = vigJour?.aSignaler().orEmpty().filter { it.id != PHENOMENE_VAGUES_SUBMERSION }
    val orange = phenomenes.filter { it.couleur in CouleurVigilance.ORANGE..CouleurVigilance.ROUGE }
    val conseils = orange.mapNotNull { CONSEILS_ORANGE[it.id] }.distinct()
    val canicule = max >= SEUIL_CANICULE || phenomenes.any { it.id == PHENOMENE_CANICULE }
    val grandFroid = phenomenes.any { it.id == PHENOMENE_GRAND_FROID }

    val aPrevoir = tenue(
        ressentiMatin = ressentiMatin, temperatureMatin = matin.temperature, max = max,
        pluie = pluvieuses.isNotEmpty() && !neige, neige = neige, ventFort = rafales >= SEUIL_VENT_MATIN_KMH,
        ventOrange = orange.any { it.id == PHENOMENE_VENT }, grandFroid = grandFroid, canicule = canicule, ensoleille = ensoleille,
    )

    val temperatures = "${degres(matin.temperature)} → ${degres(max)}"
    val resumeCiel = when {
        orage -> "orages"
        pluie != null -> pluie
        else -> "pas de pluie prévue"
    }
    val titre = if (phenomenes.isNotEmpty()) {
        "Vigilance ${phenomenes.couleurMax().nom()} ${phenomenes.joinToString(", ") { it.nom }} · $temperatures"
    } else {
        "Aujourd'hui $temperatures · $resumeCiel"
    }

    val texte = buildList {
        val ressenti = if (matin.ressentie != null && matin.temperature - ressentiMatin >= 2) " (ressenti ${degres(ressentiMatin)})" else ""
        add("Ce matin ${degres(matin.temperature)}$ressenti, jusqu'à ${degres(max)} l'après-midi.")
        add(when {
            pluie == null && orage -> "Risque d'orage."
            pluie == null -> "Pas de pluie prévue."
            else -> pluie.replaceFirstChar { it.uppercase() } + ", environ ${millimetres(cumul)}" + (if (orage) ", avec des orages." else ".")
        })
        if (rafales >= SEUIL_VENT_MATIN_KMH) add("Vent jusqu'à ${kmh(rafales)}.")
        if (verglas) add("Risque de verglas.")
        if (canicule) add("Fortes chaleurs : buvez souvent et restez à l'ombre aux heures les plus chaudes.")
        if (aPrevoir.isNotEmpty()) add("À prévoir : ${aPrevoir.joinToString(", ")}.")
        if (phenomenes.isNotEmpty() && vigilance != null) {
            val conseil = if (conseils.isEmpty()) "" else conseils.joinToString(", ").replaceFirstChar { it.uppercase() } + ". "
            add("Vigilance ${phenomenes.couleurMax().nom()} : ${phenomenes.joinToString(" ; ") { it.description() }}. $conseil${vigilance.mentionSource()}.")
        }
    }.joinToString(" ")
    return ResumeMatin(titre, texte)
}

/**
 * Ce qu'il faut prévoir : un seul vêtement du dessus, choisi en croisant le ressenti du matin, la pluie et le vent (jamais
 * un manteau et un coupe-vent), puis les compléments utiles. S'il pleut avec du vent, la capuche remplace le parapluie.
 *
 * | Ressenti | Sec           | Vent fort          | Pluie                | Pluie et vent fort            |
 * | < 10°    | manteau       | manteau bien fermé | manteau et parapluie | manteau imperméable à capuche |
 * | 10 à 16° | veste ou pull | coupe-vent         | veste et parapluie   | imperméable à capuche         |
 * | ≥ 16°    | rien          | coupe-vent léger   | parapluie            | imperméable léger             |
 *
 * Neige : manteau, sans parapluie. [ventOrange] (vigilance orange ou rouge) : on conseille de limiter ses déplacements,
 * donc pas de vêtement pour le vent seul, mais pas de parapluie non plus.
 */
internal fun tenue(
    ressentiMatin: Double, temperatureMatin: Double, max: Double, pluie: Boolean, neige: Boolean, ventFort: Boolean,
    ventOrange: Boolean, grandFroid: Boolean, canicule: Boolean, ensoleille: Boolean,
): List<String> {
    // Bonnet et gants quand il fait vraiment froid le matin : le ressenti seul (vent, humidité) les proposait dès 10°
    // au thermomètre.
    val bonnet = temperatureMatin < SEUIL_BONNET || grandFroid
    val froid = ressentiMatin < 10 || bonnet || neige
    val frais = !froid && ressentiMatin < 16
    val sansParapluie = ventFort || ventOrange
    val vent = ventFort && !ventOrange
    val leger = when {
        canicule -> "vêtements légers et clairs"
        max >= 25 -> "vêtements légers"
        else -> null
    }
    val impermeable = pluie && sansParapluie
    val dessus = when {
        froid -> if (impermeable) "manteau imperméable à capuche" else if (vent) "manteau bien fermé" else "manteau"
        frais -> if (impermeable) "imperméable à capuche" else if (vent) "coupe-vent" else if (pluie) "veste" else "veste ou pull"
        impermeable -> "imperméable léger"
        // Le vent seul ne gêne pas quand il fait chaud.
        vent && leger == null -> "coupe-vent léger"
        else -> null
    }
    val parapluie = pluie && !sansParapluie
    return buildList {
        when {
            // Matin frais, après-midi chaud : les deux, chacun à son moment. L'imperméable, lui, sert toute la journée.
            leger != null && (froid || frais) -> {
                add(if (impermeable) dessus!! else "$dessus le matin")
                if (bonnet) add("bonnet et gants")
                add("$leger l'après-midi")
                if (parapluie) add("parapluie")
            }
            else -> {
                leger?.let { add(it) }
                if (dessus != null && parapluie && !bonnet) add("$dessus et parapluie")
                else {
                    dessus?.let { add(it) }
                    if (bonnet) add("bonnet et gants")
                    if (parapluie) add("parapluie")
                }
            }
        }
        if (neige) add("chaussures pour la neige")
        if (canicule) add("chapeau, crème solaire, lunettes de soleil et de l'eau")
        else if (ensoleille && max >= 18) add("lunettes de soleil")
    }
}

/** Heures (0-23) en plages consécutives [début, fin[ : 14, 15, 16 → (14, 17). */
internal fun plagesHoraires(heures: List<Int>): List<Pair<Int, Int>> {
    val plages = mutableListOf<Pair<Int, Int>>()
    for (h in heures.sorted()) {
        val derniere = plages.lastOrNull()
        if (derniere != null && derniere.second == h) plages[plages.lastIndex] = derniere.first to h + 1 else plages += h to h + 1
    }
    return plages
}
