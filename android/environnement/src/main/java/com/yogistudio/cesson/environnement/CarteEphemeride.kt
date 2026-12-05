package com.yogistudio.cesson.environnement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.util.Locale

private val FormatJour = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)
private val FormatHeure = DateTimeFormatter.ofPattern("H'h'mm", Locale.FRANCE)

private fun heure(i: Instant) = FormatHeure.format(i.atZone(FuseauCesson))

/** « mercredi 23 décembre à 6h12 », « demain à 6h12 ». */
private fun quand(i: Instant, aujourdhui: LocalDate): String {
    val z = i.atZone(FuseauCesson)
    val jour = when (ChronoUnit.DAYS.between(aujourdhui, z.toLocalDate())) {
        0L -> "aujourd'hui"
        1L -> "demain"
        else -> FormatJour.format(z)
    }
    return "$jour à ${heure(i)}"
}

/**
 * Éphéméride : date, fête du jour, soleil (lever, coucher, durée du jour et écart avec la veille) et lune.
 * En mode détaillé : prochaine phase, lever et coucher de la lune, prochaine saison, semaine de l'année.
 * Tout est calculé sur le téléphone, sans réseau.
 */
@Composable
fun CarteEphemeride(modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    val jour = maintenant.atZone(FuseauCesson).toLocalDate()
    val e = remember(jour) { ephemeride(jour, FuseauCesson) }
    val compact = LocalCompact.current
    CarteDonnee("Éphéméride", Icons.Rounded.Today, modifier, maintenant = maintenant) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(FormatJour.format(jour).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
            val evenements = listOfNotNull(e.fete.evenement) + e.evenements + listOfNotNull(e.saisonDuJour?.nom)
            if (evenements.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    evenements.forEach { Pastille(it, Ton.INFO) }
                }
            }
            souhait(e.fete.prenoms)?.let { Ligne(Icons.Rounded.Celebration, it) }

            val s = e.soleil
            if (s.lever != null && s.coucher != null) {
                Ligne(Icons.Rounded.WbSunny, "Lever ${heure(s.lever)}, coucher ${heure(s.coucher)}",
                    s.duree?.let { d -> "Durée du jour ${formaterDuree(d)}" + (s.ecartVeille?.let { " (${formaterEcart(it)} sur la veille)" } ?: "") })
            }

            val l = e.lune
            Ligne(Icons.Rounded.NightsStay, "${l.phase.nom}, éclairée à ${l.eclairee} %",
                if (compact) null else "${l.prochaine.nom} ${quand(l.prochaineLe, jour)}")
            if (!compact && (l.lever != null || l.coucher != null)) {
                Detail(listOfNotNull(l.lever?.let { "lever ${heure(it)}" }, l.coucher?.let { "coucher ${heure(it)}" })
                    .joinToString(", ").let { "Lune : $it" })
            }

            e.changementHeure?.let { (instant, decalage) ->
                val local = instant.atZone(FuseauCesson)
                val avant = local.minusSeconds(1).hour + 1
                val apres = avant + decalage
                val dans = ChronoUnit.DAYS.between(jour, local.toLocalDate())
                val detail = when (dans) {
                    0L -> "Cette nuit, les horloges ont ${if (decalage > 0) "avancé" else "reculé"} d'une heure."
                    1L -> "Cette nuit, à ${avant}h il sera ${apres}h."
                    else -> "Dans la nuit de ${FormatJour.format(local.minusDays(1))} à " +
                        "${DateTimeFormatter.ofPattern("EEEE", Locale.FRANCE).format(local)}, à ${avant}h il sera ${apres}h."
                }
                Ligne(Icons.Rounded.Schedule, "Passage à l'heure ${if (decalage > 0) "d'été" else "d'hiver"}", detail)
            }

            if (!compact) {
                Detail("${e.prochaineSaison.nom} ${quand(e.prochaineSaison.le, jour)}")
                Detail("Semaine ${jour.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}, jour ${jour.dayOfYear} de l'année")
            }
        }
    }
}

@Composable
private fun Ligne(icone: ImageVector, texte: String, sousTexte: String? = null) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icone, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(texte, style = MaterialTheme.typography.bodyLarge)
            if (sousTexte != null) Text(sousTexte, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Detail(texte: String) {
    Text(texte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
