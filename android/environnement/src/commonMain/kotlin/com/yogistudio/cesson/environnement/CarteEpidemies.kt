package com.yogistudio.cesson.environnement

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Coronavirus
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

/** Couleur de la pastille de niveau ; le niveau est toujours écrit dedans (jamais la couleur seule). */
private fun tonNiveau(n: NiveauEpidemie): Ton = when (n) {
    NiveauEpidemie.FAIBLE -> Ton.OUVERT
    NiveauEpidemie.MODERE -> Ton.INFO
    NiveauEpidemie.ELEVE -> Ton.ALERTE
    NiveauEpidemie.TRES_ELEVE -> Ton.FERME
    NiveauEpidemie.INCONNU -> Ton.NEUTRE
}

@Composable
private fun PastilleNiveau(n: NiveauEpidemie) {
    if (n != NiveauEpidemie.INCONNU) Pastille("Niveau ${libelleNiveau(n)}", tonNiveau(n))
}

@Composable
private fun TexteSecondaire(texte: String) =
    Text(texte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * Grippe et Covid-19 autour de Cesson, d'après Santé publique France (Odissé) : une synthèse lisible plutôt que des
 * chiffres bruts. Compact : une ligne par maladie (tendance en mots et en flèche, valeur, niveau en pastille écrite).
 * Détaillé : la valeur de l'an dernier, une courbe commune de la saison, les eaux usées de Rennes en une ligne.
 * Écran plein (« Tout voir ») : tendance sur quatre semaines, courbes, explications, liens, mention et alertes.
 * À l'écran, on parle de « maladies virales » et de « circulation » : jamais d'« épidémie » ni de « viralité ».
 */
@Composable
fun CarteEpidemies(etat: EtatModule<DonneesEpidemies>, modifier: Modifier = Modifier, reglageAlerte: @Composable () -> Unit = {}) {
    val maintenant = rememberMaintenant()
    val titre = TITRE_MALADIES_VIRALES
    when (etat) {
        EtatModule.Absent -> CarteDonnee(titre, Icons.Rounded.Coronavirus, modifier, maintenant = maintenant) {
            TexteBientot("Données de Santé publique France pas encore reçues. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val urgences = d.indicateurs.filter { it.notifiable }
            val eauxUsees = d.indicateurs.firstOrNull { !it.notifiable }
            CarteDonnee(titre, Icons.Rounded.Coronavirus, modifier, fraicheur = etat.fraicheur, maintenant = maintenant) {
                val compact = LocalCompact.current
                val plein = LocalPleinEcran.current
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
                    when {
                        // Écran plein : tout le détail, indicateur par indicateur, la mention et les alertes.
                        plein -> {
                            urgences.forEachIndexed { n, i ->
                                if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                DetailIndicateur(i)
                                if (i.id == "covid" && eauxUsees != null) DetailIndicateur(eauxUsees, complement = true)
                            }
                            TexteSecondaire(MENTION_EPIDEMIES)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            reglageAlerte()
                        }
                        compact -> urgences.forEach { LigneMaladie(it) }
                        // Détaillé : une ligne de plus par maladie (l'an dernier), une courbe commune, les eaux usées en une ligne.
                        else -> {
                            urgences.forEach { LigneMaladie(it, anDernier = true) }
                            if (urgences.any { it.saison.size >= 2 }) CourbesSaison(urgences)
                            eauxUsees?.let { e ->
                                TexteSecondaire("Eaux usées de ${e.zone} : ${libelleTendanceEpidemie(e.tendance)}" +
                                    (if (e.niveau != NiveauEpidemie.INCONNU) ", niveau ${libelleNiveau(e.niveau)}" else "") +
                                    " (${libelleSemaine(e)})")
                            }
                        }
                    }
                    // La source et la date des données restent visibles en compact (la ligne de fraîcheur y est masquée).
                    urgences.firstOrNull()?.let {
                        TexteSecondaire("Source : Santé publique France (Odissé), données de la ${libelleSemaine(it)}")
                    }
                    if (!plein) BoutonToutVoir(if (compact) "Voir le détail et les alertes" else "Détail, explications et alertes")
                }
            }
        }
    }
}

@Composable
private fun LigneMaladie(i: IndicateurEpidemie, anDernier: Boolean = false) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${i.maladie} : ${libelleTendanceEpidemie(i.tendance)} ${flecheTendance(i.tendance)}".trim(),
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            PastilleNiveau(i.niveau)
        }
        val precedente = i.memeSemaineSaisonPrecedente?.takeIf { anDernier }
            ?.let { " · l'an dernier ${valeurLisible(it, i.pourCentMille)}" } ?: ""
        TexteSecondaire("${valeurLisible(i.valeur, i.pourCentMille)} des passages aux urgences " +
            "(${i.zone}, ${numeroSemaine(i.semaine)})$precedente")
    }
}

