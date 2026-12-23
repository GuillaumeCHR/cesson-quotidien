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
import com.yogistudio.cesson.actus.Echeance
import com.yogistudio.cesson.actus.PREFIXE_FAVORI_MATCH
import com.yogistudio.cesson.actus.cinema
import com.yogistudio.cesson.actus.debutSeanceFavorite
import com.yogistudio.cesson.actus.estFavoriDate
import com.yogistudio.cesson.actus.mediatheque
import com.yogistudio.cesson.actus.echeancesFavoris
import com.yogistudio.cesson.actus.prochainRappelUneHeureAvant
import com.yogistudio.cesson.actus.rappelsUneHeureAvant
import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.actus.agenda
import com.yogistudio.cesson.actus.cleFavori
import com.yogistudio.cesson.actus.handball
import com.yogistudio.cesson.actus.rappelsMatchs
import com.yogistudio.cesson.actus.rappelsSpectacles
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.ui.FuseauCesson
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Rappels des favoris, un seul réglage (Réglages → Notifications → Mes favoris) :
 * - spectacles de la saison culturelle : la veille à 18h, 1 h avant, et dès que la Ville l'annonce annulé ou reporté ;
 * - matchs de handball (préfixe « handball: ») : la veille à 18h et 1 h avant ;
 * - séances du cinéma (préfixe « cinema: ») et animations de la médiathèque (« mediatheque: ») : 1 h avant.
 * Contrôles à 9h, 13h et 18h, plus un réveil 1 h avant chaque favori (à quelques minutes près : WorkManager), sur le
 * téléphone.
 */
object RappelsSpectacles {
    private const val TRAVAIL = "rappels_spectacles"
    const val CANAL = "spectacles"
    private val CONTROLES = listOf(LocalTime.of(9, 0), LocalTime.of(13, 0), LocalTime.of(18, 0))

    /**
     * Ajoute ou retire un favori. Un rappel déjà dû au moment où l'on met l'étoile (séance dans moins d'une heure,
     * spectacle demain après 18h) n'est pas envoyé : on vient de le choisir, inutile de le rappeler.
     */
    suspend fun basculer(context: Context, id: String) {
        app(context).preferences.basculerSpectacleFavori(id)
        verifier(context, silencieux = id)
        planifier(context)
    }

