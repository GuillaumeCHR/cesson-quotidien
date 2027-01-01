package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.ui.rememberAutorisationNotifications
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.transport.JOURS_OUVRES
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.transport.ZONES_PERTURBATIONS
import com.yogistudio.cesson.transport.ZONE_BRETAGNE
import com.yogistudio.cesson.transport.ZONE_PARIS
import com.yogistudio.cesson.transport.heureLisible
import com.yogistudio.cesson.transport.libelleJours
import com.yogistudio.cesson.transport.lireTrainsFavoris
import com.yogistudio.cesson.transport.trains
import com.yogistudio.cesson.transport.trainsRetour
import com.yogistudio.cesson.transport.ChoixGare
import kotlinx.coroutines.launch

private val INITIALES = listOf("L", "M", "M", "J", "V", "S", "D")
private val NOMS_JOURS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

/** Carte des trains : un seul interrupteur, pour la Bretagne et Paris à la fois. Le choix par zone est dans les Réglages. */
@Composable
fun ReglagePerturbationsTrains(app: ServicesCesson) {
    val portee = rememberCoroutineScope()
    val zones by app.preferences.zonesPerturbationsTrains.collectAsStateWithLifecycle(emptySet())
    val quoi = when (zones) {
        setOf(ZONE_BRETAGNE) -> "en Bretagne seulement"
        setOf(ZONE_PARIS) -> "vers Paris-Montparnasse seulement"
        else -> "en Bretagne et vers Paris-Montparnasse"
    }
    InterrupteurNotification(
        "Être informé des perturbations",
        "Tempête, grève, panne… $quoi : l'info trafic de la SNCF, une fois par perturbation. À vous de vérifier votre train. " +
            "Choix Bretagne ou Paris dans les Réglages.",
        zones.isNotEmpty(),
    ) { valeur -> portee.launch { app.rappels.suivrePerturbationsTrains(ZONES_PERTURBATIONS, valeur) } }
}

/** Réglages : les perturbations SNCF de Bretagne et celles vers Paris, chacune avec son interrupteur. */
@Composable
fun ReglagePerturbationsParZone(app: ServicesCesson) {
    val portee = rememberCoroutineScope()
    val zones by app.preferences.zonesPerturbationsTrains.collectAsStateWithLifecycle(emptySet())
    fun suivre(zone: String, valeur: Boolean) = portee.launch { app.rappels.suivrePerturbationsTrains(setOf(zone), valeur) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tempête, grève, panne… : l'info trafic de la SNCF, une fois par perturbation. À vous de vérifier votre train.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        InterrupteurNotification("En Bretagne", "Perturbations générales des TER BreizhGo.", ZONE_BRETAGNE in zones) { suivre(ZONE_BRETAGNE, it) }
        InterrupteurNotification("Vers Paris", "TGV entre la Bretagne et Paris-Montparnasse.", ZONE_PARIS in zones) { suivre(ZONE_PARIS, it) }
    }
}

