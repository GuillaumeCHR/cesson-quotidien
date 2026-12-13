package com.yogistudio.cesson.environnement

import io.github.cosinekitty.astronomy.Body
import io.github.cosinekitty.astronomy.Direction
import io.github.cosinekitty.astronomy.Observer
import io.github.cosinekitty.astronomy.Time
import io.github.cosinekitty.astronomy.illumination
import io.github.cosinekitty.astronomy.moonPhase
import io.github.cosinekitty.astronomy.nextMoonQuarter
import io.github.cosinekitty.astronomy.searchMoonQuarter
import io.github.cosinekitty.astronomy.searchRiseSet
import io.github.cosinekitty.astronomy.seasons
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

// Éphéméride de Cesson : tout est calculé sur le téléphone (Astronomy Engine, MIT), sans réseau ni donnée envoyée.

/** Mairie de Cesson-Sévigné, comme la météo du serveur. */
private val CESSON = Observer(48.1213, -1.6036, 30.0)

/** Fête d'un jour du calendrier usuel : prénoms fêtés et, certains jours, l'événement (« Toussaint »). */
data class Fete(val prenoms: List<String>, val evenement: String?)

enum class PhaseLune(val nom: String) {
    NOUVELLE("Nouvelle lune"), PREMIER_CROISSANT("Premier croissant"), PREMIER_QUARTIER("Premier quartier"),
    GIBBEUSE_CROISSANTE("Lune gibbeuse croissante"), PLEINE("Pleine lune"), GIBBEUSE_DECROISSANTE("Lune gibbeuse décroissante"),
    DERNIER_QUARTIER("Dernier quartier"), DERNIER_CROISSANT("Dernier croissant");

    companion object {
        /** Quartier d'Astronomy Engine (0 = nouvelle lune… 3 = dernier quartier). */
        fun duQuartier(q: Int) = listOf(NOUVELLE, PREMIER_QUARTIER, PLEINE, DERNIER_QUARTIER)[q]
    }
}

data class Soleil(val lever: Instant?, val coucher: Instant?, val duree: Duration?, val ecartVeille: Duration?)

data class Lune(
    val phase: PhaseLune,
    /** Part éclairée du disque, de 0 à 100. */
    val eclairee: Int,
    val lever: Instant?,
    val coucher: Instant?,
    /** Prochaine phase principale après aujourd'hui (nouvelle, premier quartier, pleine, dernier quartier). */
    val prochaine: PhaseLune,
    val prochaineLe: Instant,
)

data class Saison(val nom: String, val le: Instant)

data class Ephemeride(
    val jour: LocalDate,
    val fete: Fete,
    /** Fêtes mobiles et changement d'heure du jour (« Pâques », « Fête des mères »). */
    val evenements: List<String>,
    val soleil: Soleil,
    val lune: Lune,
    /** Équinoxe ou solstice du jour, s'il tombe aujourd'hui. */
    val saisonDuJour: Saison?,
    val prochaineSaison: Saison,
    /** Changement d'heure dans les 7 prochains jours : instant et décalage en heures (+1 au printemps, −1 à l'automne). */
    val changementHeure: Pair<Instant, Int>?,
)

private fun Instant.temps() = Time.fromMillisecondsSince1970(toEpochMilli())
private fun Time.instant(): Instant = Instant.ofEpochMilli(toMillisecondsSince1970())

fun feteDu(jour: LocalDate): Fete = FETES_DU_JOUR[LocalDate.of(2024, jour.month, jour.dayOfMonth).dayOfYear - 1]

/** Dimanche de Pâques (calendrier grégorien, algorithme de Meeus/Jones/Butcher). */
fun paques(annee: Int): LocalDate {
    val a = annee % 19
    val b = annee / 100
    val c = annee % 100
    val d = b / 4
    val e = b % 4
    val f = (b + 8) / 25
    val g = (b - f + 1) / 3
    val h = (19 * a + b - d - g + 15) % 30
    val i = c / 4
    val k = c % 4
    val l = (32 + 2 * e + 2 * i - h - k) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val mois = (h + l - 7 * m + 114) / 31
    val jour = (h + l - 7 * m + 114) % 31 + 1
    return LocalDate.of(annee, mois, jour)
}

/** Fêtes dont la date change chaque année. */
fun fetesMobiles(jour: LocalDate): List<String> {
    val p = paques(jour.year)
    val pentecote = p.plusDays(49)
    val dernierDimancheMai = LocalDate.of(jour.year, 5, 31).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
    // Fête des mères : dernier dimanche de mai, reportée au premier dimanche de juin si c'est la Pentecôte.
    val meres = if (dernierDimancheMai == pentecote) dernierDimancheMai.plusWeeks(1) else dernierDimancheMai
    val peres = LocalDate.of(jour.year, 6, 1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.SUNDAY))
    return listOf(
        p.minusDays(47) to "Mardi gras",
        p.minusDays(46) to "Mercredi des Cendres",
        p to "Pâques",
        p.plusDays(1) to "Lundi de Pâques",
        p.plusDays(39) to "Ascension",
        pentecote to "Pentecôte",
        pentecote.plusDays(1) to "Lundi de Pentecôte",
        meres to "Fête des mères",
        peres to "Fête des pères",
    ).filter { it.first == jour }.map { it.second }
}

