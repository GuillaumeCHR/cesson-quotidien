package com.yogistudio.cesson.pratique

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HowToVote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import androidx.compose.ui.text.style.TextOverflow
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.time.temporal.ChronoUnit

private const val TITRE = "Élections"

/**
 * Élections : la prochaine (ses tours, dans combien de jours), la date limite d'inscription sur les listes électorales,
 * puis, en mode détaillé, comment s'inscrire, les téléservices (vérifier son inscription, s'inscrire, procuration) et
 * le calendrier des scrutins suivants. Des dates et des démarches seulement : ni résultats, ni sondages.
 */
@Composable
fun CarteElections(etat: EtatModule<DonneesElections>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    when (etat) {
        EtatModule.Absent -> CarteDonnee(TITRE, Icons.Rounded.HowToVote, modifier, maintenant = maintenant) {
            TexteBientot("Calendrier des élections pas encore reçu. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
            val compact = LocalCompact.current
            val elections = prochaines(d, aujourdhui)
            val premiere = elections.firstOrNull()
            CarteDonnee(TITRE, Icons.Rounded.HowToVote, modifier, etat.fraicheur, maintenant) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (premiere == null) {
                        TexteBientot("Pas d'élection annoncée pour l'instant.")
                    } else {
                        val tour = prochainTour(premiere, aujourdhui)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(premiere.nomCourt, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            tour?.let { (_, jour) -> Pastille(dans(ChronoUnit.DAYS.between(aujourdhui, jour)), Ton.NEUTRE) }
                        }
                        if (premiere.tours.size > 1) {
                            premiere.tours.forEachIndexed { i, jour ->
                                if (jour.isBefore(aujourdhui)) return@forEachIndexed
                                Text("${if (i == 0) "1er" else "${i + 1}d"} tour : ${jourElection(jour)}",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            Text(premiere.quand().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    d.inscription?.takeIf { premiere?.tours?.isNotEmpty() == true }?.let { i ->
                        LigneInscription(etatInscription(i, aujourdhui))
                    }
                    if (compact) return@Column

                    Text(texteInscription(d.inscription), style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { runCatching { uri.openUri(d.liens.situation) } }) { Text("Vérifier mon inscription") }
                        TextButton(onClick = { runCatching { uri.openUri(d.liens.inscription) } }) { Text("M'inscrire en ligne") }
                        TextButton(onClick = { runCatching { uri.openUri(d.liens.procuration) } }) { Text("Faire une procuration") }
                    }
                    val suivantes = regroupees(elections.drop(1))
                    val plein = LocalPleinEcran.current
                    // Carte détaillée : les scrutins suivants en une ligne ; le calendrier complet et les sources en écran plein.
                    if (suivantes.isNotEmpty() && !plein) {
                        Text("Ensuite : " + suivantes.joinToString(" ; ") { (nom, quand) -> "$nom, $quand" } + ".",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        BoutonToutVoir("Calendrier et dates officielles")
                    }
                    if (suivantes.isNotEmpty() && plein) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("Ensuite", style = MaterialTheme.typography.titleSmall)
                        suivantes.forEach { (nom, quand) ->
                            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
                                Text(nom, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text(quand.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium)
                            }
                        }
                        Text("La date exacte est fixée quelques semaines avant chaque scrutin.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (plein || suivantes.isEmpty()) FlowRow {
                        TextButton(onClick = { runCatching { uri.openUri(d.liens.calendrier) } }) { Text("Dates officielles") }
                        d.inscription?.let { i ->
                            TextButton(onClick = { runCatching { uri.openUri(i.lien) } }) { Text("Dates d'inscription") }
                        }
                    }
                }
            }
        }
    }
}

/** Comment et jusqu'à quand s'inscrire, en une phrase ou deux. */
fun texteInscription(i: InscriptionListes?): String {
    val base = "Pour voter, il faut être inscrit sur les listes électorales : en ligne, par courrier ou à l'Espace " +
        "Citoyen (place de Waltrop). À 18 ans, l'inscription est automatique si le recensement a été fait ; après un " +
        "déménagement, même dans Cesson, il faut signaler sa nouvelle adresse."
    return when {
        i == null -> "$base Inscription possible toute l'année, au plus tard le 6e vendredi avant un scrutin."
        i.dateCasParticuliers != null -> "$base Après le ${jourElection(i.dateLimite)}, seuls les cas particuliers " +
            "(18 ans, déménagement, naturalisation…) peuvent encore s'inscrire, à la mairie, jusqu'au ${jourElection(i.dateCasParticuliers)}."
        else -> base
    }
}

@Composable
private fun LigneInscription(e: EtatInscription) {
    when (e) {
        is EtatInscription.Ouverte -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Pastille("Inscription jusqu'au ${jourElection(e.jusquau, annee = false)}",
                if (e.joursRestants <= JOURS_ALERTE_INSCRIPTION) Ton.ALERTE else Ton.INFO)
        }
        is EtatInscription.CasParticuliers -> Text(
            "Inscriptions closes, sauf cas particuliers (18 ans, déménagement, naturalisation…) jusqu'au " +
                "${jourElection(e.jusquau, annee = false)}, à la mairie.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        EtatInscription.Close -> Text("Inscriptions closes pour ce scrutin.", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
