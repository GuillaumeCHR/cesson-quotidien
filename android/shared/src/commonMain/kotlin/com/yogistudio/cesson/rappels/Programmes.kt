package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.actus.DonneesAgenda
import com.yogistudio.cesson.actus.DonneesHandball
import com.yogistudio.cesson.actus.Echeance
import com.yogistudio.cesson.actus.AVANCE_RAPPEL
import com.yogistudio.cesson.actus.HEURE_RAPPEL_VEILLE
import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.actus.agenda
import com.yogistudio.cesson.actus.cleFavori
import com.yogistudio.cesson.actus.handball
import com.yogistudio.cesson.actus.rappelsMatchs
import com.yogistudio.cesson.actus.rappelsSpectacles
import com.yogistudio.cesson.actus.rappelsUneHeureAvant
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.environnement.DonneesMeteo
import com.yogistudio.cesson.environnement.DonneesVigilanceMeteo
import com.yogistudio.cesson.environnement.meteo
import com.yogistudio.cesson.environnement.resumeMatin
import com.yogistudio.cesson.environnement.vigilanceMeteo
import com.yogistudio.cesson.pratique.DonneesCollecte
import com.yogistudio.cesson.pratique.HEURE_RAPPEL
import com.yogistudio.cesson.pratique.bacsARappeler
import com.yogistudio.cesson.pratique.collecte
import com.yogistudio.cesson.pratique.texteRappel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.time.Duration
import kotlin.time.Instant

/*
 * Rappels dont le texte et l'heure sont connus d'avance. iOS ne réveille pas une app à heure fixe : on lui confie donc
 * ces notifications toutes prêtes, et on les refait à chaque passage de l'app (données ou réglages changés).
 * (Android, lui, réveille l'app à l'heure dite : voir le module app.)
 */

data class RappelProgramme(val cle: String, val quand: Instant, val titre: String, val texte: String)

private fun LocalDate.a(heure: LocalTime): Instant = atTime(heure).atZone(FuseauCesson).toInstant()

/** La veille de chaque collecte, à 17h30. */
fun programmeCollecte(d: DonneesCollecte, maintenant: Instant): List<RappelProgramme> =
    d.passages.map { it.date.minusDays(1) }.distinct().sorted().map { it to it.a(HEURE_RAPPEL) }
        .filter { (_, quand) -> quand.isAfter(maintenant) }
        .mapNotNull { (veille, quand) ->
            val bacs = bacsARappeler(d, quand).ifEmpty { return@mapNotNull null }
            val (titre, texte) = texteRappel(bacs)
            RappelProgramme("collecte|$veille", quand, titre, texte)
        }

/** Spectacles et matchs : la veille à 18h ; tous les favoris dont l'heure est connue : 1 h avant. */
fun programmeFavoris(
    favoris: Set<String>, agenda: DonneesAgenda?, handball: DonneesHandball?, echeances: List<Echeance>, maintenant: Instant,
): List<RappelProgramme> {
    fun List<RappelSpectacle>.a(quand: Instant) = map { RappelProgramme(it.cle, quand, it.titre, it.texte) }
    val veille = LocalTime.of(HEURE_RAPPEL_VEILLE, 0)
    val soirs = agenda?.evenements.orEmpty().filter { it.id in favoris }.map { it.du } +
        handball?.aVenir.orEmpty().filter { it.cleFavori() in favoris }.map { it.debut.atZone(FuseauCesson).toLocalDate() }
    return soirs.distinct().map { it.minusDays(1).a(veille) }.filter { it.isAfter(maintenant) }.flatMap { quand ->
        val ici = quand.atZone(FuseauCesson)
        // Une annulation n'attend pas la veille : elle est signalée dès qu'elle est connue (verifierFavoris).
        agenda?.let { a -> rappelsSpectacles(a, favoris, ici, emptySet()).filter { "|veille|" in it.cle }.a(quand) }.orEmpty() +
            handball?.let { h -> rappelsMatchs(h, favoris, ici, emptySet()).a(quand) }.orEmpty()
    } + echeances.map { it to it.debut.minus(AVANCE_RAPPEL) }.filter { (_, quand) -> quand.isAfter(maintenant) }
        .flatMap { (e, quand) -> rappelsUneHeureAvant(listOf(e), quand, emptySet()).a(quand) }
}

/** Au-delà, la prévision est trop ancienne pour annoncer la journée. */
private val AGE_MAX: Duration = Duration.ofHours(36)

/** Passé cet âge, la notification dit de quand date la prévision. */
private val AGE_SIGNALE: Duration = Duration.ofHours(12)

/**
 * Météo des prochains matins, à [minutes] après minuit, avec la prévision du moment. L'app est réveillée avant l'aube
 * pour la refaire avec une prévision fraîche ; si iOS ne l'a pas laissée faire, le texte dit de quand elle date.
 */
fun programmeMeteoMatin(d: DonneesMeteo, vigilance: DonneesVigilanceMeteo?, minutes: Int, maintenant: Instant): List<RappelProgramme> {
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val prevision = d.heures.firstOrNull()?.horodatage ?: return emptyList()
    return (0..2).map { aujourdhui.plusDays(it) }.mapNotNull { jour ->
        val quand = jour.a(LocalTime.of(minutes / 60, minutes % 60))
        if (!quand.isAfter(maintenant)) return@mapNotNull null
        val r = resumeMatin(d, vigilance, quand, AGE_MAX) ?: return@mapNotNull null
        val age = Duration.between(prevision, quand)
        val mention = if (age > AGE_SIGNALE) prevision.atZone(FuseauCesson).let { " (Prévision du ${it.dayOfMonth}/${it.monthValue} à ${it.hour}h.)" } else ""
        RappelProgramme("meteo|$jour", quand, r.titre, r.texte + mention)
    }
}

/** Tous les rappels à confier au système, du plus proche au plus lointain, selon les réglages. */
suspend fun rappelsAProgrammer(app: ServicesCesson, maintenant: Instant): List<RappelProgramme> {
    suspend fun <T> donnees(f: Flow<EtatModule<T>>): T? = (f.first() as? EtatModule.Disponible)?.fichier?.donnees
    val p = app.preferences
    val d = app.depot
    return buildList {
        if (p.rappelCollecteActif.first()) donnees(d.collecte())?.let { addAll(programmeCollecte(it, maintenant)) }
        if (p.meteoMatinActive.first()) donnees(d.meteo())?.let {
            addAll(programmeMeteoMatin(it, donnees(d.vigilanceMeteo()), p.heureMeteoMatin.first(), maintenant))
        }
        val favoris = p.spectaclesFavoris.first()
        if (favoris.isNotEmpty() && p.rappelsFavorisActifs.first()) {
            addAll(programmeFavoris(favoris, donnees(d.agenda()), donnees(d.handball()), echeancesDesFavoris(app, favoris), maintenant))
        }
    }.sortedBy { it.quand }
}
