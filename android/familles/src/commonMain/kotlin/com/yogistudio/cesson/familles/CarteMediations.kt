package com.yogistudio.cesson.familles

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val COMPACT = 3
private const val DETAILLE = 3
private const val PLEIN_PAR_DEFAUT = 8

/**
 * Médiations scolaires du Pont des Arts : spectacles, expositions et ateliers proposés aux classes, d'après les guides
 * de l'année (saisie manuelle, voir backend/saisie/mediations.yaml). Filtre par niveau, puis les liens des guides PDF.
 */
@Composable
fun CarteMediations(etat: EtatModule<DonneesMediations>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
    val uri = LocalUriHandler.current
    fun ouvrir(lien: String) { runCatching { uri.openUri(lien) } }
    var niveau by rememberSaveable { mutableStateOf<String?>(null) }
    var tout by rememberSaveable { mutableStateOf(false) }
    val disponible = etat as? EtatModule.Disponible
    val d = disponible?.fichier?.donnees
    CarteDonnee("Sorties au Pont des Arts", Icons.Rounded.LocalLibrary, modifier, disponible?.fraicheur, maintenant) {
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        if (d == null) {
            TexteBientot("Programme des médiations pas encore reçu. Tirez vers le bas pour actualiser.")
            return@CarteDonnee
        }
        val liste = prochainesMediations(d, if (compact) null else niveau, aujourdhui)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plein) Text("Spectacles, expositions et ateliers que le Pont des Arts propose aux classes, de la maternelle " +
                "au lycée.", style = MaterialTheme.typography.bodyMedium)
            if (!compact) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = niveau == null, onClick = { niveau = null }, label = { Text("Tous") })
                    NIVEAUX_SCOLAIRES.forEach { (id, nom) ->
                        FilterChip(selected = niveau == id, onClick = { niveau = id }, label = { Text(nom) })
                    }
                }
            }
            if (liste.isEmpty()) TexteBientot("Plus de rendez-vous annoncé cette année.")
            val affiches = when {
                compact -> liste.take(COMPACT)
                !plein -> liste.take(DETAILLE)
                tout -> liste
                else -> liste.take(PLEIN_PAR_DEFAUT)
            }
            affiches.forEachIndexed { i, r ->
                if (i > 0 && plein) HorizontalDivider()
                LigneMediation(r, aujourdhui, resume = !plein)
            }
            if (plein && liste.size > PLEIN_PAR_DEFAUT) {
                TextButton(onClick = { tout = !tout }) {
                    Text(if (tout) "Afficher moins" else "Tout afficher (${liste.size})")
                }
            }
            if (!compact && !plein) BoutonToutVoir("Tout le programme (${liste.size}) et les guides")
            if (plein) {
                Text(d.inscriptions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("D'après les guides des médiations ${d.annee} : le programme peut évoluer en cours d'année.",
                    style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Les guides ${d.annee}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                d.guides.forEach { g ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Ouvrir le guide") { ouvrir(g.lien) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(libelleNiveau(g.niveau), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text("PDF", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Text("Programme ${d.annee}, susceptible d'évoluer en cours d'année.",
                    style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LigneMediation(r: RendezVousScolaire, aujourdhui: LocalDate, resume: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(quandMediation(r), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(r.titre, style = MaterialTheme.typography.titleSmall, maxLines = if (resume) 2 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis)
        // Carte (compacte ou détaillée) : le type et les classes sur une ligne ; le reste en écran plein.
        if (resume) {
            Text("${r.type} · ${r.classes}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            return@Column
        }
        sousTitreMediation(r)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        seancesMediation(r, aujourdhui)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Pastille(r.type, Ton.INFO)
            if (r.aConfirmer != null) Pastille("À confirmer", Ton.NEUTRE)
            Text(r.classes, style = MaterialTheme.typography.bodySmall)
        }
        detailsMediation(r)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        r.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        r.aConfirmer?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
