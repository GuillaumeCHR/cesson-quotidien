package com.yogistudio.cesson.rappels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.core.preferences.HEURES_METEO_MATIN
import com.yogistudio.cesson.core.preferences.HEURE_METEO_MATIN_DEFAUT
import kotlinx.coroutines.launch

private fun libelleHeure(minutes: Int) = if (minutes % 60 == 0) "${minutes / 60}h" else "${minutes / 60}h%02d".format(minutes % 60)

/** « Météo du matin », puis l'heure de la notification (7 h par défaut). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReglageMeteoMatin(app: CessonApp) {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    val actif by app.preferences.meteoMatinActive.collectAsStateWithLifecycle(false)
    val heure by app.preferences.heureMeteoMatin.collectAsStateWithLifecycle(HEURE_METEO_MATIN_DEFAUT)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        InterrupteurNotification(
            "Météo du matin, chaque jour à ${libelleHeure(heure)}",
            "Températures, pluie, vent, ce qu'il faut prévoir (manteau, parapluie…) et la vigilance du jour. Calculée sur le téléphone.",
            actif,
        ) { valeur ->
            portee.launch {
                app.preferences.activerMeteoMatin(valeur)
                MeteoMatin.planifier(context)
            }
        }
        if (actif) {
            Text("Heure de la notification", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HEURES_METEO_MATIN.forEach { m ->
                    FilterChip(
                        selected = m == heure,
                        onClick = { portee.launch { app.preferences.enregistrerHeureMeteoMatin(m); MeteoMatin.planifier(context) } },
                        label = { Text(libelleHeure(m), maxLines = 1, softWrap = false) },
                    )
                }
            }
        }
    }
}
