package com.yogistudio.cesson.position

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.yogistudio.cesson.core.modele.Coord
import kotlin.time.Clock

/** Desktop : pas de GPS ; « Me localiser » place le point devant la mairie, pour essayer les tris par distance. */
@Composable
actual fun rememberDemandePosition(ageMaxS: Int): DemandePosition = remember {
    DemandePosition(enCours = false) { Position.retenir(Coord(48.1213, -1.6027), Clock.System.now()) }
}

/** Desktop : la position d'essai se donne au bouton « Les plus proches de moi ». */
@Composable
actual fun LocaliserSiAutorise() = Unit
