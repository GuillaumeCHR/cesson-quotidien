package com.yogistudio.cesson.transport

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
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.net.URLEncoder
import java.time.LocalDate

private const val TITRE = "Travaux et rues fermées"
/** En compact, les chantiers à venir ne sont montrés que s'ils commencent dans ce délai. */
private const val JOURS_A_VENIR_COMPACT = 3L
/** En détaillé (hors écran plein) : les chantiers gênants de la semaine, à venir compris. */
private const val JOURS_A_VENIR_DETAILLE = 7L
private const val CHANTIERS_DETAILLE = 4

/**
 * Travaux sur la voirie de Cesson (Rennes Métropole), en cours et à venir dans les 30 jours : rues barrées,
 * circulation alternée, voies rétrécies. Toucher un chantier l'ouvre dans l'application de cartes.
 * En compact : le lieu, la gêne (« Secteur à éviter »…) et la raison des chantiers gênants du jour et des 3 prochains jours.
 * En détaillé : ceux de la semaine, une ligne de plus (période, mesures) ; « Tous les chantiers » ouvre l'écran plein.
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
    val plein = LocalPleinEcran.current
    val uri = LocalUriHandler.current
    // Carte : les chantiers gênants seulement (3 jours en compact, 7 en détaillé) ; écran plein : tous, sur 30 jours.
    val horizon = if (compact) JOURS_A_VENIR_COMPACT else JOURS_A_VENIR_DETAILLE
    // Détaillé : 4 chantiers au plus (ceux en cours d'abord).
    val max = if (plein) Int.MAX_VALUE else if (compact) Int.MAX_VALUE else CHANTIERS_DETAILLE
    val enCours = (if (plein) vue.enCours else vue.enCours.filter { it.notable() }).take(max)
    val aVenir = (if (plein) vue.aVenir else vue.aVenir.filter { it.notable() && !it.debut.isAfter(aujourdhui.plusDays(horizon)) })
        .take((max - enCours.size).coerceAtLeast(0))
    val caches = vue.enCours.size + vue.aVenir.size - enCours.size - aVenir.size
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        Text(resumeTravaux(vue.enCours), style = MaterialTheme.typography.bodyMedium)
        if (enCours.isNotEmpty()) {
            if (plein) Titre("En ce moment")
            enCours.forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LigneChantier(c, aujourdhui)
            }
        }
        if (aVenir.isNotEmpty()) {
            Titre(if (plein) "À venir" else "Dans les prochains jours")
            aVenir.forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LigneChantier(c, aujourdhui)
            }
        }
        if (!plein && caches > 0) {
            BoutonToutVoir(if (caches == 1) "Et 1 chantier de moindre gêne ou plus lointain"
                else "Tous les chantiers (${vue.enCours.size + vue.aVenir.size})")
        }
        if (plein) {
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
    val plein = LocalPleinEcran.current
    val surCarte = if (c.lat != null && c.lon != null) Modifier.clickable(role = Role.Button, onClickLabel = "Voir sur une carte") {
        runCatching { uri.openUri("geo:${c.lat},${c.lon}?q=${c.lat},${c.lon}(${URLEncoder.encode(c.lieu, "UTF-8")})") }
    } else Modifier
    Column(surCarte.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Text(c.lieu, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = if (plein) 3 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            c.gene.libelle()?.let {
                Spacer(Modifier.width(8.dp))
                Pastille(it, if (c.gene == Gene.A_EVITER) Ton.FERME else Ton.ALERTE)
            }
        }
        // Compact : le lieu, la gêne et la raison (« Travaux sur voirie »). Détaillé : la période et les mesures sur la
        // même ligne. Écran plein : tout, sur plusieurs lignes au besoin.
        when {
            compact -> c.nature?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            else -> Text(
                listOfNotNull(periode(c, aujourdhui).ifBlank { null }, c.mesures.joinToString(" · ").ifBlank { null },
                    c.nature, "de nuit".takeIf { c.nuit }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (plein) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
