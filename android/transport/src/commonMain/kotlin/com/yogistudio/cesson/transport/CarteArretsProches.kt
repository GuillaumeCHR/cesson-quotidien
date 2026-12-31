package com.yogistudio.cesson.transport

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.texte.encoderFormulaire
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.formaterDistance
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.formaterDepuis
import com.yogistudio.cesson.core.ui.rememberMaintenant
import kotlin.time.Clock
import kotlin.time.Instant

const val TITRE_ARRETS_PROCHES = "Arrêts à proximité"

/** Une position mesurée juste avant l'appui sur le bouton reste bonne (voir ageMaxS dans l'accueil), horloge du GPS comprise. */
private const val MARGE_POSITION_S = 90L

/** Vrai si la position a été mesurée pour cette carte, et non pour trier une autre liste dix minutes plus tôt. */
internal fun positionPourLaCarte(demandeeA: Long?, mesureeA: Instant?): Boolean =
    demandeeA != null && mesureeA != null && mesureeA.epochSecond >= demandeeA - MARGE_POSITION_S

/**
 * « Arrêts à proximité » : en déplacement, les arrêts STAR les plus proches, sur tout le réseau. Les départs du plus
 * proche s'affichent tout de suite, ceux d'un autre arrêt quand on le touche.
 *
 * La position ne sert qu'à trier les arrêts sur le téléphone, et seulement après un appui sur « Autour de moi » ; STAR
 * reçoit le nom de l'arrêt dont les départs sont affichés.
 */
@Composable
fun CarteArretsProches(
    client: ClientStar,
    lignes: DonneesLignesStar?,
    position: Coord?,
    mesureeA: Instant?,
    rechercheEnCours: Boolean,
    echec: Boolean,
    onLocaliser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var demandeeA by rememberSaveable { mutableStateOf<Long?>(null) }
    val maintenant = rememberMaintenant(intervalleMs = 15_000)
    val compact = LocalCompact.current
    val ici = position?.takeIf { positionPourLaCarte(demandeeA, mesureeA) }
    val reseau = lignes?.reseau.orEmpty()
    CarteDonnee(TITRE_ARRETS_PROCHES, Icons.Rounded.NearMe, modifier, maintenant = maintenant) {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 4.dp)) {
            if (reseau.none { it.quais.isNotEmpty() }) {
                TexteBientot("Liste des arrêts pas encore reçue. Tirez vers le bas pour actualiser.")
                return@Column
            }
            if (ici == null) {
                OutlinedButton(enabled = !rechercheEnCours, onClick = {
                    demandeeA = Clock.System.now().epochSecond
                    onLocaliser()
                }) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (rechercheEnCours) "Recherche de votre position…" else "Autour de moi")
                }
                if (echec && demandeeA != null) MessageEchec()
                Text("Votre position reste sur le téléphone. STAR reçoit seulement le nom de l'arrêt dont vous voyez les départs.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            // En tête : à un grand arrêt, les départs pousseraient ce bouton hors de vue.
            if (echec) MessageEchec()
            // Une ligne basse, touchable en entier.
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !rechercheEnCours, role = Role.Button, onClickLabel = "Actualiser ma position") { onLocaliser() }
                    .heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Position relevée ${formaterDepuis(mesureeA ?: maintenant, maintenant)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(if (rechercheEnCours) "Recherche…" else "Actualiser", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            val proches = remember(reseau, ici, compact) { arretsProches(reseau, ici, if (compact) 3 else 5) }
            if (proches.isEmpty()) {
                TexteBientot("Aucun arrêt STAR à moins de ${formaterDistance(RAYON_PROXIMITE_M)}.")
            } else {
                // Nouvelle position, nouveau plus proche : c'est lui qu'on ouvre.
                var ouvert by rememberSaveable(proches.first().arret.nom) { mutableStateOf<String?>(proches.first().arret.nom) }
                val couleurs = remember(lignes) { lignes?.couleursParLigne() ?: emptyMap() }
                Column {
                    proches.forEachIndexed { i, proche ->
                        val arret = proche.arret
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val deplie = arret.nom == ouvert
                        LigneArret(arret, proche.distance, deplie) { ouvert = if (deplie) null else arret.nom }
                        if (deplie) DepartsArret(client, proche, couleurs, maintenant)
                    }
                }
            }
            if (!compact) LegendeTempsReel()
        }
    }
}