private fun soleil(debut: Instant, fin: Instant): Pair<Instant?, Instant?> {
    val lever = searchRiseSet(Body.Sun, CESSON, Direction.Rise, debut.temps(), 1.0)?.instant()?.takeIf { it < fin }
    val coucher = searchRiseSet(Body.Sun, CESSON, Direction.Set, debut.temps(), 1.0)?.instant()?.takeIf { it < fin }
    return lever to coucher
}

fun ephemeride(jour: LocalDate, zone: ZoneId = ZoneId.of("Europe/Paris")): Ephemeride {
    val debut = jour.atStartOfDay(zone).toInstant()
    val fin = jour.plusDays(1).atStartOfDay(zone).toInstant()
    val midi = jour.atTime(12, 0).atZone(zone).toInstant()

    val (lever, coucher) = soleil(debut, fin)
    val (leverVeille, coucherVeille) = soleil(jour.minusDays(1).atStartOfDay(zone).toInstant(), debut)
    val duree = if (lever != null && coucher != null) Duration.between(lever, coucher) else null
    val dureeVeille = if (leverVeille != null && coucherVeille != null) Duration.between(leverVeille, coucherVeille) else null
    val ecart = if (duree != null && dureeVeille != null) duree.minus(dureeVeille) else null

    // Phase : un quartier qui tombe aujourd'hui donne son nom au jour ; sinon, l'angle à midi.
    var quartier = searchMoonQuarter(debut.temps())
    val duJour = quartier.takeIf { it.time.instant() < fin }
    while (quartier.time.instant() < fin) quartier = nextMoonQuarter(quartier)
    val angle = moonPhase(midi.temps())
    val phase = duJour?.let { PhaseLune.duQuartier(it.quarter) } ?: when {
        angle < 90 -> PhaseLune.PREMIER_CROISSANT
        angle < 180 -> PhaseLune.GIBBEUSE_CROISSANTE
        angle < 270 -> PhaseLune.GIBBEUSE_DECROISSANTE
        else -> PhaseLune.DERNIER_CROISSANT
    }
    val lune = Lune(
        phase = phase,
        eclairee = (illumination(Body.Moon, midi.temps()).phaseFraction * 100).roundToInt(),
        lever = searchRiseSet(Body.Moon, CESSON, Direction.Rise, debut.temps(), 1.0)?.instant()?.takeIf { it < fin },
        coucher = searchRiseSet(Body.Moon, CESSON, Direction.Set, debut.temps(), 1.0)?.instant()?.takeIf { it < fin },
        prochaine = PhaseLune.duQuartier(quartier.quarter),
        prochaineLe = quartier.time.instant(),
    )

    val saisons = (jour.year..jour.year + 1).flatMap { a ->
        val s = seasons(a)
        listOf(
            Saison("Équinoxe de printemps", s.marchEquinox.instant()),
            Saison("Solstice d'été", s.juneSolstice.instant()),
            Saison("Équinoxe d'automne", s.septemberEquinox.instant()),
            Saison("Solstice d'hiver", s.decemberSolstice.instant()),
        )
    }
    val transition = zone.rules.nextTransition(debut)
        ?.takeIf { it.instant < jour.plusDays(8).atStartOfDay(zone).toInstant() }

    return Ephemeride(
        jour = jour,
        fete = feteDu(jour),
        evenements = fetesMobiles(jour),
        soleil = Soleil(lever, coucher, duree, ecart),
        lune = lune,
        saisonDuJour = saisons.firstOrNull { it.le >= debut && it.le < fin },
        prochaineSaison = saisons.first { it.le >= fin },
        changementHeure = transition?.let { it.instant to (it.offsetAfter.totalSeconds - it.offsetBefore.totalSeconds) / 3600 },
    )
}

/** « Bonne fête aux Gérald », « Bonne fête aux Philippe et aux Jacques ». */
fun souhait(prenoms: List<String>): String? = when (prenoms.size) {
    0 -> null
    else -> "Bonne fête aux " + prenoms.dropLast(1).joinToString(", aux ").let { if (it.isEmpty()) "" else "$it et aux " } + prenoms.last()
}

/** « 8 h 21 », « 15 h 02 » : une durée du jour. */
// Pas de Duration.toMinutesPart() : absente avant Android 12 (API 31), elle plantait l'accueil sur Android 10 et 11.
fun formaterDuree(d: Duration): String = "${d.toHours()} h ${"%02d".format(d.toMinutes() % 60)}"

/** « +2 min », « −1 min », « stable » par rapport à la veille (arrondi à la minute). */
fun formaterEcart(d: Duration): String {
    val min = (d.seconds / 60.0).roundToInt()
    return when {
        min > 0 -> "+$min min"
        min < 0 -> "−${-min} min"
        else -> "stable"
    }
}
