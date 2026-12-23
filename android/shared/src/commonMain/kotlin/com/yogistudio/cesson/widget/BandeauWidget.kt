package com.yogistudio.cesson.widget

import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.eau.DonneesVigicrues
import com.yogistudio.cesson.eau.Vigilance
import com.yogistudio.cesson.eau.estUneAlerte
import com.yogistudio.cesson.environnement.CouleurVigilance
import com.yogistudio.cesson.environnement.DonneesEpidemies
import com.yogistudio.cesson.environnement.DonneesEpisodes
import com.yogistudio.cesson.environnement.DonneesMeteo
import com.yogistudio.cesson.environnement.DonneesPollens
import com.yogistudio.cesson.environnement.DonneesQualiteAir
import com.yogistudio.cesson.environnement.DonneesVigilanceMeteo
import com.yogistudio.cesson.environnement.EtatEpisode
import com.yogistudio.cesson.environnement.NiveauEpidemie
import com.yogistudio.cesson.environnement.aSignaler
import com.yogistudio.cesson.environnement.aVenir
import com.yogistudio.cesson.environnement.couleurAtmo
import com.yogistudio.cesson.environnement.date
import com.yogistudio.cesson.environnement.ephemeride
import com.yogistudio.cesson.environnement.libelleAtmo
import com.yogistudio.cesson.environnement.libelleNiveau
import com.yogistudio.cesson.environnement.libellePollen
import com.yogistudio.cesson.environnement.nom
import com.yogistudio.cesson.environnement.notificationsEpidemies
import com.yogistudio.cesson.environnement.polluantsVises
import com.yogistudio.cesson.environnement.texteClairSurAtmo
import com.yogistudio.cesson.pratique.FluxCollecte
import com.yogistudio.cesson.transport.AlerteTrain
import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import com.yogistudio.cesson.core.texte.deuxChiffres
import kotlin.math.roundToInt

/*
 * Contenu du widget sur une ligne (4 × 1) : météo du jour, alertes, lever et coucher du soleil. Comme les
 * notifications, les alertes sont décidées sur le téléphone, avec les mêmes fonctions et les mêmes seuils ; mais
 * elles restent affichées tant qu'elles valent, au lieu de n'être envoyées qu'une fois.
 */

/** Pictogramme d'une tuile (ic_alerte_* : res/drawable sur Android, Pictos.xcassets sur iOS). */
enum class Picto { VENT, PLUIE, ORAGES, CRUES, NEIGE, CANICULE, FROID, AVALANCHES, VAGUES, POLLUTION, POLLENS, MALADIE, COLLECTE, TRAIN, FAVORI, BUS, METRO }

/**
 * Une alerte, ou une information du grand format : un pictogramme sur un fond de couleur, et deux lignes courtes. La couleur n'est jamais seule : le
 * niveau est écrit dans [detail]. [rang] : le plus petit passe en premier (voir les rangs plus bas).
 */
data class TuileWidget(val picto: Picto, val titre: String, val detail: String, val fond: Long, val glypheClair: Boolean, val rang: Int = 100)

/** [vent] : vitesse moyenne du vent en km/h (pas les rafales), null si le relevé est trop ancien. */
data class MeteoWidget(
    val temperature: Int, val min: Int, val max: Int, val libelle: String, val code: Int, val jour: Boolean, val vent: Int? = null,
)

/**
 * [source] : mention exigée par la licence de Météo-France (source et heure du bulletin) quand une de ses vigilances est
 * affichée. Écrite en petit au bas des deux formats.
 */
data class BandeauWidget(
    val meteo: MeteoWidget?, val alertes: List<TuileWidget>, val lever: String?, val coucher: String?, val source: String? = null,
)

/*
 * Priorité (demande du 19/12/2026) : ce qui relève de l'onglet Aujourd'hui d'abord (vigilances, trains favoris,
 * pollution, qualité de l'air : rangs 0 à 49), puis Sortir (favoris : 50 à 59), puis le reste (collecte, pollens,
 * maladies virales : 60 et plus). Dans un groupe, le plus grave ou le plus pressé passe devant.
 */

/** Alertes montrées au plus sur une ligne ; au-delà, le widget invite à ouvrir l'app. */
const val ALERTES_VISIBLES = 2

/** « +2 dans l'app », ou null si tout est affiché. */
fun invitation(total: Int, visibles: Int): String? = (total - visibles).takeIf { it > 0 }?.let { "+$it dans l'app" }

private const val JAUNE = 0xFFF2C94C
private const val ORANGE = 0xFFF2994A
private const val ROUGE = 0xFFC93636
const val VERT_BOCAGE = 0xFF2F6B4F
const val BLEU_VILAINE = 0xFF1F5F8B

private fun majuscule(s: String) = s.replaceFirstChar { it.uppercase() }

/** « Vigilance orange » aujourd'hui, « Orange demain » la veille : la place est comptée. */
private fun niveauEtJour(niveau: String, jour: LocalDate, aujourdhui: LocalDate, prefixe: String = "") =
    if (jour == aujourdhui) majuscule("$prefixe$niveau") else majuscule("$niveau demain")

