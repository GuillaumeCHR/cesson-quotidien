package com.yogistudio.cesson.familles

import kotlinx.coroutines.flow.StateFlow
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JourCalendaire
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime

/** Miroir de DonneesFamilles (backend/cesson/collecteurs/familles.py). */
@Serializable
data class DonneesFamilles(
    val actualites: List<ActuFamille> = emptyList(),
    val menus: List<MenuDuJour> = emptyList(),
    val restaurants: String? = null,
    val menu_pdf: String? = null,
)

@Serializable
data class ActuFamille(
    val id: String,
    val titre: String,
    val resume: String? = null,
    val categories: List<String> = emptyList(),
    val lien: String,
    /** Début de diffusion ; null pour les pages permanentes du portail, affichées sans date. */
    val publie_le: JourCalendaire? = null,
    val du: JourCalendaire? = null,
    val au: JourCalendaire? = null,
)

@Serializable
data class MenuDuJour(
    val jour: JourCalendaire,
    val hors_doeuvre: List<String> = emptyList(),
    val plat: List<String> = emptyList(),
    val laitier: List<String> = emptyList(),
    val dessert: List<String> = emptyList(),
    val gouter: List<String> = emptyList(),
    val note: String? = null,
) {
    /** Rubriques non vides, dans l'ordre du repas. */
    fun rubriques(): List<Pair<String, List<String>>> = listOf(
        "Entrée" to hors_doeuvre, "Plat" to plat, "Laitage" to laitier, "Dessert" to dessert, "Goûter" to gouter,
    ).filter { it.second.isNotEmpty() }
}

const val MODULE_FAMILLES = "familles"

fun DepotModules.familles(): StateFlow<EtatModule<DonneesFamilles>> = suivre(MODULE_FAMILLES, DonneesFamilles.serializer())

/** Après le déjeuner, on montre le menu du prochain jour d'école. */
val FIN_DU_DEJEUNER: LocalTime = LocalTime.of(14, 0)

/** Jours affichés : la semaine scolaire à venir (5 jours de menu au plus), à partir d'aujourd'hui. */
fun joursDeMenu(d: DonneesFamilles, aujourdhui: LocalDate): List<MenuDuJour> =
    d.menus.filter { !it.jour.isBefore(aujourdhui) }.take(5)

/** Le jour ouvert par défaut : aujourd'hui jusqu'à 14h, sinon le suivant. */
fun jourParDefaut(jours: List<MenuDuJour>, aujourdhui: LocalDate, heure: LocalTime): Int {
    val i = jours.indexOfFirst { it.jour == aujourdhui && heure.isBefore(FIN_DU_DEJEUNER) }
    if (i >= 0) return i
    return jours.indexOfFirst { it.jour.isAfter(aujourdhui) }.coerceAtLeast(0)
}

/**
 * Ce que montre la carte des menus, vacances scolaires comprises :
 * - [jours] : les puces, sans les jours d'avant une coupure (on ne colle pas « vendredi 18 » et « lundi 4 ») ;
 * - [centre] : ceux de ces jours qui tombent pendant des vacances, servis par le centre de loisirs ;
 * - [enCours] : les vacances (ou le pont) d'aujourd'hui, avec [centreEnCours] si le PDF y donne des menus ;
 * - [ensuite] : des vacances qui commencent juste après les jours affichés, pour l'annoncer sous le menu.
 * Un jour du PDF avec un vrai menu pendant les vacances est celui du centre de loisirs ; une simple mention (férié,
 * « vacances ») est écartée.
 */
data class VueMenus(
    val jours: List<MenuDuJour>,
    val enCours: Periode?,
    val centreEnCours: CentreDeLoisirs?,
    val ensuite: Periode?,
    val centreEnsuite: CentreDeLoisirs? = null,
    val centre: Set<LocalDate> = emptySet(),
)

/**
 * Cantine du centre de loisirs pendant des vacances : ouverte jusqu'au [dernierJour] (dernier menu publié), puis
 * fermée à partir de [fermeDu] jusqu'à la fin des vacances. La fermeture n'est affirmée que pour un jour de semaine
 * sans aucune ligne dans le PDF d'un mois publié (sinon le menu peut simplement ne pas être encore en ligne).
 */
data class CentreDeLoisirs(val dernierJour: LocalDate, val fermeDu: LocalDate?)

private fun MenuDuJour.estUnRepas() = note == null && rubriques().isNotEmpty()

fun centreDeLoisirs(menus: List<MenuDuJour>, p: Periode): CentreDeLoisirs? {
    if (p.pont) return null
    val fin = p.dernierJour()
    val dansLaPeriode = menus.filter { !it.jour.isBefore(p.du) && !it.jour.isAfter(fin) }
    val dernier = dansLaPeriode.filter { it.estUnRepas() }.maxOfOrNull { it.jour } ?: return null
    val moisPublies = menus.map { java.time.YearMonth.from(it.jour) }.toSet()
    val lignes = dansLaPeriode.map { it.jour }.toSet()
    val fermeDu = generateSequence(dernier.plusDays(1)) { it.plusDays(1) }.takeWhile { !it.isAfter(fin) }
        .firstOrNull { it.dayOfWeek.value <= 5 && it !in lignes }
        ?.takeIf { java.time.YearMonth.from(it) in moisPublies }
    return CentreDeLoisirs(dernier, fermeDu)
}

