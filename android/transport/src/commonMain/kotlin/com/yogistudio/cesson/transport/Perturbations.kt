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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import kotlinx.serialization.Serializable

/**
 * Perturbation générale du trafic SNCF (tempête, grève…), telle que la SNCF l'écrit : à chacun de voir si son train est
 * concerné. [episode] : date et zone, fixées par le serveur ; une seule notification pour chacun.
 */
@Serializable
data class PerturbationTrains(
    val zone: String,
    val libelle: String,
    /** « Tempête : trains perturbés en Bretagne ». */
    val resume: String,
    val titre: String,
    val texte: String = "",
    val episode: String,
    val url: String? = null,
)

data class NotificationPerturbation(val cle: String, val titre: String, val texte: String)

const val ZONE_BRETAGNE = "bretagne"
const val ZONE_PARIS = "paris"
val ZONES_PERTURBATIONS: Set<String> = setOf(ZONE_BRETAGNE, ZONE_PARIS)

/** Une notification par épisode pas encore annoncé ([deja] : leurs clés) des [zones] suivies, avec le texte de la SNCF. */
fun notificationsPerturbations(d: DonneesTrains, zones: Set<String>, deja: Set<String>): List<NotificationPerturbation> =
    d.perturbations.filter { it.zone in zones && it.episode !in deja }.map {
        NotificationPerturbation(it.episode, it.resume, listOf(it.titre, it.texte).filter(String::isNotBlank).joinToString("\n"))
    }

/** Android relit l'info trafic toutes les heures, de 6h20 à 22h20 (sur iPhone, le serveur réveille l'app). */
val CONTROLES_PERTURBATIONS: List<LocalTime> = (6..22).map { LocalTime(it, 20) }

fun prochainControlePerturbations(maintenant: Instant): Instant {
    val jour = maintenant.atZone(FuseauCesson).toLocalDate()
    return listOf(jour, jour.plusDays(1)).flatMap { j -> CONTROLES_PERTURBATIONS.map { j.atTime(it).atZone(FuseauCesson).toInstant() } }
        .first { it.isAfter(maintenant) }
}

/** Une seule ligne pour toutes les perturbations ; la toucher déplie les messages de la SNCF. */
@Composable
internal fun BandeauPerturbations(resume: String, perturbations: List<PerturbationTrains>) {
    val uri = LocalUriHandler.current
    var ouvert by rememberSaveable(resume) { mutableStateOf(false) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (ouvert) "Réduire" else "Lire l'info trafic de la SNCF") { ouvert = !ouvert }
                .padding(vertical = 4.dp),
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text(resume, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            Icon(if (ouvert) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null,
                modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
        }
        if (ouvert) Column(Modifier.padding(start = 26.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            perturbations.forEach { p ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Info trafic SNCF, ${p.libelle}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(p.titre, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                    if (p.texte.isNotBlank()) Text(p.texte, style = MaterialTheme.typography.bodySmall)
                    p.url?.let { url ->
                        TextButton(onClick = { runCatching { uri.openUri(url) } }) {
                            Text("Vérifier mon train")
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}