/** La météo du jour, à l'heure qu'il est (les données peuvent dater de quelques heures) ; null si elles sont d'un autre jour. */
fun meteoWidget(d: DonneesMeteo, maintenant: Instant): MeteoWidget? {
    val jour = d.jours.firstOrNull { it.date == maintenant.atZone(FuseauCesson).toLocalDate() } ?: return null
    val heure = d.heures.lastOrNull { !it.horodatage.isAfter(maintenant) && it.horodatage.isAfter(maintenant.minusSeconds(3600)) }
    val a = d.actuelle
    val recente = a.horodatage.isAfter(maintenant.minusSeconds(3600))
    val temperature = if (heure != null && !recente) heure.temperature else a.temperature
    return MeteoWidget(
        temperature = temperature.roundToInt(),
        // La température du moment peut dépasser un peu la prévision : l'écart affiché l'englobe.
        min = minOf(jour.min, temperature).roundToInt(), max = maxOf(jour.max, temperature).roundToInt(),
        libelle = if (heure != null && !recente) heure.libelle else a.libelle,
        code = if (heure != null && !recente) heure.code else a.code,
        jour = if (heure != null && !recente) heure.jour else a.jour,
        // Les prévisions par heure ne donnent que les rafales : le vent vient du dernier relevé (un par heure).
        vent = a.ventKmh.roundToInt().takeIf { a.horodatage.isAfter(maintenant.minusSeconds(3 * 3600)) },
    )
}

/** Icône météo en couleurs (ic_meteo_* sur Android, meteo_* sur iOS). */
enum class IconeMeteo { SOLEIL, LUNE, SOLEIL_NUAGE, LUNE_NUAGE, NUAGE, BROUILLARD, BRUINE, PLUIE, NEIGE, ORAGE }

/** Selon le code météo WMO : les mêmes familles que la carte Météo. */
fun iconeMeteo(code: Int, jour: Boolean): IconeMeteo = when (code) {
    0, 1 -> if (jour) IconeMeteo.SOLEIL else IconeMeteo.LUNE
    2 -> if (jour) IconeMeteo.SOLEIL_NUAGE else IconeMeteo.LUNE_NUAGE
    45, 48 -> IconeMeteo.BROUILLARD
    51, 53, 55, 56, 57 -> IconeMeteo.BRUINE
    61, 63, 65, 66, 67, 80, 81, 82 -> IconeMeteo.PLUIE
    71, 73, 75, 77, 85, 86 -> IconeMeteo.NEIGE
    95, 96, 99 -> IconeMeteo.ORAGE
    else -> IconeMeteo.NUAGE
}

private fun pictoVigilance(id: String): Picto = when (id) {
    "1" -> Picto.VENT
    "2" -> Picto.PLUIE
    "3" -> Picto.ORAGES
    "4" -> Picto.CRUES
    "5" -> Picto.NEIGE
    "6" -> Picto.CANICULE
    "7" -> Picto.FROID
    "8" -> Picto.AVALANCHES
    else -> Picto.VAGUES
}

/** Une alerte par phénomène, au plus tôt (aujourd'hui avant demain) et au plus fort. */
fun alertesVigilance(d: DonneesVigilanceMeteo, maintenant: Instant, seuil: CouleurVigilance): List<TuileWidget> {
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    return d.aSignaler(maintenant).flatMap { j -> j.aSignaler().filter { it.couleur >= seuil }.map { j.date() to it } }
        .groupBy { it.second.id }.values
        .map { memes -> memes.sortedWith(compareByDescending<Pair<LocalDate, com.yogistudio.cesson.environnement.PhenomeneVigilance>> { it.second.couleur }.thenBy { it.first }).first() }
        .map { (jour, p) ->
            TuileWidget(
                pictoVigilance(p.id), majuscule(p.nom), niveauEtJour(p.couleur.nom(), jour, aujourdhui, "vigilance "),
                fond = when (p.couleur) { CouleurVigilance.ROUGE -> ROUGE; CouleurVigilance.ORANGE -> ORANGE; else -> JAUNE },
                glypheClair = p.couleur == CouleurVigilance.ROUGE,
                rang = when (p.couleur) { CouleurVigilance.ROUGE -> 0; CouleurVigilance.ORANGE -> 10; else -> 30 } + if (jour == aujourdhui) 0 else 1,
            )
        }
}

fun alerteCrues(d: DonneesVigicrues): TuileWidget? {
    if (!d.vigilance.estUneAlerte) return null
    val rouge = d.vigilance == Vigilance.ROUGE
    val orange = d.vigilance == Vigilance.ORANGE
    return TuileWidget(Picto.CRUES, "Crues", "Vigilance ${if (rouge) "rouge" else if (orange) "orange" else "jaune"}",
        fond = if (rouge) ROUGE else if (orange) ORANGE else JAUNE, glypheClair = rouge, rang = if (rouge) 0 else if (orange) 10 else 30)
}

