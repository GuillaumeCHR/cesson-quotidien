package com.yogistudio.cesson.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.yogistudio.cesson.InfosApp
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.pratique.Balade
import com.yogistudio.cesson.pratique.Piste

// Provisoire : MapKit arrive à l'étape 6 du portage.
@Composable
actual fun VueCarte(
    epingles: List<Epingle>,
    pistes: List<Piste>,
    balade: Balade?,
    position: Coord?,
    centrage: DemandeCentrage?,
    infos: InfosApp,
    onChoisir: (Epingle) -> Unit,
    modifier: Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text("La carte arrive bientôt sur iPhone.", style = MaterialTheme.typography.bodyMedium)
    }
}
