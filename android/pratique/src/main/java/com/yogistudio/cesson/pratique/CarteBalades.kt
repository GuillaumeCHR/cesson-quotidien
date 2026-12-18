package com.yogistudio.cesson.pratique

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.LocalToutVoir
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant
import java.io.File

private const val NB_BALADES = 3
private const val NB_COMPACT = 2

/** La carte de Cesson en écran plein, cadrée sur une balade (son identifiant) ; fournie par l'app, qui a le fond de carte. */
val LocalCarteBalade = staticCompositionLocalOf<(@Composable (String, () -> Unit) -> Unit)?> { null }

/**
 * Balades à pied et à vélo : nom, distance, durée sans pause et départ. Écran plein : le tracé sur la carte de Cesson,
 * l'export GPX et la page officielle, avec les balades des communes voisines.
 */
@Composable
fun CarteBalades(etat: EtatModule<DonneesBalades>, modifier: Modifier = Modifier) {
    val maintenant = rememberMaintenant()
    var mode by rememberSaveable { mutableStateOf(ModeBalade.PIED) }
    CarteDonnee("Balades", Icons.AutoMirrored.Rounded.DirectionsWalk, modifier,
        (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        val balades = (etat as? EtatModule.Disponible)?.fichier?.donnees?.balades.orEmpty()
        if (balades.isEmpty()) {
            TexteBientot("Balades pas encore reçues. Tirez vers le bas pour actualiser.")
            return@CarteDonnee
        }
        val compact = LocalCompact.current
        val plein = LocalPleinEcran.current
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeBalade.entries.forEach { m ->
                    FilterChip(selected = m == mode, onClick = { mode = m }, label = { Text(m.libelle) })
                }
            }
            val choisies = balades.filter { it.mode == mode }
            if (plein) Separees(choisies) { FicheBalade(it) }
            else Separees(choisies.filter { it.commune == null }.take(if (compact) NB_COMPACT else NB_BALADES)) { LigneBalade(it) }
            BoutonToutVoir("Toutes les balades (${balades.size})")
            if (plein) Text("Durées sans pause, à titre indicatif. Le tracé peut différer du terrain : suivez le balisage sur place, et " +
                "évitez les bords de Vilaine en période de crue. Tracés : © les contributeurs d'OpenStreetMap.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Separees(balades: List<Balade>, contenu: @Composable (Balade) -> Unit) {
    Column {
        balades.forEachIndexed { i, b ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            contenu(b)
        }
    }
}

/** Nom et distance, puis durée et départ ; un appui ouvre la liste complète, où sont le tracé et l'export. */
@Composable
private fun LigneBalade(b: Balade) {
    val ouvrir = LocalToutVoir.current
    Column(
        Modifier.fillMaxWidth()
            .then(if (ouvrir != null) Modifier.clickable(role = Role.Button, onClickLabel = "Voir toutes les balades", onClick = ouvrir) else Modifier)
            .heightIn(min = 44.dp).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.nom, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(formaterKm(b.longueurKm), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text("Environ ${formaterDuree(b.dureeMin)} · ${b.depart.nom}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FicheBalade(b: Balade) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val itineraire = ouvrirItineraire()
    val carte = LocalCarteBalade.current
    var traceOuvert by rememberSaveable(b.id) { mutableStateOf(false) }
    if (traceOuvert) carte?.invoke(b.id) { traceOuvert = false }
    val gris = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(b.nom, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
            b.commune?.let { Spacer(Modifier.width(8.dp)); Pastille(it, Ton.NEUTRE) }
        }
        Text(b.resume(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        b.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text("Départ : ${b.depart.nom}", style = MaterialTheme.typography.bodySmall, color = gris)
        b.balisage?.let { Text("Balisage : ${it.lowercase()}", style = MaterialTheme.typography.bodySmall, color = gris) }
        if (b.traces.isEmpty()) Text("Tracé non publié : suivez les panneaux depuis le départ.", style = MaterialTheme.typography.bodySmall, color = gris)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (b.traces.isNotEmpty() && carte != null) OutlinedButton(onClick = { traceOuvert = true }) { Text("Voir le tracé") }
            TextButton(onClick = { itineraire(b.depart) }) { Text("Aller au départ") }
            if (b.traces.isNotEmpty()) TextButton(onClick = { exporterGpx(context, b) }) { Text("Exporter en GPX") }
            b.lien?.let { url -> TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text("Page officielle") } }
        }
    }
}

/** Écrit le GPX dans le cache de l'app, puis l'ouvre dans une app de randonnée ; sans app pour le lire, le partage. */
private fun exporterGpx(context: Context, balade: Balade) {
    val uri = runCatching {
        val dossier = File(context.cacheDir, "balades").apply { mkdirs() }
        val fichier = File(dossier, "${balade.id}.gpx").apply { writeText(balade.gpx()) }
        FileProvider.getUriForFile(context, "${context.packageName}.photos", fichier)
    }.getOrNull() ?: return
    val type = "application/gpx+xml"
    val lire = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(lire)
    } catch (_: ActivityNotFoundException) {
        val envoyer = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        envoyer.clipData = ClipData.newRawUri(balade.nom, uri) // droit de lecture et aperçu du partage
        runCatching { context.startActivity(Intent.createChooser(envoyer, "Exporter « ${balade.nom} »")) }
    }
}
