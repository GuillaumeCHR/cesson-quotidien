package com.yogistudio.cesson.pratique

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.preferences.CoordonneesSignalement

// Provisoire : appareil photo, presse-papiers et partage iOS arrivent à l'étape 6 du portage.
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
    Text("Le signalement arrive bientôt sur iPhone.", style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}
