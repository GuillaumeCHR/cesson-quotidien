package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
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
import androidx.compose.material.icons.rounded.SportsSoccer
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val SUIVANTS_COMPACT = 2
private const val SUIVANTS_COMPACT_FOOTBALL = 1 // un match à domicile tous les quinze jours : les deux prochains suffisent
private const val SUIVANTS_DETAILLE = 2
private const val SUIVANTS_PLEIN = 12
private val JOUR_MATCH = FormatFr("EEE d MMM")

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
) = CarteMatchs(etat, "Handball à la Glaz Arena", Icons.Rounded.SportsHandball,
    "Les matchs à domicile du Cesson Rennes Métropole Handball.", URL_CLUB_HANDBALL, "Toute la saison du club",
    dernier = { d ->
        d.dernier?.let { resultat(it) }?.let { "Dernier match à domicile : ${it.replaceFirstChar { c -> c.lowercase() }}." }
    }, modifier, favoris, basculerFavori)

/** Matchs à domicile de l'équipe première de l'OC Cesson Football (National 2), au stade Roger Belliard. */
@Composable
fun CarteFootball(
    etat: EtatModule<DonneesFootball>,
    modifier: Modifier = Modifier,
    favoris: Set<String> = emptySet(),
    basculerFavori: (String) -> Unit = {},
) = CarteMatchs(etat, "Football au stade Roger Belliard", Icons.Rounded.SportsSoccer,
    "OC Cesson, National 2 : matchs à domicile.", URL_CLUB_FOOTBALL, "Le site du club",
    dernier = { d -> d.dernier?.let(::phraseDernierMatch) }, modifier, favoris, basculerFavori,
    suivantsCompact = SUIVANTS_COMPACT_FOOTBALL, toutVoir = true)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : ProgrammeMatchs> CarteMatchs(
    etat: EtatModule<T>,
    titre: String,
    icone: ImageVector,
    presentation: String,
    lienClub: String,
    texteLien: String,
    dernier: (T) -> String?,
    modifier: Modifier,
    favoris: Set<String>,
    basculerFavori: (String) -> Unit,
    suivantsCompact: Int = SUIVANTS_COMPACT,
    toutVoir: Boolean = false,
) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    val d = (etat as? EtatModule.Disponible)?.fichier?.donnees
    val matchs = d?.let { prochainsMatchs(it, maintenant) }.orEmpty()
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    CarteDonnee(titre, icone, modifier,
        (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
            if (!compact) Text(presentation, style = MaterialTheme.typography.bodyMedium)
            if (matchs.isEmpty()) TexteBientot("Pas de match à domicile annoncé pour l'instant.")
            // Comme les films du cinéma : chaque match, son titre puis ses pastilles (date, coupe, Réserver).
            val affiches = matchs.take(1 + when { compact -> suivantsCompact; plein -> SUIVANTS_PLEIN; else -> SUIVANTS_DETAILLE })
            affiches.forEachIndexed { i, m ->
                val cle = m.cleFavori(d!!.club)
                LigneMatch(m, i == 0, aujourdhui, compact, cle in favoris, { basculerFavori(cle) }, ::ouvrir)
            }
            if (compact) return@Column
            d?.let(dernier)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (toutVoir && affiches.size < matchs.size) BoutonToutVoir("Tous les matchs (${matchs.size})")
                TextButton(onClick = { ouvrir(lienClub) }) { Text(texteLien) }
            }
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
    basculer: () -> Unit,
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
        Etoile(favori, basculer)
    }
}

@Composable
private fun Etoile(favori: Boolean, basculer: () -> Unit) {
    IconToggleButton(checked = favori, onCheckedChange = { basculer() }) {
        Icon(if (favori) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            contentDescription = if (favori) "Retirer des favoris" else "Mettre en favori : rappel la veille et 1 h avant",
            tint = if (favori) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
