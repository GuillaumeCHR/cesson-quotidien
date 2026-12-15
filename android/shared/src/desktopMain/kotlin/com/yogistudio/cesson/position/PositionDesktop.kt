package com.yogistudio.cesson.position

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yogistudio.cesson.core.modele.Coord

/** Desktop : pas de GPS ; « Me localiser » place le point devant la mairie, pour essayer les tris par distance. */
@Composable
actual fun rememberDemandePosition(): DemandePosition = remember {
    DemandePosition(enCours = false) { Position.actuelle.value = Coord(48.1213, -1.6027) }
}

/** Desktop : la position d'essai se donne au bouton « Les plus proches de moi ». */
@Composable
actual fun LocaliserSiAutorise() = Unit
