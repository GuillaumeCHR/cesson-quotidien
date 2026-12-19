package com.yogistudio.cesson.ui

import androidx.compose.material.icons.rounded.Pool
import com.yogistudio.cesson.transport.ChoixArret
import com.yogistudio.cesson.transport.ChoixDestination
import com.yogistudio.cesson.transport.lignesStar
import androidx.compose.material.icons.rounded.Train
import com.yogistudio.cesson.rappels.ReglageGareDestination
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.pratique.CARBURANT_PAR_DEFAUT
import com.yogistudio.cesson.pratique.carburants
import com.yogistudio.cesson.pratique.carburantsProposes
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.yogistudio.cesson.rappels.ReglageRappelCollecte
import com.yogistudio.cesson.rappels.ReglageAlerteEpisodes
import com.yogistudio.cesson.rappels.ReglageAlertePollens
import com.yogistudio.cesson.rappels.ReglageAlerteQualiteAir
import com.yogistudio.cesson.rappels.ReglageAlerteVigilance
import com.yogistudio.cesson.rappels.AlertesBus
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.core.modele.JsonCesson
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.core.preferences.AFFICHAGE_CLAIR
import com.yogistudio.cesson.core.preferences.AFFICHAGE_SOMBRE
import com.yogistudio.cesson.core.preferences.AFFICHAGE_TELEPHONE
import com.yogistudio.cesson.core.ui.CarteDonnee
import kotlinx.coroutines.launch

private val CHOIX_AFFICHAGE = listOf(
    Triple(AFFICHAGE_TELEPHONE, "Comme le téléphone", "Clair ou sombre selon le réglage d'Android"),
    Triple(AFFICHAGE_CLAIR, "Clair", null),
    Triple(AFFICHAGE_SOMBRE, "Sombre", null),
)

