package com.yogistudio.cesson.widget

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** Réglages → Widget : iOS ne laisse pas une app poser elle-même son widget ni en régler la transparence. */
@Composable
internal fun AideWidget() = Text(
    "La météo du jour, les vigilances, les alertes dont la notification est activée, le lever et le coucher du soleil, " +
        "puis le bus, le train et la collecte. Pour l'ajouter : appuyez longuement sur l'écran d'accueil, touchez " +
        "« Modifier », « Ajouter un widget », puis cherchez Cesson'App.",
    style = MaterialTheme.typography.bodyMedium,
)
