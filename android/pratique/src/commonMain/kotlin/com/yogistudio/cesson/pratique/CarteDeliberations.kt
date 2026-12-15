package com.yogistudio.cesson.pratique

import androidx.compose.foundation.clickable
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val TITRE = "Délibérations du conseil municipal"

/**
 * Délibérations du conseil municipal, telles que la Ville les télétransmet (Mégalis Bretagne, via data.gouv.fr).
 * Compact : le dernier conseil, ses trois derniers objets sur une ligne chacun. Détaillé : ses cinq derniers objets,
 * deux lignes au plus, chacun ouvrant son PDF officiel. « Tout voir » : les trois dernières séances en écran plein.
 * « Voir les délibérations » ouvre la source ; le contenu des PDF n'est jamais copié. Les noms de particuliers sont masqués sur le serveur.
 */
@Composable
fun CarteDeliberations(etat: EtatModule<DonneesDeliberations>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    when (etat) {
        EtatModule.Absent -> CarteDonnee(TITRE, Icons.Rounded.Groups, modifier, maintenant = maintenant) {
            TexteBientot("Délibérations pas encore reçues. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            CarteDonnee(TITRE, Icons.Rounded.Groups, modifier, etat.fraicheur, maintenant) {
                val compact = LocalCompact.current
                val plein = LocalPleinEcran.current
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
                    val derniere = d.seances.firstOrNull()
                    when {
                        derniere == null -> TexteBientot("Pas de délibération publiée pour l'instant.")
                        // Compact : le résumé du dernier conseil et ses trois derniers objets, une ligne chacun.
                        compact -> {
                            Text(resumeDernierConseil(derniere), style = MaterialTheme.typography.titleSmall)
                            derniersObjets(d).forEach {
                                Text("• ${it.objet}", style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        // Écran plein : les trois dernières séances en entier, chaque délibération avec son PDF.
                        plein -> d.seances.forEachIndexed { i, s ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("${dateSeance(s)} · ${nombreDeliberations(s)}", style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.semantics { heading() })
                            s.deliberations.forEach { LigneDeliberation(it, lignes = Int.MAX_VALUE, ouvrir = ::ouvrir) }
                        }
                        // Détaillé : le dernier conseil, ses cinq derniers objets sur deux lignes au plus.
                        else -> {
                            Text(resumeDernierConseil(derniere), style = MaterialTheme.typography.titleSmall)
                            derniersObjets(d, OBJETS_DETAILLE).forEach { LigneDeliberation(it, lignes = 2, ouvrir = ::ouvrir) }
                        }
                    }
                    if (derniere != null && !plein) {
                        BoutonToutVoir("Les ${d.seances.size} dernières séances (${d.seances.sumOf { it.deliberations.size }} délibérations)")
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { ouvrir(d.urlJeu) }) {
                            Text(if (plein) "Toutes les délibérations" else "Voir les délibérations")
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                    // Source et licence toujours visibles, en compact aussi (exigence de Google Play).
                    Text("Source : Mégalis Bretagne, via data.gouv.fr · Licence Ouverte 2.0",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private const val OBJETS_DETAILLE = 4

private fun nombreDeliberations(s: SeanceConseil) =
    "${s.deliberations.size} délibération${if (s.deliberations.size > 1) "s" else ""}"

@Composable
private fun LigneDeliberation(d: Deliberation, lignes: Int, ouvrir: (String) -> Unit) {
    val pdf = d.urlPdf
    Row(
        Modifier.fillMaxWidth()
            .then(if (pdf != null) Modifier.clickable(role = Role.Button, onClickLabel = "Ouvrir le PDF officiel") { ouvrir(pdf) } else Modifier)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Les matières de Mégalis sont sans accents et parfois fautives : on ne les montre pas.
        Text(d.objet, style = MaterialTheme.typography.bodyMedium, maxLines = lignes, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        if (pdf != null) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Rounded.PictureAsPdf, contentDescription = "PDF", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
