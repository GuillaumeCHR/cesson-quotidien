package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.formaterDistance
import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDateTime
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import com.yogistudio.cesson.core.ui.ImageServeur
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LunchDining
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.Lieu
import com.yogistudio.cesson.core.ui.BoutonToutVoir
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.LocalPleinEcran
import com.yogistudio.cesson.core.ui.Pastille
import com.yogistudio.cesson.core.ui.TexteBientot
import com.yogistudio.cesson.core.ui.Ton
import com.yogistudio.cesson.core.ui.rememberMaintenant

private val PUCE = FormatFr("EEE d")
private const val NB_LIGNES = 3
private const val NB_LIGNES_PHOTO = 2  // carte détaillée : deux camions avec photo, pour tenir dans la hauteur des cartes
private const val INSCRIPTION_HELLOTRUCKS = "https://hellotrucks.app/ajouter-un-food-truck?utm_source=cesson-app"
private const val PAGE_HELLOTRUCKS = "https://hellotrucks.app/35-cesson-sevigne?utm_source=cesson-app"

/**
 * Food trucks du jour, du plus proche au plus loin si la position est connue ; après le dernier service, ceux du
 * prochain jour. Les autres jours de la semaine par les puces, comme pour la cantine. Carte détaillée : avec la photo du
 * camion ([image], publiée par notre serveur).
 */
