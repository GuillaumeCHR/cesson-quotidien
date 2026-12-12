package com.yogistudio.cesson.pratique

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.preferences.CoordonneesSignalement

// Desktop (mise au point de l'interface) : pas d'appareil photo, la carte se résume à un mot.
@Composable
actual fun CarteSignalement(
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    envoi: EnvoiSignalement,
    coordonnees: CoordonneesSignalement?,
    retenirCoordonnees: suspend (CoordonneesSignalement?) -> Unit,
    modifier: Modifier,
) {
    Text("Signalement : sur téléphone seulement.", style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}
