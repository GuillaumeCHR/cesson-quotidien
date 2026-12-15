package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.ui.ImageServeur
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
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

private const val ANIMATIONS_COMPACT = 3
private const val ANIMATIONS_DETAILLE = 3
private const val ANIMATIONS_PLEIN = 12
private val TAILLE_VIGNETTE = 64.dp
private val TAILLE_VIGNETTE_COMPACTE = 48.dp

/**
 * Animations de la médiathèque du Pont des Arts (ateliers, lectures, heures du conte), publiées sur Billetweb : la
 * vignette, la prochaine séance, le titre et, en détaillé, la présentation et les séances suivantes. Le bouton
 * Réserver ouvre sa page Billetweb. L'étoile met la prochaine séance en favori : rappel 1 h avant.
 */
@Composable
fun CarteMediatheque(
    etat: EtatModule<DonneesMediatheque>,
    modifier: Modifier = Modifier,
    image: suspend (String) -> ByteArray? = { null },
    favoris: Set<String> = emptySet(),
    basculerFavori: (String) -> Unit = {},
) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    val animations = (etat as? EtatModule.Disponible)?.fichier?.donnees?.let { prochainesAnimations(it, maintenant) }.orEmpty()
    CarteDonnee("Animations de la médiathèque", Icons.Rounded.LocalLibrary, modifier, (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plein) Text("Ateliers, lectures et rendez-vous de la médiathèque du Pont des Arts, sur inscription : " +
                "Réserver ouvre la page de l'animation sur Billetweb.", style = MaterialTheme.typography.bodyMedium)
            if (animations.isEmpty()) TexteBientot("Pas d'animation annoncée pour l'instant.")
            animations.take(when { compact -> ANIMATIONS_COMPACT; plein -> ANIMATIONS_PLEIN; else -> ANIMATIONS_DETAILLE }).forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    a.vignette?.let {
                        val taille = if (compact) TAILLE_VIGNETTE_COMPACTE else TAILLE_VIGNETTE
                        ImageServeur(it, taille, taille, image)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(libelleSeance(a.seances.first()), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Text(a.titre, style = MaterialTheme.typography.titleSmall,
                            maxLines = if (plein) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                        // Détaillé : les autres séances sur une ligne ; présentation et thèmes en écran plein.
                        if (!compact && !plein) autresSeances(a)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (plein) {
                            a.description?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            autresSeances(a)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (a.motsCles.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                a.motsCles.take(2).forEach { Pastille(it.replaceFirstChar { c -> c.uppercase() }, Ton.INFO) }
                            }
                        }
                    }
                    val cle = cleFavoriAnimation(a, a.seances.first())
                    val favori = cle in favoris
                    IconToggleButton(checked = favori, onCheckedChange = { basculerFavori(cle) }) {
                        Icon(if (favori) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = if (favori) "Retirer des favoris" else "Mettre en favori : rappel 1 h avant",
                            tint = if (favori) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = { ouvrir(a.lien) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text("Réserver")
                    }
                }
            }
            if (!compact && !plein && animations.size > ANIMATIONS_DETAILLE) BoutonToutVoir("Toutes les animations (${animations.size})")
            if (plein || compact) TextButton(onClick = { ouvrir(URL_ANIMATIONS_MEDIATHEQUE) }) {
                Text("Toutes les animations")
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}
