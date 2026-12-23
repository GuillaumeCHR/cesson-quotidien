package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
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
import com.yogistudio.cesson.pratique.estFerie
import com.yogistudio.cesson.transport.AlerteTrain
import com.yogistudio.cesson.transport.DonneesTrains
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.transport.alerteTrain
import com.yogistudio.cesson.transport.ecrireTrainsFavoris
import com.yogistudio.cesson.transport.departSurveille
import com.yogistudio.cesson.transport.lireTrainsFavoris
import com.yogistudio.cesson.transport.prochainReveil
import com.yogistudio.cesson.transport.suivreGrille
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
 */
object AlertesTrains {
    private const val TRAVAIL = "alertes_trains"
    const val CANAL = "trains"

    suspend fun favoris(context: Context): List<TrainFavori> = lireTrainsFavoris(app(context).preferences.trainsFavoris.first())

    suspend fun enregistrer(context: Context, favoris: List<TrainFavori>) {
        app(context).preferences.enregistrerTrainsFavoris(ecrireTrainsFavoris(favoris.distinctBy { it.heure to it.direction }))
        planifier(context)
        verifier(context)
    }

    fun creerCanal(context: Context) {
        val canal = NotificationChannel(CANAL, "Trains favoris", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Suppression, retard de 5 min et plus ou changement d'horaire de vos trains habituels à la halte de Cesson."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    /** Prochain réveil : dans 5 min si un favori est surveillé, sinon une heure avant le prochain départ d'un favori. */
    suspend fun planifier(context: Context, maintenant: Instant = Clock.System.now()) {
        val wm = WorkManager.getInstance(context)
        val donnees = trains(context)
        val quand = prochainReveil(favoris(context), maintenant, donnees?.horaires.orEmpty(), donnees?.departs.orEmpty(), ::estFerie)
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

    /** Compare les trains favoris du jour (dans l'heure qui précède leur départ) aux trains publiés. */
    suspend fun verifier(context: Context, maintenant: Instant = Clock.System.now()) {
        val app = app(context)
        if (favoris(context).isEmpty()) return
        suivreLaGrille(context, maintenant)
        val favoris = favoris(context)
        val donnees = (app.depot.trains().first() as? EtatModule.Disponible)
            ?.takeIf { !it.fraicheur.estPerimee(maintenant) }?.fichier?.donnees ?: return // info ancienne : on se tait
        val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
        val deja = app.preferences.alertesTrainsEnvoyees.first()
        val alertes = alertes(favoris, donnees, maintenant, deja)
        if (alertes.isEmpty() || !RappelsCollecte.notificationsAutorisees(context)) return
        val envoyees = alertes.filter { envoyer(context, it) }.map { it.cle }
        // On garde les clés des trois derniers jours.
        val limite = aujourdhui.minusDays(3)
        app.preferences.enregistrerAlertesTrainsEnvoyees((deja + envoyees).filter {
            runCatching { !LocalDate.parse(it.substringBefore("|")).isBefore(limite) }.getOrDefault(false)
        }.toSet())
    }

    private fun alertes(favoris: List<TrainFavori>, donnees: DonneesTrains, maintenant: Instant, deja: Set<String>): List<AlerteTrain> =
        favoris.mapNotNull { f ->
            val suivi = f.departSurveille(maintenant, donnees.horaires, donnees.departs, ::estFerie) ?: return@mapNotNull null
            suivi.publie?.let { alerteTrain(f, suivi.prevu.toLocalDate(), it, deja) }
        }

    /** Trains favoris supprimés ou en retard en ce moment, déjà notifiés ou non (widget). */
    suspend fun enCours(context: Context, maintenant: Instant): List<AlerteTrain> {
        val favoris = favoris(context).ifEmpty { return emptyList() }
        val donnees = (app(context).depot.trains().first() as? EtatModule.Disponible)
            ?.takeIf { !it.fraicheur.estPerimee(maintenant) }?.fichier?.donnees ?: return emptyList()
        return alertes(favoris, donnees, maintenant, emptySet())
    }

    /** Changements de grille SNCF : met à jour les favoris concernés et prévient (une fois par changement). */
    private suspend fun suivreLaGrille(context: Context, maintenant: Instant) {
        val app = app(context)
        val donnees = trains(context) ?: return // la grille change rarement : des données un peu anciennes suffisent
        val favoris = favoris(context)
        val aujourdhui = maintenant.atZone(FuseauCesson).toLocalDate()
        val deja = app.preferences.alertesTrainsEnvoyees.first()
        val suivis = favoris.map { it.suivreGrille(aujourdhui, donnees, deja) }
        if (suivis.map { it.favori } != favoris) {
            app.preferences.enregistrerTrainsFavoris(ecrireTrainsFavoris(suivis.map { it.favori }.distinctBy { it.heure to it.direction }))
            planifier(context, maintenant)
        }
        val alertes = suivis.mapNotNull { it.alerte }
        if (alertes.isEmpty() || !RappelsCollecte.notificationsAutorisees(context)) return
        val envoyees = alertes.filter { envoyer(context, it) }.map { it.cle }
        app.preferences.enregistrerAlertesTrainsEnvoyees(deja + envoyees)
    }

    private suspend fun trains(context: Context) =
        (app(context).depot.trains().first() as? EtatModule.Disponible)?.fichier?.donnees

    private fun envoyer(context: Context, a: AlerteTrain): Boolean {
        val ouvrir = PendingIntent.getActivity(
            context, 3, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notif_train)
            .setContentTitle(a.titre)
            .setContentText(a.texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        return try {
            // Une seule notification par train et par jour : la nouvelle (retard aggravé, suppression) remplace l'ancienne.
            NotificationManagerCompat.from(context).notify(a.cle.substringBeforeLast("|").hashCode(), notification)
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