/** Grippe et Covid-19 sur une même échelle, depuis septembre (décoratif : les valeurs sont écrites au-dessus). */
@Composable
private fun CourbesSaison(indicateurs: List<IndicateurEpidemie>) {
    val couleurs = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary)
    val series = indicateurs.filter { it.saison.size >= 2 }
    val max = maxOf(series.maxOf { s -> s.saison.maxOf { it.valeur } }, 1.0)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.fillMaxWidth().height(48.dp).clearAndSetSemantics { }) {
            series.forEachIndexed { n, s ->
                val chemin = Path()
                val pas = size.width / (s.saison.size - 1)
                fun y(v: Double) = size.height - (v / max).toFloat() * size.height
                s.saison.forEachIndexed { k, p -> if (k == 0) chemin.moveTo(0f, y(p.valeur)) else chemin.lineTo(k * pas, y(p.valeur)) }
                drawPath(chemin, couleurs[n % 2], style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            series.forEachIndexed { n, s ->
                Canvas(Modifier.size(10.dp)) { drawCircle(couleurs[n % 2]) }
                Text(s.maladie, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("depuis le 1er septembre", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailIndicateur(i: IndicateurEpidemie, complement: Boolean = false) {
    val uri = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (complement) "${i.maladie} dans les eaux usées de ${i.zone}" else i.maladie,
                style = if (complement) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
            PastilleNiveau(i.niveau)
        }
        val valeur = if (i.pourCentMille) "${valeurLisible(i.valeur, true)} des passages aux urgences (${i.zone})"
            else "Indicateur ${valeurLisible(i.valeur, false)} (sans unité)"
        Text("$valeur, ${libelleSemaine(i)}", style = MaterialTheme.typography.bodyMedium)
        Text(phraseTendance(i), style = MaterialTheme.typography.bodyMedium)
        i.memeSemaineSaisonPrecedente?.let {
            TexteSecondaire("Même semaine l'an dernier : ${valeurLisible(it, i.pourCentMille)}" +
                comparaison(i.valeur, it))
        }
        if (i.saison.size >= 2) {
            CourbeSaison(i.saison, Modifier.fillMaxWidth().height(if (complement) 40.dp else 56.dp))
            TexteSecondaire("Depuis le 1er septembre, semaine par semaine.")
        }
        TexteSecondaire(i.explication)
        TextButton(onClick = { runCatching { uri.openUri(i.urlSource) } }, contentPadding = PaddingValues(0.dp)) {
            Text("Données sur Odissé (Santé publique France)")
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

/** « Sur 4 semaines : de 0,2 % à 0,6 %, en hausse. » D'après les quatre derniers points de la saison. */
private fun phraseTendance(i: IndicateurEpidemie): String {
    val quatre = i.saison.takeLast(4)
    val tendance = libelleTendanceEpidemie(i.tendance)
    if (quatre.size < 2) return "Tendance : $tendance."
    return "Sur ${quatre.size} semaines : de ${valeurLisible(quatre.first().valeur, i.pourCentMille)} à " +
        "${valeurLisible(quatre.last().valeur, i.pourCentMille)}, $tendance${flecheTendance(i.tendance).let { if (it.isEmpty()) "" else " $it" }}."
}

private fun comparaison(maintenant: Double, avant: Double): String = when {
    avant <= 0 -> ""
    maintenant > avant * 1.1 -> ", plus haut cette année"
    maintenant < avant * 0.9 -> ", plus bas cette année"
    else -> ", à peu près pareil"
}

/** Courbe de la saison (décorative : valeur, tendance et niveau sont écrits à côté). Même dessin que la Vilaine. */
@Composable
private fun CourbeSaison(points: List<PointEpidemie>, modifier: Modifier) {
    val couleur = MaterialTheme.colorScheme.secondary
    val max = maxOf(points.maxOf { it.valeur }, 1.0)
    Canvas(modifier.clearAndSetSemantics { }) {
        val chemin = Path()
        val pas = size.width / (points.size - 1)
        fun y(v: Double) = size.height - (v / max).toFloat() * size.height
        points.forEachIndexed { n, p -> if (n == 0) chemin.moveTo(0f, y(p.valeur)) else chemin.lineTo(n * pas, y(p.valeur)) }
        drawPath(chemin, couleur, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(couleur, radius = 3.dp.toPx(), center = Offset(size.width, y(points.last().valeur)))
    }
}
