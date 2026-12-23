package com.yogistudio.cesson.ui

import androidx.compose.foundation.background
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

/** Desktop : pas de fond de carte ; filtres, fiches et bouton restent essayables par-dessus. */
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
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
        Text("Fond de carte : sur téléphone seulement (${epingles.size} épingles, ${pistes.size} pistes).", style = MaterialTheme.typography.bodyMedium)
    }
}