/** Réglages de l'app. Tout reste sur le téléphone. */
@Composable
fun EcranReglages(app: CessonApp) {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    val mode by app.preferences.affichage.collectAsStateWithLifecycle(AFFICHAGE_TELEPHONE)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CarteDonnee("Affichage", Icons.Rounded.Contrast) {
            Column(Modifier.selectableGroup()) {
                CHOIX_AFFICHAGE.forEach { (id, libelle, aide) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .selectable(selected = mode == id, role = Role.RadioButton) {
                                portee.launch {
                                    app.preferences.enregistrerAffichage(id)
                                    appliquerAffichageSysteme(context, id)
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(selected = mode == id, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(libelle, style = MaterialTheme.typography.bodyLarge)
                            aide?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        val intro by app.preferences.introDemarrage.collectAsStateWithLifecycle(true)
        CarteDonnee("Démarrage", Icons.Rounded.PlayCircle) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
                    .toggleable(value = intro, role = Role.Switch) { voulu ->
                        portee.launch { app.preferences.enregistrerIntroDemarrage(voulu) }
                    }
                    .padding(vertical = 6.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Animation d'ouverture", style = MaterialTheme.typography.bodyLarge)
                    Text("Désactivée, l'app s'ouvre directement sur l'accueil",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = intro, onCheckedChange = null)
            }
        }
        val detaille by app.preferences.cartesDetaillees.collectAsStateWithLifecycle(false)
        CarteDonnee("Cartes", Icons.Rounded.ViewAgenda) {
            Column(Modifier.selectableGroup()) {
                listOf(
                    Triple(false, "Compactes", "L'essentiel d'un coup d'œil : moins de détails, moins de défilement"),
                    Triple(true, "Détaillées", "Toutes les informations, sur tous les écrans"),
                ).forEach { (valeur, libelle, aide) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .selectable(selected = detaille == valeur, role = Role.RadioButton) {
                                portee.launch { app.preferences.enregistrerCartesDetaillees(valeur) }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(selected = detaille == valeur, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(libelle, style = MaterialTheme.typography.bodyLarge)
                            Text(aide, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        CarteDonnee("Widget", Icons.Rounded.Widgets) { com.yogistudio.cesson.widget.ReglageWidget(app) }
        CarteNotifications(app)
        CarteMonArretReglage(app)
        CarteMonTrajetTrain(app)
        CarteMonCarburant(app)
        CarteDonnee("Mes équipements", Icons.Rounded.Pool) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Équipements affichés dans la carte Équipements de l'onglet Sortir.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ReglageEquipements(app)
            }
        }
    }
}

/**
 * Android 12+ : le choix est aussi confié au système, pour que l'écran de démarrage et les fenêtres de l'app
 * (avant même que Compose ne dessine) suivent le même thème. Avant Android 12, seul l'affichage de l'app suit.
 */
fun appliquerAffichageSysteme(context: Context, mode: String) {
    if (Build.VERSION.SDK_INT < 31) return
    val uiMode = context.getSystemService(UiModeManager::class.java) ?: return
    uiMode.setApplicationNightMode(
        when (mode) {
            AFFICHAGE_CLAIR -> UiModeManager.MODE_NIGHT_NO
            AFFICHAGE_SOMBRE -> UiModeManager.MODE_NIGHT_YES
            else -> UiModeManager.MODE_NIGHT_AUTO
        },
    )
}

/**
 * Les notifications de l'app, calculées sur le téléphone : météo du matin, rappel de collecte la veille, vigilance météo, trains
 * favoris, favoris (spectacles, matchs de handball, séances de cinéma, animations de la médiathèque), qualité de l'air, pollens et épisodes de pollution. L'alerte de passage du bus n'est pas ici : elle s'arme ligne par ligne sur la carte « Mon trajet réseau Star ».
 */
@Composable
private fun CarteNotifications(app: CessonApp) {
    CarteDonnee("Notifications", Icons.Rounded.NotificationsActive) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Météo du matin", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            com.yogistudio.cesson.rappels.ReglageMeteoMatin(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Sortir la poubelle", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ReglageRappelCollecte(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Vigilance météo", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ReglageAlerteVigilance(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Mes trains", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            com.yogistudio.cesson.rappels.ReglageTrainsFavoris(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Mes favoris", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            com.yogistudio.cesson.rappels.ReglageRappelsFavoris(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Qualité de l'air", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ReglageAlerteQualiteAir(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Pollens", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ReglageAlertePollens(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Épisodes de pollution", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            ReglageAlerteEpisodes(app)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Maladies virales", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            com.yogistudio.cesson.rappels.ReglageAlerteMaladiesVirales(app)
        }
    }
}

/** Carburant affiché par défaut sur la carte des prix (le choisir sur la carte le change aussi). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarteMonCarburant(app: CessonApp) {
    val portee = rememberCoroutineScope()
    val carburants by remember(app) { app.depot.carburants() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val proposes = (carburants as? EtatModule.Disponible)?.fichier?.donnees?.let(::carburantsProposes).orEmpty()
    val suivi by app.preferences.carburantSuivi.collectAsStateWithLifecycle(null)
    CarteDonnee("Mon carburant", Icons.Rounded.LocalGasStation) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Carburant affiché par défaut sur la carte des prix.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (proposes.isEmpty()) Text("Liste des carburants pas encore reçue.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                proposes.forEach { (code, nom) ->
                    FilterChip(selected = code == (suivi ?: CARBURANT_PAR_DEFAUT),
                        onClick = { portee.launch { app.preferences.enregistrerCarburant(code) } }, label = { Text(nom) })
                }
            }
        }
    }
}

/** Gare de destination de « Mon trajet en train » : celle des départs du retour. */
@Composable
private fun CarteMonTrajetTrain(app: CessonApp) {
    CarteDonnee("Mon trajet en train", Icons.Rounded.Train) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Votre trajet habituel : la carte « Mon trajet en train » montre les trains de la halte de Cesson à " +
                "l'aller, et ceux de votre gare de destination au retour, vers Rennes ou Cesson uniquement.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ReglageGareDestination(app)
        }
    }
}

/** Mon arrêt, ma destination et ma ligne préférée : ceux de la carte « Mon trajet réseau Star » et de ses alertes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarteMonArretReglage(app: CessonApp) {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    val lignes by remember(app) { app.depot.lignesStar() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val donnees = (lignes as? EtatModule.Disponible)?.fichier?.donnees
    val arret by app.preferences.arretSuivi.collectAsStateWithLifecycle(null)
    val alerteJson by app.preferences.alerteBus.collectAsStateWithLifecycle(null)
    val lignePreferee by app.preferences.lignePreferee.collectAsStateWithLifecycle(null)
    val destination by app.preferences.destinationSuivie.collectAsStateWithLifecycle(null)
    var choix by remember { mutableStateOf(false) }
    var choixDestination by remember { mutableStateOf(false) }
    CarteDonnee("Mon trajet réseau Star", Icons.Rounded.DirectionsBus) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Votre trajet habituel : la carte « Mon trajet réseau Star » montre les bus et métros en approche de " +
                "votre arrêt à Cesson à l'aller, et de votre destination au retour, avec les alertes de passage.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Mon arrêt, à Cesson", style = MaterialTheme.typography.titleSmall)
            Text(arret ?: "Aucun arrêt choisi", style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { choix = true }, enabled = donnees != null) {
                Text(when {
                    donnees == null -> "Liste des arrêts en cours de chargement…"
                    arret == null -> "Choisir mon arrêt"
                    else -> "Changer mon arrêt"
                })
            }
            val desservies = donnees?.arrets?.firstOrNull { it.nom == arret }?.lignes.orEmpty()
            if (desservies.isNotEmpty()) {
                Text("Ma ligne préférée", style = MaterialTheme.typography.titleSmall)
                Text("Affichée en premier sur la carte, avant les autres lignes.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = lignePreferee == null || lignePreferee !in desservies,
                        onClick = { portee.launch { app.preferences.enregistrerLignePreferee(null) } }, label = { Text("Aucune") })
                    desservies.forEach { l ->
                        FilterChip(selected = l == lignePreferee,
                            onClick = { portee.launch { app.preferences.enregistrerLignePreferee(l) } }, label = { Text(l) })
                    }
                }
            }
            Text("Ma destination, sur tout le réseau STAR", style = MaterialTheme.typography.titleSmall)
            Text("Facultatif : la carte propose alors « Aller » et « Retour ».",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(destination ?: "Aucun : tous les départs", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { choixDestination = true }, enabled = !donnees?.reseau.isNullOrEmpty()) {
                    Text(if (destination == null) "Choisir ma destination" else "Changer de destination")
                }
                if (destination != null) TextButton(onClick = { portee.launch { app.preferences.enregistrerDestination(null) } }) {
                    Text("Retirer")
                }
            }
        }
    }
    if (choixDestination && donnees != null) {
        ChoixDestination(donnees, destination, onFermer = { choixDestination = false }) {
            portee.launch { app.preferences.enregistrerDestination(it) }
            choixDestination = false
        }
    }
    if (choix && donnees != null) {
        ChoixArret(donnees.arrets, donnees, actuel = arret, onFermer = { choix = false }) { nouveau ->
            portee.launch {
                app.preferences.enregistrerArret(nouveau)
                // Une alerte armée sur l'ancien arrêt n'a plus de sens.
                val alerte = alerteJson?.let { runCatching { JsonCesson.decodeFromString(AlerteBus.serializer(), it) }.getOrNull() }
                if (alerte != null && alerte.arret != nouveau) AlertesBus.annuler(context)
            }
            choix = false
        }
    }
}
