package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.ImageServeur
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val JOURS_PROPOSES = 7

/** « 20h30 », « 14h00 ». */
private fun heure(s: Seance) = s.debut.atZone(FuseauCesson).let { "${it.hour}h${deuxChiffres(it.minute)}" }

/**
 * Cinéma Le Sévigné : séances jour par jour (aujourd'hui d'abord), d'après la grille mensuelle de la salle.
 * Étiquettes VO, Avant-première et Sortie nationale ; version (VO/VF), tarif particulier et note de séance quand le programme en donne.
 * Fiche du film quand le serveur l'a reconnu (TMDB) : affiche, « réalisateur · durée · genre », résumé d'une ligne,
 * et la bulle « Réserver » vers la page du film sur le site du cinéma. Compact : affiche et ligne seulement.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarteCinema(
    etat: EtatModule<DonneesCinema>,
    modifier: Modifier = Modifier,
    affiche: suspend (String) -> ByteArray? = { null },
    favoris: Set<String> = emptySet(),
    basculerFavori: (String) -> Unit = {},
) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    var choix by rememberSaveable { mutableIntStateOf(0) }
    when (etat) {
        EtatModule.Absent -> CarteDonnee("Cinéma Le Sévigné", Icons.Rounded.Movie, modifier, maintenant = maintenant) {
            TexteBientot("Séances pas encore reçues. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
            val jours = joursDeSeance(d, maintenant).take(JOURS_PROPOSES)
            val jour = jours.getOrNull(choix.coerceAtMost(jours.lastIndex.coerceAtLeast(0)))
            CarteDonnee(d.salle, Icons.Rounded.Movie, modifier, etat.fraicheur, maintenant) {
                // Compact : les jours et, pour le jour choisi, chaque film et ses horaires ; ni notes, ni annonces, ni tarifs.
                val compact = LocalCompact.current
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
                    if (jours.isEmpty()) {
                        TexteBientot("Pas de séance annoncée pour l'instant : la grille du mois suivant arrive en fin de mois.")
                    } else {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            jours.forEachIndexed { i, j ->
                                FilterChip(selected = j == jour, onClick = { choix = i },
                                    label = { Text(libelleJour(j, aujourdhui).replace(Regex(" \\S+$"), "")) })
                            }
                        }
                        jour?.let { j ->
                            seancesDuJour(d, j, maintenant).forEach { (film, seances) ->
                                Column(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {
                                        contentDescription = listOfNotNull(
                                            film.titre, film.fiche?.let(::ligneFiche), film.fiche?.resume.takeIf { !compact },
                                            "version originale".takeIf { film.vo }, "avant-première".takeIf { film.avantPremiere },
                                            "sortie nationale".takeIf { film.sortieNationale },
                                            "séances à " + seances.joinToString(", ") { heure(it) + (it.version?.let { v -> " en $v" } ?: "") },
                                            seances.mapNotNull { it.tarif }.firstOrNull()?.let { "tarif $it" },
                                            noteDuJour(film, seances),
                                        ).joinToString(", ")
                                    },
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                  Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    film.fiche?.affiche?.let { AfficheFilm(it, compact, affiche) }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(film.titre, style = MaterialTheme.typography.titleSmall)
                                    film.fiche?.let(::ligneFiche)?.takeIf { it.isNotEmpty() }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (!compact) film.fiche?.resume?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        // Toucher une séance la met en favori (étoile) : rappel 1 h avant.
                                        seances.forEach { s ->
                                            val cle = cleFavoriSeance(film, s)
                                            val favori = cle in favoris
                                            Pastille((if (favori) "★ " else "") + heure(s) + (s.version?.let { " · $it" } ?: "") +
                                                (s.tarif?.takeIf { !compact }?.let { " · $it" } ?: ""),
                                                if (favori) Ton.ALERTE else Ton.INFO,
                                                Modifier.clip(RoundedCornerShape(50)).toggleable(value = favori, role = Role.Checkbox) {
                                                    basculerFavori(cle)
                                                }.semantics {
                                                    stateDescription = if (favori) "séance en favori, rappel 1 h avant" else "pas en favori"
                                                })
                                        }
                                        // « Réserver » : la page du film sur le site du cinéma (rapide), d'où l'on choisit sa
                                        // séance ; pas de lien direct par séance, la billetterie met souvent 10 à 20 s à répondre.
                                        film.pageSalle?.let { page ->
                                            Pastille("Réserver", Ton.OUVERT, Modifier.clip(RoundedCornerShape(50))
                                                .clickable(role = Role.Button, onClickLabel = "Réserver ${film.titre}") {
                                                    runCatching { uri.openUri(page) }
                                                })
                                        }
                                        if (film.vo) Pastille("VO", Ton.NEUTRE)
                                        if (film.avantPremiere) Pastille("Avant-première", Ton.OUVERT)
                                        if (film.sortieNationale) Pastille("Sortie nationale", Ton.OUVERT)
                                    }
                                    if (!compact) noteDuJour(film, seances)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }

                                    }
                                  }
                                }
                            }
                        }
                    }
                    if (compact) return@Column
                    if (jours.isNotEmpty()) Text("Touchez l'horaire de la séance pour la mettre en favori : un rappel 1 h avant.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    d.annonces.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    d.tarifs?.let {
                        Text(it.replaceFirstChar { c -> c.uppercase() }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row {
                        TextButton(onClick = { runCatching { uri.openUri(d.grille) } }) { Text("Programme du mois") }
                    }
                }
            }
        }
    }
}

private val LARGEUR_AFFICHE = 56.dp
private val LARGEUR_AFFICHE_COMPACTE = 40.dp

@Composable
private fun AfficheFilm(chemin: String, compact: Boolean, charger: suspend (String) -> ByteArray?) {
    val largeur = if (compact) LARGEUR_AFFICHE_COMPACTE else LARGEUR_AFFICHE
    ImageServeur(chemin, largeur, largeur * 1.5f, charger)
}
