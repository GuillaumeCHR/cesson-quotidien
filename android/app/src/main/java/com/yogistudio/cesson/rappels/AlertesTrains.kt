package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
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
import com.yogistudio.cesson.pratique.estFerie
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.transport.ecrireTrainsFavoris
import com.yogistudio.cesson.transport.prochainControlePerturbations
import com.yogistudio.cesson.transport.prochainReveil
import com.yogistudio.cesson.transport.trains
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Trains favoris (« le 7h08 vers Rennes ») : WorkManager réveille l'app une heure avant le départ prévu, puis toutes
 * les 5 min jusqu'au départ effectif (un train en retard ou supprimé reste suivi après son heure prévue, au plus
 * 90 min) ; l'app relit les trains publiés par le serveur (temps réel SNCF) et prévient seulement en cas de
 * suppression ou de retard de 5 min ou plus. Aucun serveur ne sait quel train vous prenez.
 *
 * À chaque vérification, les favoris suivent aussi les changements de grille SNCF publiés par le serveur (train
 * déplacé : le favori le suit à la date du changement, et une notification le dit ; train supprimé : signalé).
 *
 * « Être informé des perturbations » : le même travail relit aussi, toutes les heures, l'info trafic générale de la SNCF.
 */
object AlertesTrains {
    private const val TRAVAIL = "alertes_trains"
    const val CANAL = "trains"
    private const val CANAL_PERTURBATIONS = "perturbations_trains"

    suspend fun favoris(context: Context): List<TrainFavori> = trainsFavoris(app(context).services)

    suspend fun enregistrer(context: Context, favoris: List<TrainFavori>) {
        app(context).preferences.enregistrerTrainsFavoris(ecrireTrainsFavoris(favoris.distinctBy { it.heure to it.direction }))
        planifier(context)
        verifier(context)
    }

    suspend fun suivrePerturbations(context: Context, zones: Set<String>, suivies: Boolean) {
        app(context).preferences.suivrePerturbationsTrains(zones, suivies)
        planifier(context)
        verifier(context)
    }

    fun creerCanal(context: Context) {
        val canal = NotificationChannel(CANAL, "Trains favoris", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Suppression, retard de 5 min et plus ou changement d'horaire de vos trains habituels à la halte de Cesson."
        }
        val perturbations = NotificationChannel(CANAL_PERTURBATIONS, "Perturbations SNCF", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Tempête, grève, panne… : info trafic de la SNCF en Bretagne et vers Paris-Montparnasse."
        }
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannels(listOf(canal, perturbations))
    }

    /**
     * Prochain réveil : dans 5 min si un favori est surveillé, sinon une heure avant le prochain départ d'un favori, ou au
     * prochain contrôle horaire si les perturbations sont suivies.
     */
    suspend fun planifier(context: Context, maintenant: Instant = Clock.System.now()) {
        val wm = WorkManager.getInstance(context)
        val donnees = trains(context)
        val quand = listOfNotNull(
            prochainReveil(favoris(context), maintenant, donnees?.horaires.orEmpty(), donnees?.departs.orEmpty(), ::estFerie),
            if (app(context).preferences.zonesPerturbationsTrains.first().isNotEmpty()) prochainControlePerturbations(maintenant) else null,
        ).minOrNull()
        if (quand == null) {
            wm.cancelUniqueWork(TRAVAIL)
            return
        }
        wm.enqueueUniqueWork(
            TRAVAIL, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TravailAlertesTrains>()
                .setInitialDelay(Duration.between(maintenant, quand).toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS).build(),
        )
    }

    /** Trains favoris du jour (dans l'heure qui précède leur départ), et perturbations générales si elles sont suivies. */
    suspend fun verifier(context: Context, maintenant: Instant = Clock.System.now()) {
        val autorisees = RappelsCollecte.notificationsAutorisees(context)
        // Une seule notification par train et par jour : la nouvelle (retard aggravé, suppression) remplace l'ancienne.
        verifierTrainsFavoris(app(context).services, maintenant, autorisees, grilleSuivie = { planifier(context, maintenant) }) {
            envoyer(context, CANAL, it.cle.substringBeforeLast("|"), it.titre, it.texte)
        }
        verifierPerturbationsTrains(app(context).services, maintenant, autorisees) {
            envoyer(context, CANAL_PERTURBATIONS, "perturbation|${it.cle}", it.titre, it.texte)
        }
    }

    private suspend fun trains(context: Context) =
        (app(context).depot.trains().first() as? EtatModule.Disponible)?.fichier?.donnees

    private fun envoyer(context: Context, canal: String, cle: String, titre: String, texte: String): Boolean {
        val ouvrir = PendingIntent.getActivity(
            context, 3, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, canal)
            .setSmallIcon(R.drawable.ic_notif_train)
            .setContentTitle(titre)
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(cle.hashCode(), notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun app(context: Context) = context.applicationContext as CessonApp
}

class TravailAlertesTrains(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CessonApp
        app.depot.chargerCache()
        runCatching { app.depot.rafraichir() } // hors connexion : données anciennes, donc aucune alerte
        AlertesTrains.verifier(applicationContext)
        // Le widget montre l'alerte en même temps. Avant planifier(), qui remplace (donc annule) le travail en cours.
        com.yogistudio.cesson.widget.actualiserWidgets(applicationContext)
        AlertesTrains.planifier(applicationContext)
        return Result.success()
    }
}