fun alerteEpisode(d: DonneesEpisodes, aujourdhui: LocalDate): TuileWidget? {
    val j = d.aVenir(aujourdhui).firstOrNull() ?: return null
    val alerte = j.etat == EtatEpisode.ALERTE || j.etat == EtatEpisode.ALERTE_PERSISTANCE
    val niveau = when {
        alerte -> "alerte"
        j.etat == EtatEpisode.INFORMATION -> "information"
        else -> "à vérifier"
    }
    // « Alerte PM10 » aujourd'hui, « Alerte demain » la veille.
    val detail = if (j.date == aujourdhui) majuscule("$niveau ${j.polluantsVises()}".trim()) else niveauEtJour(niveau, j.date, aujourdhui)
    return TuileWidget(Picto.POLLUTION, "Pollution", detail,
        fond = if (alerte) ROUGE else ORANGE, glypheClair = alerte, rang = 20)
}

fun alerteAir(d: DonneesQualiteAir, aujourdhui: LocalDate, seuil: Int): TuileWidget? =
    d.jours.filter { it.date == aujourdhui || it.date == aujourdhui.plusDays(1) }.filter { it.code in seuil..6 }.minByOrNull { it.date }?.let { j ->
        TuileWidget(Picto.VENT, "Qualité de l'air", niveauEtJour(libelleAtmo(j.code).lowercase(), j.date, aujourdhui),
            fond = couleurAtmo(j.code), glypheClair = texteClairSurAtmo(j.code) && j.code > 4, rang = 40)
    }

fun alertePollens(d: DonneesPollens, aujourdhui: LocalDate, seuil: Int): TuileWidget? =
    d.jours.filter { it.date == aujourdhui || it.date == aujourdhui.plusDays(1) }.filter { it.code in seuil..6 || it.alerte }.minByOrNull { it.date }?.let { j ->
        TuileWidget(Picto.POLLENS, "Pollens", niveauEtJour(if (j.alerte) "alerte" else libellePollen(j.code).lowercase(), j.date, aujourdhui),
            fond = if (j.code >= 5 || j.alerte) ORANGE else JAUNE, glypheClair = false, rang = 70)
    }

/** Les maladies suivies dont le niveau atteint le seuil : la décision des notifications, sans mémoire des envois. */
fun alertesMaladies(d: DonneesEpidemies, suivies: Set<String>, seuil: NiveauEpidemie): List<TuileWidget> {
    val cles = notificationsEpidemies(d, suivies, seuil, emptySet()).notifications.map { it.cle }.toSet()
    return d.indicateurs.filter { "epidemie:${it.id}:${it.semaine}" in cles }.map { i ->
        val tresEleve = i.niveau == NiveauEpidemie.TRES_ELEVE
        TuileWidget(Picto.MALADIE, i.maladie, "Niveau ${libelleNiveau(i.niveau).lowercase()}",
            fond = if (tresEleve) ORANGE else JAUNE, glypheClair = false, rang = 80)
    }
}

/** [bacs] : ceux de bacsARappeler(), donc seulement la veille au soir. */
fun alerteCollecte(bacs: List<FluxCollecte>): TuileWidget? = bacs.takeIf { it.isNotEmpty() }?.let {
    TuileWidget(Picto.COLLECTE, majuscule("bac ${it.joinToString(" et ") { b -> b.bac }}"), "À sortir ce soir", VERT_BOCAGE, glypheClair = true, rang = 60)
}

/** « Train de 7h08 » · « Supprimé » ou « +10 min », à partir du titre de la notification. */
fun alerteTrain(a: AlerteTrain): TuileWidget {
    val supprime = a.titre.endsWith(" supprimé")
    return TuileWidget(Picto.TRAIN, a.titre.removeSuffix(" supprimé").substringBefore(" : "),
        if (supprime) "Supprimé" else a.titre.substringAfter(" : ", "Changement"), BLEU_VILAINE, glypheClair = true, rang = 15)
}

/** « À 20h00 : Titre », « Demain 20h30 : Titre » (rappels) ou « Titre : annulé » (changement annoncé par la Ville). */
fun alerteFavori(r: RappelSpectacle): TuileWidget {
    val rappel = "|1h|" in r.cle || "|veille|" in r.cle
    val (titre, detail) = if (rappel) r.titre.substringAfter(" : ") to r.titre.substringBefore(" : ")
        else r.titre.substringBeforeLast(" : ") to r.titre.substringAfterLast(" : ")
    return TuileWidget(Picto.FAVORI, titre, majuscule(detail), VERT_BOCAGE, glypheClair = true, rang = if ("|1h|" in r.cle) 50 else 55)
}

private fun heure(i: Instant) = i.atZone(FuseauCesson).let { "${it.hour}h${deuxChiffres(it.minute)}" }

/** Les alertes par importance ; le soleil est calculé sur le téléphone, comme la carte Éphéméride. */
fun bandeau(maintenant: Instant, meteo: DonneesMeteo?, alertes: List<TuileWidget>, source: String? = null): BandeauWidget {
    val soleil = ephemeride(maintenant.atZone(FuseauCesson).toLocalDate()).soleil
    return BandeauWidget(meteo?.let { meteoWidget(it, maintenant) }, alertes.sortedBy { it.rang }, soleil.lever?.let(::heure), soleil.coucher?.let(::heure), source)
}