fun vueMenus(d: DonneesFamilles, vacances: DonneesVacances?, aujourdhui: LocalDate): VueMenus {
    val periodes = vacances?.periodes.orEmpty()
    fun periodeDe(j: LocalDate) = periodes.firstOrNull { !j.isBefore(it.du) && !j.isAfter(it.dernierJour()) }
    val candidats = d.menus.filter { !it.jour.isBefore(aujourdhui) }.sortedBy { it.jour }
        .filter { periodeDe(it.jour) == null || it.estUnRepas() }
    val enCours = periodeDe(aujourdhui)
    val centreEnCours = enCours?.let { centreDeLoisirs(d.menus, it) }?.takeIf { !it.dernierJour.isBefore(aujourdhui) }
    val premier = candidats.firstOrNull()?.jour
    // Prochaines vacances (pas un simple pont) après le premier jour affiché, hors celles d'aujourd'hui.
    val coupure = premier?.let { p -> periodes.filter { !it.pont && it != enCours && it.du.isAfter(p) }.minByOrNull { it.du } }
    val centreEnsuite = coupure?.let { centreDeLoisirs(d.menus, it) }
    // Les puces s'arrêtent là où la cantine ferme : début des vacances, ou fin du centre de loisirs.
    val limite = listOfNotNull(
        if (centreEnsuite != null) centreEnsuite.fermeDu else coupure?.du,
        centreEnCours?.fermeDu,
    ).minOrNull()
    val jours = candidats.filter { limite == null || it.jour.isBefore(limite) }.take(5)
    val ensuite = coupure?.takeIf { c -> jours.isNotEmpty() && !c.du.isAfter(jours.last().jour.plusDays(7)) }
    val centre = jours.filter { periodeDe(it.jour)?.pont == false }.map { it.jour }.toSet()
    return VueMenus(jours, enCours, centreEnCours, ensuite, centreEnsuite.takeIf { ensuite != null }, centre)
}

/** Lundi de la semaine de [j]. */
private fun lundi(j: LocalDate): LocalDate = j.minusDays(j.dayOfWeek.value - 1L)

/** Le mois s'ajoute à la puce d'un jour qui n'est pas dans la semaine en cours : « Lun. 4 janv. ». */
fun pucePorteLeMois(jour: LocalDate, aujourdhui: LocalDate): Boolean = lundi(jour) != lundi(aujourdhui)

/**
 * « Pas de cantine jusqu'au dimanche 3 janvier, reprise le lundi 4 janvier. » ; avec le centre de loisirs :
 * « Centre de loisirs jusqu'au jeudi 24 décembre, cantine fermée du lundi 28 décembre au dimanche 3 janvier, reprise… »
 */
fun texteVacancesEnCours(p: Periode, aujourdhui: LocalDate, centre: CentreDeLoisirs? = null): String {
    val reprise = p.jourDeReprise()
    val fin = p.dernierJour()
    if (centre != null) return "Centre de loisirs ${jusquau(centre.dernierJour, aujourdhui)}${fermeture(centre, fin)}, " +
        "reprise le ${jourLong(reprise)}."
    return "Pas de cantine ${jusquau(fin, aujourdhui)}, reprise le ${jourLong(reprise)}."
}

private fun jusquau(j: LocalDate, aujourdhui: LocalDate) = if (j == aujourdhui) "aujourd'hui" else "jusqu'au ${jourLong(j)}"

private fun fermeture(c: CentreDeLoisirs, fin: LocalDate) =
    c.fermeDu?.let { ", cantine fermée du ${jourLong(it)} au ${jourLong(fin)}" } ?: ""

/**
 * « Puis vacances de Noël à partir du samedi 19 décembre, reprise le lundi 4 janvier. » ; avec le centre de loisirs :
 * « Puis vacances de Noël : centre de loisirs jusqu'au jeudi 24 décembre, cantine fermée du lundi 28 décembre au
 * dimanche 3 janvier, reprise le lundi 4 janvier. »
 */
fun texteVacancesEnsuite(p: Periode, centre: CentreDeLoisirs? = null): String {
    val nom = p.nomAffiche.replaceFirstChar { it.lowercase() }
    val reprise = p.reprise?.let { ", reprise le ${jourLong(it)}" } ?: ""
    if (centre != null) return "Puis $nom : centre de loisirs jusqu'au ${jourLong(centre.dernierJour)}" +
        "${fermeture(centre, p.dernierJour())}$reprise."
    return "Puis $nom à partir du ${jourLong(p.du)}$reprise."
}

/** « Aujourd'hui », « Hier », « 27 avr. », « 18 nov. 2020 » (année seulement si ce n'est pas l'année en cours), comme les actualités de la ville. */
fun formaterDateActu(j: LocalDate, aujourdhui: LocalDate): String = when (j) {
    aujourdhui -> "Aujourd'hui"
    aujourdhui.minusDays(1) -> "Hier"
    else -> "${j.dayOfMonth} ${j.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.FRANCE)}" +
        if (j.year != aujourdhui.year) " ${j.year}" else ""
}

/** Publiée depuis moins de 7 jours : signalée comme nouvelle. */
fun estRecente(a: ActuFamille, aujourdhui: LocalDate): Boolean = a.publie_le?.let { it > aujourdhui.minusDays(7) } ?: false
