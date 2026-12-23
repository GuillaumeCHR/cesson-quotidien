package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.ui.ImageServeur
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Diversity3
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val TITRE = "Associations"
private const val NB_REPLIE = 3
private const val NB_REPLIE_COMPACT = 3

/**
 * Annuaire des associations de la Ville : une entrée par association, ses activités et ses publics (pastilles), sa
 * présentation et son site en dépliant. Ni contact, ni téléphone, ni courriel : pour les joindre, leur site ou
 * l'annuaire de la Ville.
 */
@Composable
fun CarteAssociations(etat: EtatModule<DonneesAssociations>, modifier: Modifier = Modifier, logo: suspend (String) -> ByteArray? = { null }) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    when (etat) {
        EtatModule.Absent -> CarteDonnee(TITRE, Icons.Rounded.Diversity3, modifier, maintenant = maintenant) {
            TexteBientot("Annuaire pas encore reçu. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val d = etat.fichier.donnees
            CarteDonnee(TITRE, Icons.Rounded.Diversity3, modifier, etat.fraicheur, maintenant) {
                Annuaire(d, LocalCompact.current, logo)
                if (LocalPleinEcran.current) {
                    Text("Pour joindre une association : son site, ou ses coordonnées dans l'annuaire de la Ville.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { runCatching { uri.openUri(d.annuaire) } }) { Text("Annuaire de la Ville") }
                }
            }
        }
    }
}

@Composable
private fun Annuaire(d: DonneesAssociations, compact: Boolean, logo: suspend (String) -> ByteArray?) {
    var recherche by rememberSaveable { mutableStateOf("") }
    var public by rememberSaveable { mutableStateOf<String?>(null) }
    var tout by rememberSaveable { mutableStateOf(false) }
    var ouverte by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val liste = remember(d, recherche, public) { filtrerAssociations(d.associations, recherche, public) }
    val plein = LocalPleinEcran.current
    val replie = if (recherche.isNotBlank() && plein) liste.size else if (compact) NB_REPLIE_COMPACT else NB_REPLIE
    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = recherche,
            onValueChange = { recherche = it; tout = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Danse, judo, musique…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (recherche.isNotEmpty()) ({
                IconButton(onClick = { recherche = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Effacer la recherche") }
            }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = public == null, onClick = { public = null; tout = false }, label = { Text("Tous") })
            d.publics.forEach { p ->
                FilterChip(selected = public == p, onClick = { public = if (public == p) null else p; tout = false },
                    label = { Text(libellePublic(p)) })
            }
        }
        if (liste.isEmpty()) {
            TexteBientot(if (recherche.isNotBlank()) "Aucune association trouvée pour « ${recherche.trim()} ». " +
                "L'annuaire de la Ville ne liste que les associations qui s'y sont inscrites." else "Aucune association pour ce public.")
        }
        liste.take(if (tout && plein) liste.size else replie).forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LigneAssociation(a, ouverte == a.id, compact, resume = !plein, logo) { ouverte = if (ouverte == a.id) null else a.id }
        }
        if (liste.size > replie) {
            if (plein) TextButton(onClick = { tout = !tout }) { Text(if (tout) "Afficher moins" else "Toutes les associations (${liste.size})") }
            else BoutonToutVoir("Toutes les associations (${liste.size})")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LigneAssociation(a: Association, depliee: Boolean, compact: Boolean, resume: Boolean, logo: suspend (String) -> ByteArray?, onBasculer: () -> Unit) {
    val uri = LocalUriHandler.current
    val taille = if (compact) 36.dp else 44.dp
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (depliee) "Masquer la présentation" else "Voir la présentation", onClick = onBasculer)
                .padding(vertical = 6.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = listOf(a.nom, libelleActivites(a), a.publics.joinToString(", ") { libellePublic(it) }).joinToString(", ")
                    stateDescription = if (depliee) "Présentation affichée" else "Présentation masquée"
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (a.logo != null) ImageServeur(a.logo, taille, taille, logo, entiere = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(a.nom, style = MaterialTheme.typography.titleSmall, maxLines = if (resume) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis)
                // Sur la carte : activités et publics sur une même ligne ; en écran plein, les publics en pastilles.
                Text(if (resume) (listOf(libelleActivites(a)) + a.publics.map { libellePublic(it) }).joinToString(" · ")
                    else libelleActivites(a), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (resume) 1 else 2, overflow = TextOverflow.Ellipsis)
                if (!resume) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    a.publics.forEach { Pastille(libellePublic(it), Ton.NEUTRE) }
                }
            }
            Icon(if (depliee) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (depliee) {
            a.presentation?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                ?: Text("Pas de présentation dans l'annuaire.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            a.site?.let { site -> TextButton(onClick = { runCatching { uri.openUri(site) } }) { Text("Site de l'association") } }
        }
    }
}