@Composable
private fun MessageEchec() = LigneHorsConnexion("Position introuvable : vérifiez que la localisation est activée et autorisée pour l'app.")

/** Un arrêt sur une ligne : nom, lignes, distance à vol d'oiseau ; toucher montre ou cache ses départs. */
@Composable
private fun LigneArret(arret: ArretStar, distance: Double, deplie: Boolean, onToucher: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = if (deplie) "Masquer les départs" else "Voir les départs") { onToucher() }
            .heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "${arret.nom}, à ${formaterDistance(distance)}. Lignes ${arret.lignes.joinToString(", ")}"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(arret.nom, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (deplie) FontWeight.Bold else FontWeight.Normal))
            Spacer(Modifier.width(8.dp))
            // Déplié, chaque départ porte déjà sa ligne.
            Text(if (deplie) "" else arret.lignes.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.width(8.dp))
        Text(formaterDistance(distance), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(4.dp))
        Icon(if (deplie) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null,
            modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DepartsArret(client: ClientStar, proche: ArretProche, couleurs: Map<String, CouleurLigne>, maintenant: Instant) {
    val nom = proche.arret.nom
    val uri = LocalUriHandler.current
    val etat = rememberDeparts(client, nom)
    var tout by rememberSaveable(nom) { mutableStateOf(false) }
    val compact = LocalCompact.current
    val recus = etat.departs
    val directions = recus?.let { regrouper(departsUtiles(it, maintenant), if (compact) 2 else 3) }
    Column(Modifier.padding(bottom = if (compact) 2.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
        when {
            recus == null && !etat.erreur -> TexteBientot("Interrogation de STAR…")
            recus == null -> LigneHorsConnexion("Impossible de joindre STAR pour le moment.")
            directions.isNullOrEmpty() -> TexteBientot("Aucun départ annoncé dans les prochaines heures.")
            else -> {
                // Quelques départs seulement, pour que les autres arrêts restent visibles.
                val nb = if (compact) 2 else 3
                (if (tout) directions else directions.take(nb)).forEach { LigneDirection(it, couleurs[it.ligne], maintenant) }
            }
        }
        val autres = (directions?.size ?: 0) - if (compact) 2 else 3
        Row(verticalAlignment = Alignment.CenterVertically) {
            Lien("À pied, env. ${proche.minutesAPied} min", Icons.AutoMirrored.Rounded.DirectionsWalk, "Itinéraire à pied vers $nom") {
                // Sans app qui sache guider à pied : la position de l'arrêt dans l'app de cartes.
                runCatching { uri.openUri(lienAPied(proche.quai)) }.onFailure {
                    runCatching { uri.openUri("geo:${proche.quai.lat},${proche.quai.lon}?q=${proche.quai.lat},${proche.quai.lon}(${encoderFormulaire(nom)})") }
                }
            }
            Spacer(Modifier.weight(1f))
            if (autres > 0) Lien(if (tout) "Afficher moins" else if (autres == 1) "1 autre direction" else "$autres autres directions") { tout = !tout }
        }
        if (recus != null && etat.erreur) {
            LigneHorsConnexion("STAR injoignable : horaires reçus ${formaterDepuis(etat.recusA!!, maintenant)}.")
        }
    }
}

/** Texte touchable, plus bas qu'un TextButton : la carte doit rester courte. */
@Composable
private fun Lien(texte: String, icone: ImageVector? = null, description: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.clickable(role = Role.Button, onClickLabel = description) { onClick() }.heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icone != null) {
            Icon(icone, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
        }
        Text(texte, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