/**
 * « Mes trains » : trains pris régulièrement à la halte, choisis parmi les horaires de la semaine. L'app prévient
 * seulement s'ils sont supprimés ou en retard de 5 min ou plus (voir AlertesTrains).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReglageTrainsFavoris(app: ServicesCesson) {
    val portee = rememberCoroutineScope()
    val json by app.preferences.trainsFavoris.collectAsStateWithLifecycle(null)
    val favoris = lireTrainsFavoris(json)
    val etat by remember(app) { app.depot.trains() }.collectAsStateWithLifecycle()
    val donnees = (etat as? EtatModule.Disponible)?.fichier?.donnees
    var edition by remember { mutableStateOf<TrainFavori?>(null) } // favori en cours de modification
    var ajout by rememberSaveable { mutableStateOf(false) }
    val notifications = rememberAutorisationNotifications()

    fun enregistrer(liste: List<TrainFavori>) = portee.launch {
        if (!notifications.autorisees()) notifications.demander()
        app.rappels.enregistrerTrainsFavoris(liste)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Le train que vous prenez souvent : l'app vous prévient s'il est supprimé ou en retard de 5 min ou plus, " +
                "dans l'heure qui précède. Rien si tout va bien. Si la SNCF change son horaire, le favori suit le train et " +
                "l'app vous le dit. Calculé sur le téléphone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        favoris.forEach { f ->
            if (edition == f) {
                EditeurTrain(donnees?.directions?.map { it.id to it.libelle }.orEmpty(), donnees?.horaires.orEmpty(), f,
                    onAnnuler = { edition = null }) { modifie ->
                    edition = null
                    enregistrer(favoris.map { if (it == f) modifie else it })
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("${heureLisible(f.heure)} vers ${f.destination}", style = MaterialTheme.typography.bodyMedium)
                        Text(libelleJours(f.jours).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val nouvelle = f.nouvelleHeure
                        val date = f.aPartirDu
                        if (nouvelle != null && date != null) {
                            Text("Nouvelle grille SNCF : ${heureLisible(nouvelle)} à partir du ${date.dayOfMonth}/${deuxChiffres(date.monthValue)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    TextButton(onClick = { edition = f; ajout = false }) { Text("Jours") }
                    IconButton(onClick = { enregistrer(favoris - f) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Retirer le train de ${heureLisible(f.heure)}")
                    }
                }
            }
        }
        when {
            ajout -> EditeurTrain(donnees?.directions?.map { it.id to it.libelle }.orEmpty(), donnees?.horaires.orEmpty(), null,
                onAnnuler = { ajout = false }) { nouveau ->
                ajout = false
                enregistrer(favoris + nouveau)
            }
            donnees == null || donnees.horaires.isEmpty() ->
                Text("Horaires des trains pas encore reçus : tirez vers le bas pour actualiser.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> OutlinedButton(onClick = { ajout = true; edition = null }) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("Ajouter un train")
            }
        }
    }
}

/** Direction, heure (parmi les départs de la semaine) et jours ; un favori existant ne change que ses jours. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditeurTrain(
    directions: List<Pair<String, String>>,
    horaires: List<com.yogistudio.cesson.transport.HoraireTrain>,
    existant: TrainFavori?,
    onAnnuler: () -> Unit,
    onValider: (TrainFavori) -> Unit,
) {
    var direction by rememberSaveable { mutableStateOf(existant?.direction ?: directions.firstOrNull()?.first) }
    var heure by rememberSaveable { mutableStateOf(existant?.heure) }
    var jours by rememberSaveable { mutableStateOf(existant?.jours ?: JOURS_OUVRES) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (existant == null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                directions.forEach { (id, libelle) ->
                    FilterChip(selected = id == direction, onClick = { direction = id; heure = null }, label = { Text(libelle) })
                }
            }
            Text("Heure de départ à Cesson", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                horaires.filter { it.direction == direction }.forEach { h ->
                    FilterChip(selected = h.heure == heure, onClick = { heure = h.heure }, label = { Text(heureLisible(h.heure) + (h.precision?.let { " · $it" } ?: "")) })
                }
            }
        } else {
            Text("${heureLisible(existant.heure)} vers ${existant.destination}", style = MaterialTheme.typography.bodyMedium)
        }
        Text("Les jours où vous le prenez", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (1..7).forEach { j ->
                FilterChip(
                    selected = j in jours,
                    onClick = { jours = if (j in jours) jours - j else (jours + j).sorted() },
                    label = { Text(INITIALES[j - 1]) },
                    modifier = Modifier.semantics { contentDescription = NOMS_JOURS[j - 1] },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val choisi = existant ?: horaires.firstOrNull { it.heure == heure && it.direction == direction }
                ?.let { TrainFavori(it.heure, it.direction, it.destination) }
            Button(enabled = choisi != null && jours.isNotEmpty(), onClick = { choisi?.let { onValider(it.copy(jours = jours)) } }) {
                Text("Enregistrer")
            }
            TextButton(onClick = onAnnuler) { Text("Annuler") }
        }
    }
}

/**
 * Gare de destination de « Mon trajet en train » (Ille-et-Vilaine, départements voisins, Paris) : la carte en montre
 * les départs vers Rennes ou Cesson au retour. Partagé par les Réglages et le guide de démarrage.
 */
@Composable
fun ReglageGareDestination(app: ServicesCesson) {
    val portee = rememberCoroutineScope()
    val retour by remember(app) { app.depot.trainsRetour() }.collectAsStateWithLifecycle()
    val donnees = (retour as? EtatModule.Disponible)?.fichier?.donnees
    val gare by app.preferences.gareDestination.collectAsStateWithLifecycle(null)
    var choix by remember { mutableStateOf(false) }
    val nom = gare?.let { g -> donnees?.gares?.firstOrNull { it.id == g }?.nom ?: "Gare choisie" }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Ma gare de destination", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(nom ?: "Facultatif : pour le retour", style = MaterialTheme.typography.bodyLarge)
        }
        OutlinedButton(onClick = { choix = true }, enabled = !donnees?.gares.isNullOrEmpty()) {
            Text(when {
                donnees == null -> "Chargement…"
                gare == null -> "Choisir"
                else -> "Changer"
            })
        }
    }
    if (choix && donnees != null) {
        ChoixGare(donnees.gares, gare, onFermer = { choix = false }) {
            portee.launch { app.preferences.enregistrerGareDestination(it) }
            choix = false
        }
    }
}
