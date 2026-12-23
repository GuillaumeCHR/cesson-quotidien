package com.yogistudio.cesson.rappels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.texte.deuxChiffres
import com.yogistudio.cesson.core.ui.FuseauCesson
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import kotlin.time.Clock

/**
 * Version de développement seulement (« -ecran rappels ») : allume la collecte et la météo du matin, puis montre ce
 * qu'iOS a vraiment gardé. Les notifications « discrètes » n'affichent pas de question : la CI n'a personne pour y répondre.
 */
@Composable
internal fun EssaiRappels(app: ServicesCesson) {
    val lignes by produceState(listOf("…")) {
        val accord = NotificationsIos.demander(discretes = true)
        app.depot.rafraichir()
        app.preferences.activerRappelCollecte(true)
        app.preferences.activerMeteoMatin(true)
        app.rappels.planifierCollecte()
        app.rappels.planifierMeteoMatin()
        val programmees = NotificationsIos.programmees()
        value = listOf("Autorisation : $accord · ${programmees.size} notifications programmées") + programmees.mapNotNull { r ->
            val dans = (r.trigger as? UNTimeIntervalNotificationTrigger)?.timeInterval ?: return@mapNotNull null
            val quand = Clock.System.now().plusSeconds(dans.toLong())
            quand to "${quand.atZone(FuseauCesson).let { "${it.dayOfMonth}/${it.monthValue} ${it.hour}h${deuxChiffres(it.minute)}" }} — ${r.content.title}\n${r.content.body}"
        }.sortedBy { it.first }.map { it.second }
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lignes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onBackground) }
    }
}
