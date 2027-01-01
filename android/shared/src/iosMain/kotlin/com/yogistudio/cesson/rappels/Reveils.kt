package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.donnees.clientHttpIos
import com.yogistudio.cesson.widget.WidgetIos
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIApplication
import platform.UIKit.registerForRemoteNotifications
import platform.UIKit.unregisterForRemoteNotifications
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.experimental.ExperimentalNativeApi
import kotlin.time.Clock

/**
 * Réveils silencieux envoyés par notre serveur quand une information change (voir backend/cesson/reveils). Le serveur
 * reçoit seulement le jeton anonyme qu'Apple donne à l'app, et le même réveil va à tous : il ne sait pas quelles alertes
 * sont suivies. Sans alerte ni widget, aucun jeton n'est envoyé, et celui qui l'était est retiré.
 */
@OptIn(ExperimentalNativeApi::class)
internal object Reveils {
    private const val CLE_JETON = "reveil_jeton"
    private const val CLE_JOUR = "reveil_jour"

    /** L'app redonne signe de vie chaque semaine ; le serveur oublie un jeton après 90 jours. */
    private const val JOURS_RENOUVELLEMENT = 7

    private val reglages = NSUserDefaults.standardUserDefaults
    private val client by lazy { clientHttpIos() }
    private val verrou = Mutex()

    private suspend fun utiles(app: ServicesCesson): Boolean {
        if (WidgetIos.pose) return true
        if (!NotificationsIos.lireAutorisation()) return false
        val p = app.preferences
        return p.meteoMatinActive.first() || p.alerteQualiteAirActive.first() || p.alertePollensActive.first() ||
            p.alerteEpisodesActive.first() || p.alerteVigilanceActive.first() || p.alertesMaladiesVirales.first().isNotEmpty() ||
            trainsFavoris(app).isNotEmpty() || p.zonesPerturbationsTrains.first().isNotEmpty() || (p.spectaclesFavoris.first().isNotEmpty() && p.rappelsFavorisActifs.first())
    }

    suspend fun synchroniser(app: ServicesCesson) {
        if (utiles(app)) {
            surLePrincipal { UIApplication.sharedApplication.registerForRemoteNotifications() } // la suite dans jetonRecu
        } else verrou.withLock {
            val ancien = reglages.stringForKey(CLE_JETON) ?: return@withLock
            if (dire(app, "retirer", ancien)) {
                oublier()
                surLePrincipal { UIApplication.sharedApplication.unregisterForRemoteNotifications() }
            }
        }
    }

    suspend fun jetonRecu(app: ServicesCesson, jeton: String) = verrou.withLock {
        if (!utiles(app)) return@withLock // tout a été coupé pendant qu'Apple répondait
        val ancien = reglages.stringForKey(CLE_JETON)
        val aujourdhui = Clock.System.now().epochSeconds / 86_400
        if (ancien == jeton && aujourdhui - reglages.integerForKey(CLE_JOUR) < JOURS_RENOUVELLEMENT) return@withLock
        if (ancien != null && ancien != jeton) dire(app, "retirer", ancien)
        if (dire(app, "inscrire", jeton)) {
            reglages.setObject(jeton, forKey = CLE_JETON)
            reglages.setInteger(aujourdhui, forKey = CLE_JOUR)
        }
    }

    private fun oublier() {
        reglages.removeObjectForKey(CLE_JETON)
        reglages.removeObjectForKey(CLE_JOUR)
    }

    /** Hors connexion ou serveur muet : on réessaiera à la prochaine ouverture. */
    private suspend fun dire(app: ServicesCesson, action: String, jeton: String): Boolean = try {
        client.post("${app.infos.donneesUrl.trimEnd('/')}/reveils/$action") {
            contentType(ContentType.Application.Json)
            // Une version de développement passe par le serveur d'essai d'Apple.
            setBody("""{"jeton":"$jeton","bac_a_sable":${Platform.isDebugBinary}}""")
        }.status == HttpStatusCode.NoContent
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun surLePrincipal(bloc: () -> Unit) = dispatch_async(dispatch_get_main_queue(), bloc)
}
