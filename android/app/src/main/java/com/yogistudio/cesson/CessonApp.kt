package com.yogistudio.cesson

import com.yogistudio.cesson.rappels.RappelsAndroid
import android.app.Application
import com.yogistudio.cesson.core.donnees.DepotModules
import com.yogistudio.cesson.core.donnees.DossierFichiers
import com.yogistudio.cesson.core.donnees.clientHttp
import io.ktor.client.HttpClient
import com.yogistudio.cesson.core.preferences.PreferencesLocales
import com.yogistudio.cesson.transport.ClientStar
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Conteneur de dépendances, sans framework : l'app est petite et le restera par domaine. */
class CessonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.yogistudio.cesson.rappels.RappelsCollecte.creerCanal(this)
        com.yogistudio.cesson.rappels.MeteoMatin.creerCanal(this)
        com.yogistudio.cesson.rappels.AlertesBus.creerCanal(this)
        com.yogistudio.cesson.rappels.AlertesAir.creerCanal(this)
        com.yogistudio.cesson.rappels.AlertesTrains.creerCanal(this)
        com.yogistudio.cesson.rappels.RappelsSpectacles.creerCanal(this)
    }

    /** Client OkHttp de l'app (cache HTTP, délais), sous Ktor. */
    private val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .cache(Cache(File(cacheDir, "http"), 5L * 1024 * 1024))
            .build()
    }
    val client: HttpClient by lazy { clientHttp(okHttp) }
    val depot: DepotModules by lazy { DepotModules(BuildConfig.DONNEES_URL, DossierFichiers(File(filesDir, "donnees")), client) }
    val preferences: PreferencesLocales by lazy { PreferencesLocales(this) }
    /** Prochains passages : demandés directement à STAR, sans passer par notre serveur. */
    val envoiSignalement by lazy {
        com.yogistudio.cesson.pratique.EnvoiSignalement(com.yogistudio.cesson.pratique.clientSignalement(okHttp))
    }
    val star: ClientStar by lazy { ClientStar(client, cle = BuildConfig.STAR_CLE) }

    /** Ce que les écrans partagés (module shared) utilisent. */
    val services: ServicesCesson by lazy {
        ServicesCesson(
            depot, preferences, star, envoiSignalement, RappelsAndroid(this),
            InfosApp(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.DEBUG, BuildConfig.CONTACT, BuildConfig.DONNEES_URL),
            reglageWidget = { com.yogistudio.cesson.widget.ReglageWidget(this) },
        )
    }
}
