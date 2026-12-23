package com.yogistudio.cesson

import com.yogistudio.cesson.rappels.NotificationsIos
import com.yogistudio.cesson.rappels.RappelsIos
import com.yogistudio.cesson.rappels.Reveils
import com.yogistudio.cesson.widget.WidgetIos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Ce que le code Swift (iosApp/iosApp/CessonApp.swift) transmet : lancement, réveils, jeton d'Apple, widget. */
object AppIos {
    /** iOS suspend l'app au bout de 30 s en arrière-plan. */
    private const val DUREE_REVEIL_MS = 25_000L

    internal val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Une seule instance par lancement : DataStore refuse d'ouvrir deux fois le même fichier. */
    internal val services: ServicesCesson by lazy { creerServices(rappels) }
    internal val rappels: RappelsIos by lazy { RappelsIos(portee) { services } }

    fun demarrer(rechargerWidget: () -> Unit) {
        WidgetIos.recharger = rechargerWidget
        NotificationsIos.demarrer()
    }

    /** Réveillée par notre serveur ou par iOS : relire les données et vérifier. [fini] est toujours appelée. */
    fun reveiller(fini: () -> Unit) {
        portee.launch {
            try {
                withTimeoutOrNull(DUREE_REVEIL_MS) {
                    services.depot.rafraichir()
                    rappels.passer(arrierePlan = true)
                }
            } finally {
                fini()
            }
        }
    }

    fun jetonRecu(jeton: String) {
        portee.launch { Reveils.jetonRecu(services, jeton) }
    }

    fun widgetPose(pose: Boolean) {
        if (WidgetIos.pose == pose) return
        WidgetIos.pose = pose
        portee.launch { Reveils.synchroniser(services) }
    }
}
