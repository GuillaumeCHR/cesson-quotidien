package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.LocalTime
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.MainActivity
import com.yogistudio.cesson.R
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.environnement.meteo
import com.yogistudio.cesson.environnement.resumeMatin
import com.yogistudio.cesson.environnement.vigilanceMeteo
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Météo du matin, chaque jour à l'heure choisie (7 h par défaut) : températures, pluie, vent, « À prévoir » et
 * vigilance du jour. Calculée sur le téléphone, comme le rappel de collecte : WorkManager réveille l'app à l'heure
 * prévue (à quelques minutes près), elle rafraîchit la météo puis planifie le jour suivant.
 */
object MeteoMatin {
    private const val TRAVAIL = "meteo_matin"
    const val CANAL = "meteo_matin"
    private const val ID_NOTIFICATION = 3

    /** Partie trop tard (téléphone éteint, veille profonde) : au-delà, la notification du jour est abandonnée. */
    private val RETARD_MAX: Duration = Duration.ofHours(3)
    private val REESSAI: Duration = Duration.ofMinutes(30)

    /** [apresEssai] : le travail vient de tourner sans pouvoir envoyer (prévision pas encore reçue) : réessai dans 30 min. */
    suspend fun planifier(context: Context, apresEssai: Boolean = false) {
        val app = context.applicationContext as CessonApp
        val wm = WorkManager.getInstance(context)
        if (!app.preferences.meteoMatinActive.first()) {
            wm.cancelUniqueWork(TRAVAIL)
            return
        }
        val maintenant = Clock.System.now()
        val prochaine = prochaineHeure(app, maintenant).let { if (apresEssai && !it.isAfter(maintenant)) maintenant.plus(REESSAI) else it }
        wm.enqueueUniqueWork(
            TRAVAIL, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TravailMeteoMatin>()
                .setInitialDelay(Duration.between(maintenant, prochaine).toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .build(),
        )
    }

    /** Aujourd'hui à l'heure choisie si elle n'est pas passée (ni la notification envoyée), sinon demain. */
    private suspend fun prochaineHeure(app: CessonApp, maintenant: Instant): Instant {
        val minutes = app.preferences.heureMeteoMatin.first()
        val local = maintenant.atZone(FuseauCesson)
        val aujourdhui = local.toLocalDate()
        val heure = aujourdhui.atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(FuseauCesson)
        val dejaEnvoyee = app.preferences.derniereMeteoMatin.first() == aujourdhui.toString()
        return when {
            !dejaEnvoyee && !local.isBefore(heure) && Duration.between(heure, local) < RETARD_MAX -> maintenant
            local.isBefore(heure) -> heure.toInstant()
            else -> heure.plusDays(1).toInstant()
        }
    }

    fun creerCanal(context: Context) {
        val canal = NotificationChannel(CANAL, "Météo du matin", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Chaque matin : températures, pluie, vent et vigilance du jour, pour savoir quoi mettre."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    /** [forcer] (version de test seulement) : envoie même si celle du jour est déjà partie. */
    internal suspend fun envoyerSiBesoin(context: Context, maintenant: Instant, forcer: Boolean = false) {
        val app = context.applicationContext as CessonApp
        val jour = maintenant.atZone(FuseauCesson).toLocalDate().toString()
        if ((!forcer && app.preferences.derniereMeteoMatin.first() == jour) || !RappelsCollecte.notificationsAutorisees(context)) return
        val meteo = (app.depot.meteo().first() as? EtatModule.Disponible)?.fichier?.donnees ?: return
        val vigilance = (app.depot.vigilanceMeteo().first() as? EtatModule.Disponible)?.fichier?.donnees
        val resume = resumeMatin(meteo, vigilance, maintenant) ?: return
        val ouvrir = PendingIntent.getActivity(
            context, ID_NOTIFICATION, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notif_meteo)
            .setContentTitle(resume.titre)
            .setContentText(resume.texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(resume.texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_NOTIFICATION, notification)
            app.preferences.noterMeteoMatin(jour)
        } catch (_: SecurityException) {
            // Permission retirée entre la vérification et l'envoi : rien à faire.
        }
    }
}

class TravailMeteoMatin(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CessonApp
        app.depot.chargerCache()
        runCatching { app.depot.rafraichir() } // hors connexion : resumeMatin écarte une prévision trop ancienne
        if (app.preferences.meteoMatinActive.first()) MeteoMatin.envoyerSiBesoin(applicationContext, Clock.System.now())
        MeteoMatin.planifier(applicationContext, apresEssai = true)
        return Result.success()
    }
}
