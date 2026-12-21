package com.yogistudio.cesson.actus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SportsHandball
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val SUIVANTS_COMPACT = 2
private const val SUIVANTS_DETAILLE = 2
private const val SUIVANTS_PLEIN = 12
private val JOUR_MATCH = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

/**
 * Matchs à domicile du Cesson Rennes Métropole Handball, à la Glaz Arena (équipe pro : championnat et coupes), présentés
 * comme les films du cinéma, puis le dernier résultat à domicile. Étoile : match rappelé la veille à 18h (voir
 * RappelsSpectacles).
 */
@Composable
fun CarteHandball(
    etat: EtatModule<DonneesHandball>,
    modifier: Modifier = Modifier,
    favoris: Set<String> = emptySet(),
    basculerFavori: (String) -> Unit = {},
) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    val d = (etat as? EtatModule.Disponible)?.fichier?.donnees
    val matchs = d?.let { prochainsMatchs(it, maintenant) }.orEmpty()
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    CarteDonnee("Handball à la Glaz Arena", Icons.Rounded.SportsHandball, modifier,
        (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
            if (!compact) Text("Les matchs à domicile du Cesson Rennes Métropole Handball.",
                style = MaterialTheme.typography.bodyMedium)
            if (matchs.isEmpty()) TexteBientot("Pas de match à domicile annoncé pour l'instant.")
            // Comme les films du cinéma : chaque match, son titre puis ses pastilles (date, coupe, Réserver).
            matchs.take(1 + when { compact -> SUIVANTS_COMPACT; plein -> SUIVANTS_PLEIN; else -> SUIVANTS_DETAILLE })
                .forEachIndexed { i, m -> LigneMatch(m, i == 0, aujourdhui, compact, m.cleFavori() in favoris, basculerFavori, ::ouvrir) }
            if (compact) return@Column
            d?.dernier?.let { resultat(it) }?.let {
                Text("Dernier match à domicile : ${it.replaceFirstChar { c -> c.lowercase() }}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { ouvrir(URL_CLUB_HANDBALL) }) { Text("Toute la saison du club") }
        }
    }
}

/**
 * Un match : « Cesson – Paris », la journée en détaillé, puis les pastilles (date, coupe, « Réserver » vers la
 * billetterie du club quand les places sont en vente) ; l'étoile au bout de la ligne.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LigneMatch(
    m: Match,
    premier: Boolean,
    aujourdhui: LocalDate,
    compact: Boolean,
    favori: Boolean,
    basculer: (String) -> Unit,
    ouvrir: (String) -> Unit,
) {
    val jour = m.debut.atZone(FuseauCesson).toLocalDate()
    val date = when (jour) {
        aujourdhui -> "Aujourd'hui"
        aujourdhui.plusDays(1) -> "Demain"
        else -> JOUR_MATCH.format(jour).replaceFirstChar { it.uppercase() }
    } + " · " + heureMatch(m)
    val coupe = m.competition?.takeIf { it.startsWith("Coupe") }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Cesson – ${m.adversaire}", style = MaterialTheme.typography.titleSmall)
            if (!compact) Text(m.tour, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Pastille(date, Ton.INFO)
                coupe?.let { Pastille(it, Ton.NEUTRE) }
                m.billetterie?.let { lien ->
                    Pastille("Réserver", Ton.OUVERT, Modifier.clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClickLabel = "Réserver des places pour Cesson – ${m.adversaire}") { ouvrir(lien) })
                }
                if (premier && m.billetterie == null && !compact) Pastille("Places pas encore en vente", Ton.NEUTRE)
            }
        }
        Etoile(m, favori, basculer)
    }
}

@Composable
private fun Etoile(m: Match, favori: Boolean, basculer: (String) -> Unit) {
    IconToggleButton(checked = favori, onCheckedChange = { basculer(m.cleFavori()) }) {
        Icon(if (favori) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            contentDescription = if (favori) "Retirer des favoris" else "Mettre en favori : rappel la veille et 1 h avant",
            tint = if (favori) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
