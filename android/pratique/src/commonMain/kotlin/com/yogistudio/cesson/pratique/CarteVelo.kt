package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.formaterDistance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.Lieu
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val NB_PARKINGS = 3
private const val NB_GONFLAGES = 2

/**
 * À vélo : où attacher son vélo et où regonfler ses pneus, du plus proche au plus loin si la position est partagée ;
 * sinon, les parkings sécurisés et abrités d'abord. Toucher une ligne ouvre l'itinéraire. Les pistes cyclables sont sur
 * la carte de Cesson. Écran plein : tout, avec un filtre pour les parkings protégés.
 */
@Composable
fun CarteVelo(
    etat: EtatModule<DonneesVelo>,
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val maintenant = rememberMaintenant()
    val itineraire = ouvrirItineraire()
    var proteges by rememberSaveable { mutableStateOf(false) }
    CarteDonnee("À vélo", Icons.AutoMirrored.Rounded.DirectionsBike, modifier,
        (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        val d = (etat as? EtatModule.Disponible)?.fichier?.donnees
        if (d == null) {
            TexteBientot("Parkings vélos pas encore reçus. Tirez vers le bas pour actualiser.")
            return@CarteDonnee
        }
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        val parkings = parProximite(d.parkings, position) { it.lieu }
        val gonflages = parProximite(d.gonflages, position) { it.lieu }
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            if (!compact || position == null) BoutonProximite(position, rechercheEnCours, onDemanderPosition)

            // Compact : une ligne de chaque, la pastille dit laquelle.
            if (!compact) Titre("Stationnement")
            if (plein) FilterChip(selected = proteges, onClick = { proteges = !proteges }, label = { Text("Abrités ou sécurisés") })
            val choisis = if (plein) parkings.filter { (p, _) -> !proteges || p.protege } else parkings.take(if (compact) 1 else NB_PARKINGS)
            Lignes(choisis) { (p, distance) ->
                Ligne(p.lieu, distance, listOfNotNull(p.detail(), p.lieu.adresse).joinToString(" · "), itineraire) {
                    Pastille(p.type.libelle, if (p.protege) Ton.OUVERT else Ton.NEUTRE)
                }
            }

            if (!compact) Titre("Gonflage")
            Lignes(if (plein) gonflages else gonflages.take(if (compact) 1 else NB_GONFLAGES)) { (g, distance) ->
                Ligne(g.lieu, distance, null, itineraire) {
                    Pastille(if (g.reparation) "Gonflage et outils" else "Gonflage", Ton.INFO)
                }
            }

            BoutonToutVoir("Tous les parkings (${d.parkings.size})")
            if (plein) Text("Les pistes cyclables, les parkings et le gonflage sont aussi sur la carte de Cesson, en haut de l'écran : " +
                "activez leurs filtres. Relevés de Rennes Métropole, qui peuvent être incomplets.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Titre(texte: String) {
    Text(texte, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun <T> Lignes(lignes: List<T>, ligne: @Composable (T) -> Unit) {
    Column {
        lignes.forEachIndexed { i, l ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ligne(l)
        }
    }
}

/** Nom, distance et pastille sur une ligne ; le détail dessous. */
@Composable
private fun Ligne(lieu: Lieu, distance: Double?, detail: String?, itineraire: (Lieu) -> Unit, pastille: @Composable () -> Unit) {
    val lignesMax = if (LocalPleinEcran.current) Int.MAX_VALUE else 1
    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Itinéraire vers ${lieu.nom}") { itineraire(lieu) }
            .heightIn(min = 44.dp).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(lieu.nom, style = MaterialTheme.typography.bodyMedium, maxLines = lignesMax, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            distance?.let {
                Spacer(Modifier.width(8.dp))
                Text(formaterDistance(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(8.dp))
            pastille()
        }
        detail?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = lignesMax, overflow = TextOverflow.Ellipsis)
        }
    }
}
