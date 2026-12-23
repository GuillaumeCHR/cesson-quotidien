package com.yogistudio.cesson.pratique

import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.EtatModule
import androidx.compose.ui.text.style.TextOverflow
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.Ton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Miroir de DonneesDecheterie (backend/cesson/collecteurs/decheterie.py) : Cesson, puis ses voisines et leur répartition. */
@Serializable
data class DonneesDecheterie(
    val nom: String = "Déchetterie",
    val acceptes: List<String> = emptyList(),
    val refuses: List<String> = emptyList(),
    val reemploi: Boolean = false,
    @SerialName("fermeture_exceptionnelle") val fermetureExceptionnelle: String? = null,
    val sites: List<SiteDecheterie> = emptyList(),
    val partout: List<String> = emptyList(),
    val repartition: List<Repartition> = emptyList(),
    @SerialName("nulle_part") val nullePart: List<String> = emptyList(),
)

@Serializable
data class SiteDecheterie(
    val id: String,
    val nom: String,  // « Cesson », « Thorigné-Fouillard », « la Plaine de Baud »
    val acceptes: List<String> = emptyList(),
    val reemploi: Boolean = false,
    @SerialName("fermeture_exceptionnelle") val fermetureExceptionnelle: String? = null,
)

/** Déchets acceptés par ces déchetteries seulement ([sites] : leurs identifiants). */
@Serializable
data class Repartition(val sites: List<String>, val dechets: List<String>)

/** « Seulement à Cesson », « À Thorigné-Fouillard et à la Plaine de Baud ». */
fun libelleSites(ids: List<String>, sites: List<SiteDecheterie>): String {
    val noms = ids.mapNotNull { id -> sites.firstOrNull { it.id == id }?.nom }
    return if (noms.size == 1) "Seulement à ${noms[0]}" else "À " + noms.joinToString(" et à ")
}

/** « Végétaux, bois et gravats » → « végétaux, bois, gravats » : une liste dans une phrase. */
private fun enPhrase(dechets: List<String>) = dechets.joinToString(", ") { it.replaceFirstChar { c -> c.lowercase() } }

const val MODULE_DECHETERIE = "decheterie"

fun DepotModules.decheterie(): StateFlow<EtatModule<DonneesDecheterie>> = suivre(MODULE_DECHETERIE, DonneesDecheterie.serializer())

/**
 * Sous les horaires des déchetteries : ce qu'on peut apporter, et surtout où, car elles se complètent (le verre à
 * Thorigné ou à la Plaine de Baud, les pneus et l'amiante seulement à Cesson…). Carte détaillée : la répartition en
 * phrases ; plein écran : chaque groupe en pastilles, puis ce qui est accepté partout. Sans les voisines (données d'un
 * serveur pas encore à jour), Cesson seule, comme avant.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfosDecheterie(d: DonneesDecheterie) {
    val sites = d.sites
    if (sites.size < 2) return InfosCessonSeule(d)
    val plein = LocalPleinEcran.current
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        sites.forEach { s -> s.fermetureExceptionnelle?.let { Pastille("Fermeture exceptionnelle à ${s.nom} : $it", Ton.FERME) } }
        Text("Les trois se complètent", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        val reemploi = sites.filter { it.reemploi }.map { it.id }
        if (!plein) {
            d.repartition.forEach { r -> LigneRepartition(libelleSites(r.sites, sites), enPhrase(r.dechets)) }
            if (d.nullePart.isNotEmpty()) LigneRepartition("Dans aucune", enPhrase(d.nullePart))
            if (reemploi.isNotEmpty()) LigneRepartition("Espace réemploi", libelleSites(reemploi, sites).replaceFirstChar { it.lowercase() })
            BoutonToutVoir("Déchets acceptés partout et ailleurs")
            return@Column
        }
        d.repartition.forEach { r -> Groupe(libelleSites(r.sites, sites), r.dechets, Ton.INFO) }
        if (d.nullePart.isNotEmpty()) Groupe("Dans aucune des trois", d.nullePart, Ton.FERME)
        if (reemploi.isNotEmpty()) {
            Text("Espace réemploi ${libelleSites(reemploi, sites).replaceFirstChar { it.lowercase() }} : déposez-y les objets " +
                "encore en bon état, ils auront une seconde vie.", style = MaterialTheme.typography.bodyMedium)
        }
        Groupe("Acceptés partout", d.partout, Ton.NEUTRE)
        Text("Source : Rennes Métropole (ODbL).", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** « Seulement à Cesson : souches, pneus, amiante. » */
@Composable
private fun LigneRepartition(ou: String, quoi: String) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(ou) }
        append(" : $quoi.")
    }, style = MaterialTheme.typography.bodySmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Groupe(titre: String, dechets: List<String>, ton: Ton) {
    if (dechets.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(titre, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        FlowRow(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "$titre : " + dechets.joinToString(", ") },
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { dechets.forEach { Pastille(it, ton) } }
    }
}

/** Cesson seule : ce qu'on peut y apporter, et ce qui va ailleurs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfosCessonSeule(d: DonneesDecheterie) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        d.fermetureExceptionnelle?.let { Pastille("Fermeture exceptionnelle à Cesson : $it", Ton.FERME) }
        // Carte détaillée : les déchets acceptés en une phrase ; la liste en pastilles, les refus et le réemploi en écran plein.
        if (!LocalPleinEcran.current) {
            Text("Acceptés à Cesson : " + d.acceptes.joinToString(", ") { it.replaceFirstChar { c -> c.lowercase() } } + ".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            BoutonToutVoir("Déchets acceptés et refusés à Cesson")
            return@Column
        }
        Text("Déchets acceptés à Cesson", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        FlowRow(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "Déchets acceptés : " + d.acceptes.joinToString(", ") },
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            d.acceptes.forEach { Pastille(it, Ton.NEUTRE) }
        }
        if (d.refuses.isNotEmpty()) {
            Text("Non acceptés : ${d.refuses.joinToString(", ")}.", style = MaterialTheme.typography.bodyMedium)
        }
        if (d.reemploi) {
            Text("Espace réemploi : déposez-y les objets encore en bon état, ils auront une seconde vie.",
                style = MaterialTheme.typography.bodyMedium)
        }
        Text("Source : Rennes Métropole (ODbL).", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
