package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.texte.encoderFormulaire
import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val TITRE = "Travaux et rues fermées"
/** En compact, les chantiers à venir ne sont montrés que s'ils commencent dans ce délai. */
private const val JOURS_A_VENIR_COMPACT = 3L

/**
 * Travaux sur la voirie de Cesson (Rennes Métropole), en cours et à venir dans les 30 jours : rues barrées,
 * circulation alternée, voies rétrécies. Toucher un chantier l'ouvre dans l'application de cartes.
 * En compact : le lieu, la gêne (« Secteur à éviter »…) et la raison des chantiers gênants du jour et des 3 prochains jours.
 */
@Composable
fun CarteTravaux(etat: EtatModule<DonneesTravaux>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    when (etat) {
        EtatModule.Absent -> CarteDonnee(TITRE, Icons.Rounded.Construction, modifier, maintenant = maintenant) {
            TexteBientot("Travaux pas encore reçus.")
        }
        is EtatModule.Disponible -> CarteDonnee(TITRE, Icons.Rounded.Construction, modifier, etat.fraicheur, maintenant) {
            val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
            ContenuTravaux(vueTravaux(etat.fichier.donnees, aujourdhui), aujourdhui)
        }
    }
}

@Composable
private fun ContenuTravaux(vue: VueTravaux, aujourdhui: LocalDate) {
    val compact = LocalCompact.current
    val uri = LocalUriHandler.current
    val enCours = if (compact) vue.enCours.filter { it.notable() } else vue.enCours
    val aVenir = if (compact) vue.aVenir.filter { it.notable() && !it.debut.isAfter(aujourdhui.plusDays(JOURS_A_VENIR_COMPACT)) }
    else vue.aVenir
    val caches = vue.enCours.size + vue.aVenir.size - enCours.size - aVenir.size
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        Text(resumeTravaux(vue.enCours), style = MaterialTheme.typography.bodyMedium)
        if (enCours.isNotEmpty()) {
            if (!compact) Titre("En ce moment")
            enCours.forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LigneChantier(c, aujourdhui)
            }
        }
        if (aVenir.isNotEmpty()) {
            Titre(if (compact) "Dans les prochains jours" else "À venir")
            aVenir.forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LigneChantier(c, aujourdhui)
            }
        }
        if (compact && caches > 0) {
            Text(if (caches == 1) "Et 1 chantier de moindre gêne ou plus lointain, en cartes détaillées."
                else "Et $caches chantiers de moindre gêne ou plus lointains, en cartes détaillées.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!compact) {
            TextButton(onClick = { runCatching { uri.openUri(URL_PLAN_TRAVAUX) } }) {
                Text("Plan des travaux de la Métropole")
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun Titre(texte: String) {
    Text(texte, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun LigneChantier(c: Chantier, aujourdhui: LocalDate) {
    val uri = LocalUriHandler.current
    val compact = LocalCompact.current
    val surCarte = if (c.lat != null && c.lon != null) Modifier.clickable(role = Role.Button, onClickLabel = "Voir sur une carte") {
        runCatching { uri.openUri("geo:${c.lat},${c.lon}?q=${c.lat},${c.lon}(${encoderFormulaire(c.lieu)})") }
    } else Modifier
    Column(surCarte.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(c.lieu, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = if (compact) 1 else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            c.gene.libelle()?.let {
                Spacer(Modifier.width(8.dp))
                Pastille(it, if (c.gene == Gene.A_EVITER) Ton.FERME else Ton.ALERTE)
            }
        }
        // Compact : le lieu, la gêne et la raison (« Travaux sur voirie ») ; mesures et période en cartes détaillées.
        if (!compact) {
            val mesures = c.mesures.joinToString(" · ")
            Text(listOf(mesures, periode(c, aujourdhui)).filter { it.isNotBlank() }.joinToString(", "),
                style = MaterialTheme.typography.bodySmall)
        }
        listOfNotNull(c.nature, "De nuit".takeIf { c.nuit && !compact }).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
    }
}