@Composable
fun CarteFoodTrucks(
    etat: EtatModule<DonneesFoodTrucks>,
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    modifier: Modifier = Modifier,
    image: suspend (String) -> ByteArray? = { null },
) {
    val maintenant = rememberMaintenant()
    val uri = LocalUriHandler.current
    val itineraire = ouvrirItineraire()
    val titre = "Food trucks"
    when (etat) {
        EtatModule.Absent -> CarteDonnee(titre, Icons.Rounded.LunchDining, modifier, maintenant = maintenant) {
            TexteBientot("Passages pas encore reçus. Tirez vers le bas pour actualiser.")
        }
        is EtatModule.Disponible -> {
            val ici = maintenant.atZone(FuseauCesson).toLocalDateTime()
            val aujourdhui = ici.toLocalDate()
            val journees = journeesFoodTrucks(etat.fichier.donnees, ici)
            // Par date : le choix tient quand une journée se termine et quitte la liste.
            var choisi by rememberSaveable { mutableStateOf<String?>(null) }
            CarteDonnee(titre, Icons.Rounded.LunchDining, modifier, etat.fraicheur, maintenant) {
                val compact = LocalCompact.current
                val plein = LocalPleinEcran.current
                val journee = journees.firstOrNull { it.jour.toString() == choisi } ?: journees.firstOrNull()
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
                    if (journee == null) {
                        TexteBientot("Aucun passage annoncé cette semaine.")
                        return@Column
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        journees.forEach { j ->
                            FilterChip(selected = j.jour == journee.jour, onClick = { choisi = j.jour.toString() }, label = {
                                Text(if (j.jour == aujourdhui) "Aujourd'hui" else PUCE.format(j.jour).replaceFirstChar { it.uppercase() })
                            })
                        }
                    }
                    if (journee == journees.first()) texteRienAujourdhui(etat.fichier.donnees, journee, aujourdhui)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (journee.ferie != null) {
                        Text(texteFerie(journee, aujourdhui), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { runCatching { uri.openUri(PAGE_HELLOTRUCKS) } }, contentPadding = PaddingValues(0.dp)) {
                            Text("Voir sur HelloTrucks")
                        }
                        return@Column
                    }
                    val lignes = lignesFoodTrucks(journee.services, position)
                    val nb = if (compact) NB_LIGNES else NB_LIGNES_PHOTO
                    // Le tri par distance n'a de sens qu'à partir de deux lignes (le samedi, il n'y a que le marché).
                    if (lignes.size > 1 && (!compact || position == null)) BoutonProximite(position, rechercheEnCours, onDemanderPosition)
                    Column {
                        (if (plein) lignes else lignes.take(nb)).forEachIndexed { i, l ->
                            if (i > 0 && !compact) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            LigneFoodTruck(l, ici, image, itineraire) { lien -> runCatching { uri.openUri(lien) } }
                        }
                    }
                    // L'écran plein montre toute la journée, avec les adresses et les fiches.
                    if (!plein) BoutonToutVoir(if (lignes.size > nb || lignes.any { it.marche }) "Tout voir (${journee.services.size})"
                        else "Adresse et fiche")
                    // Un seul paragraphe, pour une carte courte. Détaillée, la ligne de fraîcheur cite déjà HelloTrucks.
                    Text(
                        buildAnnotatedString {
                            append("Horaires habituels, à vérifier auprès du camion. ")
                            if (compact) append("Données HelloTrucks. ")
                            append("Votre food truck préféré n'est pas là ? ")
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                                append("Invitez-le à s'inscrire sur HelloTrucks.")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Ouvrir la page d'inscription de HelloTrucks") {
                            runCatching { uri.openUri(INSCRIPTION_HELLOTRUCKS) }
                        }.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/** Photo du camion, ou l'icône de la carte s'il n'en a pas. */
@Composable
private fun PhotoCamion(vignette: String?, image: suspend (String) -> ByteArray?) {
    if (vignette != null) ImageServeur(vignette, 88.dp, 58.dp, image)
    else Box(Modifier.size(88.dp, 58.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.LunchDining, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Un camion ; un appui ouvre l'itinéraire. Compact : deux lignes (nom et distance, horaires et lieu). Détaillé : photo,
 * toutes ses cuisines et lieu. Écran plein : l'adresse et la fiche en plus, et les camions du marché un par un.
 */
@Composable
private fun LigneFoodTruck(
    l: LigneFoodTrucks, maintenant: LocalDateTime, image: suspend (String) -> ByteArray?, itineraire: (Lieu) -> Unit, ouvrir: (String) -> Unit,
) {
    val compact = LocalCompact.current
    val plein = LocalPleinEcran.current
    val camion = l.services.first().camion
    val lignes = if (plein) Int.MAX_VALUE else 1
    val gris = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = if (compact) 0.dp else 4.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Itinéraire vers ${l.lieu.nom}") { itineraire(l.lieu) }
                .padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!compact && !l.marche) PhotoCamion(camion.vignette, image)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (l.marche) "Marché : ${l.services.size} food trucks" else camion.nom, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f), maxLines = lignes, overflow = TextOverflow.Ellipsis)
                    l.distance?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(formaterDistance(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                val cuisines = if (l.marche) emptyList() else if (compact) camion.cuisines.take(1) else camion.cuisines
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pastille(horairesLigne(l.debut, l.fin, maintenant), if (l.debut.isAfter(maintenant)) Ton.NEUTRE else Ton.OUVERT)
                    val suite = if (compact) (cuisines + l.lieu.nom).joinToString(" · ") else if (plein) "" else cuisines.joinToString(", ")
                    if (suite.isNotEmpty()) Text(suite, style = MaterialTheme.typography.bodySmall, color = gris,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                if (!compact) {
                    if (plein && cuisines.isNotEmpty()) Text(cuisines.joinToString(", "), style = MaterialTheme.typography.bodySmall,
                        maxLines = lignes, overflow = TextOverflow.Ellipsis)
                    Text(l.lieu.nom, style = MaterialTheme.typography.bodySmall, color = gris, maxLines = lignes, overflow = TextOverflow.Ellipsis)
                }
                if (plein && !l.marche) l.services.first().periodicite?.let { Text("Passage $it", style = MaterialTheme.typography.bodySmall, color = gris) }
                if (plein) l.lieu.adresse?.takeIf { it != l.lieu.nom }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = gris) }
            }
        }
        if (!plein) return@Column
        if (l.marche) l.services.forEach { s ->
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Fiche de ${s.camion.nom} sur HelloTrucks") { ouvrir(s.camion.lien) }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PhotoCamion(s.camion.vignette, image)
                Column(Modifier.weight(1f)) {
                    Text(s.camion.nom, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(listOfNotNull(horairesLigne(s.debut, s.fin, maintenant), s.periodicite).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    if (s.camion.cuisines.isNotEmpty()) Text(s.camion.cuisines.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = gris)
                }
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = { itineraire(l.lieu) }, contentPadding = PaddingValues(0.dp)) { Text("Itinéraire") }
            TextButton(onClick = { ouvrir(camion.lien) }, contentPadding = PaddingValues(0.dp)) { Text("Fiche HelloTrucks") }
        }
    }
}
