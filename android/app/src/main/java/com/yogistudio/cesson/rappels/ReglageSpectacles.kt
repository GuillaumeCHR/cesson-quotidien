package com.yogistudio.cesson.rappels

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.CessonApp
import kotlinx.coroutines.launch

/**
 * Notifications des favoris, en un seul réglage : spectacles et matchs (la veille à 18h et 1 h avant, annulation d'un
 * spectacle), séances de cinéma et animations de la médiathèque (1 h avant). Les éteindre garde les étoiles.
 */
@Composable
fun ReglageRappelsFavoris(app: CessonApp) {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    val actif by app.preferences.rappelsFavorisActifs.collectAsStateWithLifecycle(true)
    InterrupteurNotification(
        "Me prévenir pour mes favoris",
        "Spectacles et matchs de handball étoilés : la veille à 18h et 1 h avant, et si la Ville annule ou reporte un " +
            "spectacle. Séances de cinéma et animations de la médiathèque étoilées : 1 h avant. Éteint, les étoiles restent.",
        actif,
    ) { valeur ->
        portee.launch {
            app.preferences.activerRappelsFavoris(valeur)
            RappelsSpectacles.planifier(context)
            if (valeur) RappelsSpectacles.verifier(context)
        }
    }
}
