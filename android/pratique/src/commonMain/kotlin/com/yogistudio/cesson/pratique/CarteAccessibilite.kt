package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.formaterDistance
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Accessible
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.rememberMaintenant

private const val NB_LIEUX = 5

/**
 * Accessibilité des lieux recevant du public (acceslibre) : chercher un lieu, ou parcourir par famille,
 * services publics en tête. Chaque ligne se déplie sur le détail de la fiche, l'itinéraire et la fiche complète.
 * Sur la carte, 3 lieux (compacte) ou 5 (détaillée) sur une ligne chacun ; « Tous les lieux » ouvre l'écran plein.
 */
@Composable
fun CarteAccessibilite(
    etat: EtatModule<DonneesAccessibilite>,
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val maintenant = rememberMaintenant()
    CarteDonnee("Accessibilité des lieux", Icons.Rounded.Accessible, modifier,
        (etat as? EtatModule.Disponible)?.fraicheur, maintenant) {
        when (etat) {
            EtatModule.Absent -> TexteBientot("Liste pas encore reçue. Tirez vers le bas pour actualiser.")
            is EtatModule.Disponible -> {
                // Lu ici, dans la carte : l'écran plein fournit son propre mode (détaillé).
                ContenuAccessibilite(etat.fichier.donnees.etablissements, position, rechercheEnCours, onDemanderPosition,
                    LocalCompact.current)
            }
        }
    }
}

@Composable
private fun ContenuAccessibilite(
    tous: List<Etablissement>,
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    compact: Boolean,
) {
    var recherche by rememberSaveable { mutableStateOf("") }
    var famille by rememberSaveable { mutableStateOf(FamilleLieu.Tous) }
    var tout by rememberSaveable { mutableStateOf(false) }
    var ouvert by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val filtres = remember(tous, recherche, famille) { filtrerEtablissements(tous, recherche, famille) }
    val liste = remember(filtres, position) { parProximite(filtres, position) { it.lieu } }
    // Compact : 3 lieux tant qu'on ne cherche rien, comme les autres cartes ; la recherche reste toujours là.
    val plein = LocalPleinEcran.current
    val replie = if (compact && recherche.isBlank()) 3 else if (plein) NB_LIEUX else 3
    val nb = if (tout && plein) liste.size else replie

    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (plein) Text("Entrée, stationnement, accueil, sanitaires : ce que disent les fiches acceslibre, remplies par les " +
            "établissements et par des contributeurs.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = recherche,
            onValueChange = { recherche = it; tout = false },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = if (compact) null else ({ Text("Chercher un lieu") }),
            placeholder = { Text(if (compact) "Chercher parmi ${tous.size} lieux" else "Mairie, piscine, boulangerie…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (recherche.isNotEmpty()) ({
                IconButton(onClick = { recherche = "" }) { Icon(Icons.Rounded.Close, contentDescription = "Effacer la recherche") }
            }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        if (!compact) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FamilleLieu.entries.forEach { f ->
                    FilterChip(selected = f == famille, onClick = { famille = f; tout = false }, label = { Text(f.libelle) })
                }
            }
            BoutonProximite(position, rechercheEnCours, onDemanderPosition)
        }
        if (liste.isEmpty()) {
            TexteBientot(if (recherche.isNotBlank()) "Aucun lieu trouvé pour « ${recherche.trim()} »." else "Aucun lieu dans cette catégorie.")
        }
        liste.take(nb).forEachIndexed { i, (e, dist) ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LigneEtablissement(e, dist, ouvert == e.lieu.id, uneLigne = !plein) { ouvert = if (ouvert == e.lieu.id) null else e.lieu.id }
        }
        if (liste.size > replie) {
            // Carte : « Tout voir » ouvre l'écran plein ; là, la liste s'allonge sur place.
            if (plein) TextButton(onClick = { tout = !tout }) {
                Text(if (tout) "Afficher moins" else "Tous les lieux (${liste.size})")
            } else BoutonToutVoir("Tous les lieux (${liste.size})")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LigneEtablissement(e: Etablissement, distance: Double?, deplie: Boolean, uneLigne: Boolean, onBasculer: () -> Unit) {
    val uri = LocalUriHandler.current
    val itineraire = ouvrirItineraire()
    val pastilles = e.acces.pastilles()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (deplie) "Masquer le détail" else "Voir le détail", onClick = onBasculer)
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = listOfNotNull(e.lieu.nom, distance?.let { "à ${formaterDistance(it)}" }, e.activite,
                        e.lieu.adresse, pastilles.joinToString(", ") { it.first }).joinToString(", ")
                    stateDescription = if (deplie) "Détail affiché" else "Détail masqué"
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Sur la carte (compacte ou détaillée), une ligne par lieu (nom, distance, accès à l'entrée), comme les
            // défibrillateurs ; le reste s'affiche en touchant le lieu. En écran plein, l'activité, l'adresse et les accès.
            val uneLigne = uneLigne && !deplie
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.lieu.nom, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                    maxLines = if (uneLigne) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                distance?.let {
                    Text(formaterDistance(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                }
                if (uneLigne) pastilles.firstOrNull()?.let { (t, ton) -> Pastille(t, ton); Spacer(Modifier.width(4.dp)) }
                Icon(if (deplie) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!uneLigne) listOfNotNull(e.activite, e.lieu.adresse).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!uneLigne) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pastilles.forEach { (t, ton) -> Pastille(t, ton) }
            }
        }
        if (deplie) {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val details = e.details()
                if (details.none { it.first != "Fiche" }) {
                    Text("La fiche ne décrit pas encore l'accessibilité de ce lieu.", style = MaterialTheme.typography.bodyMedium)
                }
                details.forEach { (titre, texte) ->
                    // « Entrée : de plain-pied… » sur la même ligne, plutôt qu'un intitulé seul au-dessus.
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(titre) }
                        append(" : ")
                        append(texte)
                    }, style = MaterialTheme.typography.bodyMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (e.lieu.coord != null) {
                        OutlinedButton(onClick = { itineraire(e.lieu) }) {
                            Icon(Icons.Rounded.Directions, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Itinéraire")
                        }
                    }
                    e.lieu.url?.let { url ->
                        OutlinedButton(onClick = { runCatching { uri.openUri(url) } }) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Fiche acceslibre")
                        }
                    }
                }
                Text("Une information manque ou a changé ? Elle se complète sur la fiche acceslibre, ouverte à tous.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