    fun creerCanal(context: Context) {
        val canal = NotificationChannel(CANAL, "Favoris : spectacles, matchs et séances", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "La veille et 1 h avant un spectacle ou un match mis en favori, 1 h avant une séance de cinéma ou une animation de " +
                "la médiathèque, " +
                "et si un spectacle est annulé ou reporté."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    private suspend fun echeances(app: CessonApp, favoris: Set<String>): List<Echeance> = echeancesFavoris(
        favoris,
        agenda = (app.depot.agenda().first() as? EtatModule.Disponible)?.fichier?.donnees,
        handball = (app.depot.handball().first() as? EtatModule.Disponible)?.fichier?.donnees,
        cinema = (app.depot.cinema().first() as? EtatModule.Disponible)?.fichier?.donnees,
        mediatheque = (app.depot.mediatheque().first() as? EtatModule.Disponible)?.fichier?.donnees,
    )

    suspend fun planifier(context: Context, maintenant: Instant = Clock.System.now()) {
        val wm = WorkManager.getInstance(context)
        val app = app(context)
        val favoris = app.preferences.spectaclesFavoris.first()
        // On ne se réveille que s'il y a des favoris et que leurs rappels sont allumés.
        if (favoris.isEmpty() || !app.preferences.rappelsFavorisActifs.first()) {
            wm.cancelUniqueWork(TRAVAIL)
            return
        }
        val ici = maintenant.atZone(FuseauCesson)
        val controle = (0L..1L).flatMap { j -> CONTROLES.map { ici.toLocalDate().plusDays(j).atTime(it).atZone(FuseauCesson) } }
            .first { it.isAfter(ici) }.toInstant()
        val prochain = listOfNotNull(controle, prochainRappelUneHeureAvant(echeances(app, favoris), maintenant)).min()
        wm.enqueueUniqueWork(
            TRAVAIL, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TravailRappelsSpectacles>()
                .setInitialDelay(Duration.between(maintenant, prochain).toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS).build(),
        )
    }

    /** [silencieux] : favori qu'on vient de choisir ; ses rappels déjà dus sont notés comme envoyés, sans notification. */
    suspend fun verifier(context: Context, maintenant: Instant = Clock.System.now(), silencieux: String? = null) {
        val app = app(context)
        val p = app.preferences
        val favoris = p.spectaclesFavoris.first()
        if (favoris.isEmpty()) return
        val ici = maintenant.atZone(FuseauCesson)
        val deja = p.rappelsSpectaclesEnvoyes.first()
        val actifs = p.rappelsFavorisActifs.first()
        val rappels = mutableListOf<RappelSpectacle>()
        val matchs = favoris.filter { it.startsWith(PREFIXE_FAVORI_MATCH) }.toSet()
        val seances = favoris.filter(::estFavoriDate).toSet()  // cinéma et médiathèque
        val spectacles = favoris - matchs - seances
        // Favoris passés ou retirés de leur source : on les oublie (seulement avec une source à jour).
        var gardes = favoris - seances.filter { debutSeanceFavorite(it)?.isBefore(maintenant) != false }.toSet()
        (app.depot.agenda().first() as? EtatModule.Disponible)?.let { etat ->
            val d = etat.fichier.donnees
            if (!etat.fraicheur.estPerimee(maintenant)) {
                val encore = d.evenements.filter { !it.au.isBefore(ici.toLocalDate()) }.map { it.id }.toSet()
                gardes = gardes - spectacles.filter { it !in encore }.toSet()
            }
            if (actifs) rappels += rappelsSpectacles(d, spectacles, ici, deja)
        }
        (app.depot.handball().first() as? EtatModule.Disponible)?.let { etat ->
            val d = etat.fichier.donnees
            if (!etat.fraicheur.estPerimee(maintenant)) {
                val encore = d.aVenir.map { it.cleFavori() }.toSet()
                gardes = gardes - matchs.filter { it !in encore }.toSet()
            }
            if (actifs) rappels += rappelsMatchs(d, matchs, ici, deja)
        }
        if (actifs) rappels += rappelsUneHeureAvant(echeances(app, favoris), maintenant, deja)
        if (gardes != favoris) p.enregistrerSpectaclesFavoris(gardes)
        if (rappels.isEmpty()) return
        val (muets, aEnvoyer) = rappels.partition { silencieux != null && it.cle.substringBefore("|") == silencieux }
        val envoyes = if (RappelsCollecte.notificationsAutorisees(context)) aEnvoyer.filter { envoyer(context, it) }.map { it.cle }
            else emptyList()
        if (envoyes.isEmpty() && muets.isEmpty()) return
        val ids = p.spectaclesFavoris.first()
        p.enregistrerRappelsSpectaclesEnvoyes((deja + envoyes + muets.map { it.cle }).filter { it.substringBefore("|") in ids }.toSet())
    }

    /** Rappels de favoris qui valent en ce moment, déjà notifiés ou non (widget). */
    suspend fun enCours(context: Context, maintenant: Instant): List<RappelSpectacle> {
        val app = app(context)
        val favoris = app.preferences.spectaclesFavoris.first()
        if (favoris.isEmpty() || !app.preferences.rappelsFavorisActifs.first()) return emptyList()
        val ici = maintenant.atZone(FuseauCesson)
        val matchs = favoris.filter { it.startsWith(PREFIXE_FAVORI_MATCH) }.toSet()
        return buildList {
            (app.depot.agenda().first() as? EtatModule.Disponible)?.let {
                addAll(rappelsSpectacles(it.fichier.donnees, favoris - matchs - favoris.filter(::estFavoriDate).toSet(), ici, emptySet()))
            }
            (app.depot.handball().first() as? EtatModule.Disponible)?.let { addAll(rappelsMatchs(it.fichier.donnees, matchs, ici, emptySet())) }
            addAll(rappelsUneHeureAvant(echeances(app, favoris), maintenant, emptySet()))
        }
    }

    private fun envoyer(context: Context, r: RappelSpectacle): Boolean {
        val ouvrir = PendingIntent.getActivity(
            context, 4, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notif_spectacle)
            .setContentTitle(r.titre)
            .setContentText(r.texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(r.cle.hashCode(), notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun app(context: Context) = context.applicationContext as CessonApp
}

class TravailRappelsSpectacles(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as CessonApp
        app.depot.chargerCache()
        runCatching { app.depot.rafraichir() }
        RappelsSpectacles.verifier(applicationContext)
        // Le widget montre l'alerte en même temps. Avant planifier(), qui remplace (donc annule) le travail en cours.
        com.yogistudio.cesson.widget.actualiserWidgets(applicationContext)
        RappelsSpectacles.planifier(applicationContext)
        return Result.success()
    }
}
