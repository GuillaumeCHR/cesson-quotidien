package com.yogistudio.cesson.actus

import java.time.LocalDate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val JOURS_REPLIES = 4
/** Détaillé (hors écran plein) : les 6 prochains événements, groupés par jour. */
private const val EVENEMENTS_DETAILLE = 5

/**
 * Agenda : spectacles du Carré Sévigné et du Pont des Arts (OpenAgenda) et autres rendez-vous de la ville,
 * groupés par jour. Un appui ouvre l'événement chez son éditeur (billetterie, inscription).
 */
@Composable
fun CarteAgenda(etat: EtatModule<DonneesAgenda>, modifier: Modifier = Modifier, animations: List<Animation> = emptyList()) {
    val maintenant = rememberMaintenant()
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    var theme by rememberSaveable { mutableStateOf<String?>(null) }
    var tout by rememberSaveable { mutableStateOf(false) }
    when (etat) {
        EtatModule.Absent -> CarteDonnee("Agenda", Icons.Rounded.Event, modifier, maintenant = maintenant) {
            TexteBientot("Agenda pas encore reçu. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val filtres = FILTRES_AGENDA.filter { (id, _) -> id == null || d.evenements.any { !it.saison && it.famille == id } }
            val jours = agendaParJour(d, theme, aujourdhui, animations)
            CarteDonnee("Agenda", Icons.Rounded.Event, modifier, etat.fraicheur, maintenant) {
                // Compact : les 4 prochains événements, une ligne chacun (jour, titre) ; ni filtres, ni lieux, ni conditions.
                val compact = LocalCompact.current
                if (compact) {
                    val uri = LocalUriHandler.current
                    Column {
                        if (jours.isEmpty()) TexteBientot("Aucun événement à venir.")
                        jours.flatMap { (jour, evts) -> evts.map { jour to it } }.take(4).forEach { (jour, e) ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(role = Role.Button, onClickLabel = "Voir l'événement") { runCatching { uri.openUri(e.lien) } }
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(jourCourt(jour, aujourdhui), style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(72.dp))
                                Text(e.titre, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    return@CarteDonnee
                }
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
                    if (!compact && filtres.size > 1) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            filtres.forEach { (id, nom) -> FilterChip(selected = theme == id, onClick = { theme = id }, label = { Text(nom) }) }
                        }
                    }
                    if (jours.isEmpty()) TexteBientot("Aucun événement à venir.")
                    val plein = LocalPleinEcran.current
                    val total = jours.sumOf { it.second.size }
                    // Détaillé : 6 événements en deux lignes chacun ; écran plein : 4 jours puis tout l'agenda, avec les conditions.
                    val affiches = if (plein) (if (tout) jours else jours.take(JOURS_REPLIES)) else {
                        var reste = EVENEMENTS_DETAILLE
                        jours.mapNotNull { (j, evts) -> evts.take(reste).also { reste -= it.size }.takeIf { it.isNotEmpty() }?.let { j to it } }
                    }
                    affiches.forEach { (jour, evenements) ->
                        Text(libelleJour(jour, aujourdhui), style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
                        evenements.forEach { LigneEvenement(it, details = plein) }
                    }
                    if (!plein && total > EVENEMENTS_DETAILLE) BoutonToutVoir("Tout l'agenda ($total événements)")
                    if (plein && jours.size > JOURS_REPLIES) {
                        TextButton(onClick = { tout = !tout }) {
                            Text(if (tout) "Afficher moins" else "Tout l'agenda (${jours.sumOf { it.second.size }} événements)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LigneEvenement(e: Evenement, details: Boolean = true) {
    val uri = LocalUriHandler.current
    val jusquau = libelleJusquau(e)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Voir l'événement") { runCatching { uri.openUri(e.lien) } }
            .padding(vertical = if (details) 6.dp else 2.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(e.horaires, e.titre, e.lieu, jusquau, e.conditions).joinToString(", ")
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            e.horaires?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
            }
            Text(e.titre, style = MaterialTheme.typography.titleSmall, maxLines = if (details) 2 else 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Text(listOfNotNull(e.lieu, jusquau, e.conditions.takeIf { !details }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (details) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        if (details) e.conditions?.let {
            Pastille(it, if (it.contains("libre", ignoreCase = true) || it.contains("gratuit", ignoreCase = true)) Ton.OUVERT else Ton.NEUTRE)
        }
    }
}

/**
 * « Auj. », « Demain », « Sam. 21 » dans la semaine, « 8 janv. » au-delà : le jour en quelques lettres, pour la version
 * compacte. Sans le mois, « Ven. 8 » d'un mois suivant se lirait comme une date passée.
 */
fun jourCourt(jour: LocalDate, aujourdhui: LocalDate): String = when {
    jour == aujourdhui -> "Auj."
    jour == aujourdhui.plusDays(1) -> "Demain"
    jour < aujourdhui.plusDays(7) -> JOUR_SEMAINE.format(jour).replaceFirstChar { it.uppercase() }
    else -> JOUR_MOIS.format(jour)
}

private val JOUR_SEMAINE = java.time.format.DateTimeFormatter.ofPattern("EEE d", java.util.Locale.FRENCH)
private val JOUR_MOIS = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.FRENCH)
