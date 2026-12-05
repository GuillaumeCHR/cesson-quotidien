package com.yogistudio.cesson.eau

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val TITRE = "Eau du robinet"
private val FormatJour = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)
private fun jour(d: LocalDate) = FormatJour.format(d).replace(Regex("^1 "), "1er ")

/**
 * Qualité de l'eau du robinet : contrôle sanitaire de l'ARS sur les deux réseaux qui desservent Cesson (nord et sud).
 * Pour chacun : conformité et date du dernier prélèvement ; en mode détaillé, la conclusion de l'ARS telle quelle, le
 * bilan des 12 derniers mois et les mesures (nitrates, dureté, chlore, pesticides, PFAS, chlorates). Une non-conformité
 * s'affiche toujours avec la conclusion de l'ARS, même en compact.
 */
@Composable
fun CarteEauPotable(etat: EtatModule<DonneesEauPotable>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    when (etat) {
        EtatModule.Absent -> CarteDonnee(TITRE, Icons.Rounded.LocalDrink, modifier, maintenant = maintenant) {
            TexteBientot("Résultats du contrôle sanitaire pas encore reçus. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            val compact = LocalCompact.current
            CarteDonnee(TITRE, Icons.Rounded.LocalDrink, modifier, etat.fraicheur, maintenant) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    d.secteurs.forEachIndexed { i, s ->
                        if (i > 0 && !compact) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Secteur(s, compact)
                    }
                    if (compact) return@Column
                    Text("Votre secteur dépend de votre adresse. Les mesures sont celles de la dernière analyse de chaque " +
                        "paramètre ; « limite » est la limite de qualité réglementaire.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    d.lien?.let { l ->
                        TextButton(onClick = { runCatching { uri.openUri(l) } }) { Text("Résultats du contrôle sanitaire") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Secteur(s: SecteurEau, compact: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(s.titre(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            if (s.conforme) Pastille("Conforme", Ton.OUVERT) else Pastille("Non conforme", Ton.FERME)
            Text("analyse du ${jour(s.dernierPrelevement)}" + (s.lieuPrelevement?.let { " à $it" } ?: ""), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // La conclusion de l'ARS : toujours en cas de non-conformité, sinon en mode détaillé.
        if (!s.conforme || !compact) {
            Text(s.conclusion, style = MaterialTheme.typography.bodyMedium)
        }
        if (compact) return@Column
        Text(s.bilan(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        s.mesures.forEach { LigneMesure(it) }
    }
}

@Composable
private fun LigneMesure(m: MesureEau) {
    val precision = when {
        m.code == "durete" && m.nombre != null -> qualifierDurete(m.nombre)
        m.limite != null -> "limite ${m.limite}"
        else -> null
    }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(m.nom, style = MaterialTheme.typography.bodyMedium)
            Text(listOfNotNull(precision, jour(m.date)).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(m.valeur, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
