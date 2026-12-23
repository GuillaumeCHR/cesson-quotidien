package com.yogistudio.cesson.widget

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.formaterHeure
import com.yogistudio.cesson.pratique.DonneesCollecte
import com.yogistudio.cesson.pratique.formaterJourCollecte
import com.yogistudio.cesson.pratique.prochaines
import com.yogistudio.cesson.transport.Depart
import com.yogistudio.cesson.transport.DonneesTrains
import com.yogistudio.cesson.transport.Mode
import com.yogistudio.cesson.transport.StatutTrain
import com.yogistudio.cesson.transport.departsDeLaDirection
import com.yogistudio.cesson.transport.departsUtiles
import com.yogistudio.cesson.transport.formaterHeureTrain
import com.yogistudio.cesson.transport.regrouper
import kotlin.math.roundToInt

/*
 * Grand format du widget (deux cases de haut et plus) : la météo en tête, puis des tuiles. Les alertes d'abord, comme
 * sur une ligne ; les places qui restent vont à ces informations pratiques.
 */

/**
 * Prochain bus ou métro de l'arrêt suivi (la ligne préférée d'abord), prochain train, collecte, puis un
 * deuxième départ et un deuxième train s'il y a la place. Les heures sont des heures d'horloge (« 8h12 ») : le widget
 * n'est rafraîchi que toutes les 30 min, un « dans 3 min » y serait vite faux.
 */
fun informations(
    maintenant: Instant, departs: List<Depart>?, lignePreferee: String?, trains: DonneesTrains?, collecte: DonneesCollecte?,
): List<TuileWidget> {
    val bus = departs?.let { regrouper(departsUtiles(it, maintenant), parDirection = 2) }.orEmpty()
        .sortedBy { it.ligne != lignePreferee } // tri stable : métro puis prochain départ
        .map { d ->
            TuileWidget(if (d.mode == Mode.METRO) Picto.METRO else Picto.BUS, "${d.ligne} → ${d.destination}",
                d.departs.joinToString(", ") { formaterHeure(it.heure, maintenant) }, BLEU_VILAINE, glypheClair = true)
        }
    val rails = trains?.let { t ->
        t.directions.mapNotNull { dir ->
            departsDeLaDirection(t, dir.id, maintenant).firstOrNull()?.let { tr ->
                val etat = when (tr.statut) {
                    StatutTrain.RETARD -> " (+${tr.retardMin} min)"
                    StatutTrain.SUPPRIME -> " (supprimé)"
                    else -> ""
                }
                TuileWidget(Picto.TRAIN, "Train → ${dir.libelle.removePrefix("Vers ")}", formaterHeureTrain(tr.heureTheorique, maintenant) + etat,
                    BLEU_VILAINE, glypheClair = true)
            }
        }
    }.orEmpty()
    val bac = collecte?.let { c ->
        prochaines(c, maintenant).mapNotNull { p -> p.passage?.let { p.flux to it } }.minByOrNull { it.second.date }?.let { (flux, passage) ->
            TuileWidget(Picto.COLLECTE, "Bac ${flux.bac}", formaterJourCollecte(passage.date, maintenant).substringBefore(" (").replaceFirstChar { it.uppercase() },
                VERT_BOCAGE, glypheClair = true)
        }
    }
    return listOfNotNull(bus.getOrNull(0), rails.getOrNull(0), bac, bus.getOrNull(1), rails.getOrNull(1))
}

/** Les tuiles à montrer, et le nombre d'alertes laissées à l'app (alors la dernière place sert d'invitation). */
data class Tuiles(val visibles: List<TuileWidget>, val alertesCachees: Int)

fun choisirTuiles(alertes: List<TuileWidget>, informations: List<TuileWidget>, places: Int): Tuiles {
    if (alertes.size > places) return Tuiles(alertes.take(places - 1), alertes.size - places + 1)
    // « Bac gris, à sortir ce soir » en alerte : inutile de redire la collecte.
    val utiles = informations.filter { i -> i.picto != Picto.COLLECTE || alertes.none { it.picto == Picto.COLLECTE } }
    return Tuiles((alertes + utiles).take(places), 0)
}
