package com.yogistudio.cesson.position

import androidx.compose.runtime.Composable
import com.yogistudio.cesson.core.modele.Coord
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Position de l'utilisateur, demandée seulement quand il touche « Les plus proches de moi ». Gardée en mémoire le
 * temps de l'ouverture de l'app, jamais enregistrée ni envoyée : elle ne sert qu'à trier des listes sur le téléphone.
 */
object Position {
    val actuelle = MutableStateFlow<Coord?>(null)
}

/** État et action « Les plus proches de moi » : permission demandée au premier appui, puis localisation. */
class DemandePosition(val enCours: Boolean, val demander: () -> Unit)

@Composable
expect fun rememberDemandePosition(): DemandePosition
