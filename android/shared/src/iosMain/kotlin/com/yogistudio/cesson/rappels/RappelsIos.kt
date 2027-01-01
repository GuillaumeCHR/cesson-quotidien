package com.yogistudio.cesson.rappels

import com.yogistudio.cesson.Rappels
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.FuseauCesson
import com.yogistudio.cesson.core.ui.formaterHeure
import com.yogistudio.cesson.pratique.bacsARappeler
import com.yogistudio.cesson.pratique.collecte
import com.yogistudio.cesson.pratique.texteRappel
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.transport.Decision
import com.yogistudio.cesson.transport.ErreurStar
import com.yogistudio.cesson.transport.TrainFavori
import com.yogistudio.cesson.transport.decider
import com.yogistudio.cesson.transport.ecrireTrainsFavoris
import com.yogistudio.cesson.transport.texteAlerte
import com.yogistudio.cesson.ui.ONGLET_DEMANDE_ENVIRONNEMENT
import com.yogistudio.cesson.widget.WidgetIos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * Notifications sur iOS. Ce qui est connu d'avance (collecte, météo du matin, favoris, bus) est confié au système tout
 * prêt ; ce qui dépend d'une information nouvelle (vigilance, air, trains, annulations) est vérifié à chaque ouverture
 * de l'app et à chaque réveil (voir [Reveils]). Tout se décide sur l'appareil, avec les mêmes fonctions qu'Android.
 */
internal class RappelsIos(private val portee: CoroutineScope, private val services: () -> ServicesCesson) : Rappels {
    private companion object {
        const val PROGRAMME = "programme:"
        const val BUS = "bus"
        /** iOS garde au plus 64 notifications programmées par app. */
        const val PROGRAMMEES_MAX = 50
        /** Un réveil de nuit ne fait pas sonner une alerte : mêmes heures que les contrôles d'Android. */
        val HEURES_ALERTES = 7..22
    }

    /** L'ouverture de l'app et un réveil peuvent se croiser : l'un après l'autre, sinon une alerte partirait deux fois. */
    private val verrou = Mutex()
    private var suiviBus: Job? = null
    private val app get() = services()

    /** Données relues : tout recaler et vérifier. [arrierePlan] : réveillée par iOS, l'app n'est pas à l'écran. */
    suspend fun passer(arrierePlan: Boolean) {
        val maintenant = Clock.System.now()
        verrou.withLock {
            programmer()
            val autorisees = NotificationsIos.lireAutorisation()
            verifierTrainsFavoris(app, maintenant, autorisees) { a ->
                // Une seule notification par train et par jour : la nouvelle (retard aggravé, suppression) remplace l'ancienne.
                NotificationsIos.envoyer(a.cle.substringBeforeLast("|"), a.titre, a.texte, "trains")
                true
            }
            if (!arrierePlan || maintenant.atZone(FuseauCesson).hour >= 6) verifierPerturbationsTrains(app, maintenant, autorisees) { n ->
                NotificationsIos.envoyer("perturbation|${n.cle}", n.titre, n.texte, "trains")
                true
            }
            verifierFavoris(app, maintenant, autorisees, envoyer = ::envoyerFavori)
            if (!arrierePlan || maintenant.atZone(FuseauCesson).hour in HEURES_ALERTES) verifierAirSansVerrou(maintenant, autorisees)
            if (arrierePlan) relireBus()
        }
        if (!arrierePlan) suivreBus()
        Reveils.synchroniser(app)
        if (!arrierePlan || WidgetIos.pose) WidgetIos.actualiser(app)
    }

    private suspend fun programmer() {
        val maintenant = Clock.System.now()
        val aVenir = if (NotificationsIos.lireAutorisation()) rappelsAProgrammer(app, maintenant).take(PROGRAMMEES_MAX) else emptyList()
        val gardees = aVenir.map { PROGRAMME + it.cle }.toSet()
        NotificationsIos.deprogrammer(NotificationsIos.programmees().map { it.identifier }.filter { it.startsWith(PROGRAMME) && it !in gardees })
        aVenir.forEach {
            NotificationsIos.envoyer(PROGRAMME + it.cle, it.titre, it.texte, it.cle.substringBefore("|").substringBefore(":"),
                dans = Duration.between(maintenant, it.quand))
        }
    }

    private suspend fun reglageChange() {
        verrou.withLock { programmer() }
        Reveils.synchroniser(app)
    }

    // --- Rappels programmés -------------------------------------------------------------------

    override suspend fun planifierCollecte() {
        verrou.withLock {
            val maintenant = Clock.System.now()
            val jour = maintenant.atZone(FuseauCesson).toLocalDate().toString()
            val d = (app.depot.collecte().first() as? EtatModule.Disponible)?.fichier?.donnees
            // Réglage allumé après 17h30, la veille d'une collecte : le rappel de ce soir part tout de suite.
            val bacs = if (d != null && app.preferences.rappelCollecteActif.first()) bacsARappeler(d, maintenant) else emptyList()
            if (bacs.isNotEmpty() && app.preferences.dernierRappelCollecte.first() != jour && NotificationsIos.lireAutorisation()) {
                val (titre, texte) = texteRappel(bacs)
                NotificationsIos.envoyer("collecte|$jour", titre, texte, "collecte")
                app.preferences.noterRappelCollecte(jour)
            }
        }
        reglageChange()
    }

    override suspend fun planifierMeteoMatin() = reglageChange()
    override suspend fun planifierSpectacles() = reglageChange()

    override suspend fun verifierSpectacles() = verrou.withLock {
        verifierFavoris(app, Clock.System.now(), NotificationsIos.lireAutorisation(), envoyer = ::envoyerFavori)
    }

    override suspend fun basculerSpectacleFavori(id: String) {
        verrou.withLock {
            app.preferences.basculerSpectacleFavori(id)
            verifierFavoris(app, Clock.System.now(), NotificationsIos.lireAutorisation(), silencieux = id, envoyer = ::envoyerFavori)
        }
        reglageChange()
    }

    /** Les rappels « la veille » et « 1 h avant » sont déjà programmés : seuls les changements annoncés partent d'ici. */
    private fun envoyerFavori(r: RappelSpectacle): Boolean {
        if ("|veille|" !in r.cle && "|1h|" !in r.cle) NotificationsIos.envoyer(r.cle, r.titre, r.texte, "favoris")
        return true
    }

    // --- Alertes vérifiées --------------------------------------------------------------------

    override suspend fun planifierAir() = Reveils.synchroniser(app)

    override suspend fun verifierAir() = verrou.withLock { verifierAirSansVerrou(Clock.System.now(), NotificationsIos.lireAutorisation()) }

    private suspend fun verifierAirSansVerrou(maintenant: Instant, autorisees: Boolean) = verifierAlertesAir(app, maintenant, autorisees) { n ->
        NotificationsIos.envoyer(n.cle, n.titre, n.texte, n.cle.substringBefore(":"),
            onglet = ONGLET_DEMANDE_ENVIRONNEMENT.takeIf { n.cle.startsWith("epidemie:") })
        true
    }

    override suspend fun enregistrerTrainsFavoris(favoris: List<TrainFavori>) {
        app.preferences.enregistrerTrainsFavoris(ecrireTrainsFavoris(favoris.distinctBy { it.heure to it.direction }))
        passer(arrierePlan = false)
    }

    override suspend fun suivrePerturbationsTrains(zones: Set<String>, suivies: Boolean) {
        app.preferences.suivrePerturbationsTrains(zones, suivies)
        passer(arrierePlan = false)
    }

    // --- Passage du bus -----------------------------------------------------------------------

    /**
     * La notification est programmée à l'heure prévue du bus, moins le délai. Tant que l'app tourne, elle relit le temps
     * réel et la décale si le bus prend du retard ; à l'arrêt, iOS l'affiche à l'heure connue en dernier.
     */
    override suspend fun armerAlerteBus(alerte: AlerteBus) {
        enregistrerBus(alerte)
        suivreBus()
    }

    override suspend fun annulerAlerteBus() {
        suiviBus?.cancel()
        NotificationsIos.deprogrammer(listOf(BUS))
        app.preferences.enregistrerAlerteBus(null)
    }

    private fun heureAlerte(a: AlerteBus): Instant = Instant.ofEpochSecond(a.heureVisee).minusSeconds(a.delaiMin * 60L)

    private suspend fun enregistrerBus(a: AlerteBus) {
        app.preferences.enregistrerAlerteBus(JsonCesson.encodeToString(AlerteBus.serializer(), a))
        val maintenant = Clock.System.now()
        val quand = heureAlerte(a)
        // Heure déjà passée : la notification est partie, ne pas la refaire.
        if (quand.isAfter(maintenant)) prevenirBus(a, a.delaiMin.toLong(), Instant.ofEpochSecond(a.heureVisee), Duration.between(maintenant, quand))
    }

    private fun prevenirBus(a: AlerteBus, minutes: Long, heure: Instant, dans: Duration?) = NotificationsIos.envoyer(BUS,
        texteAlerte(a.ligne, a.destination, minutes), "À ${a.arret}, passage prévu à ${formaterHeure(heure, Clock.System.now())}.", "bus", dans = dans)

    private fun suivreBus() {
        suiviBus?.cancel()
        suiviBus = portee.launch {
            while (true) {
                val prochaine = relireBus() ?: break
                delay(Duration.between(Clock.System.now(), prochaine).inWholeMilliseconds.coerceAtLeast(1_000))
            }
        }
    }

    /** Une relecture du temps réel. Rend l'heure de la suivante, ou null s'il n'y a plus rien à suivre. */
    private suspend fun relireBus(): Instant? {
        val a = app.preferences.alerteBus.first()?.let { runCatching { JsonCesson.decodeFromString(AlerteBus.serializer(), it) }.getOrNull() } ?: return null
        val maintenant = Clock.System.now()
        if (!heureAlerte(a).isAfter(maintenant)) { // iOS vient d'afficher la notification programmée
            app.preferences.enregistrerAlerteBus(null)
            return null
        }
        val departs = try {
            app.star.departs(a.arret)
        } catch (_: ErreurStar) {
            return maintenant.plusSeconds(60) // hors connexion : l'heure programmée reste valable
        }
        return when (val d = decider(a, departs, maintenant)) {
            is Decision.Prevenir -> {
                NotificationsIos.deprogrammer(listOf(BUS))
                prevenirBus(a, d.minutes, d.depart.heure, dans = null)
                app.preferences.enregistrerAlerteBus(null)
                null
            }
            is Decision.Revoir -> {
                enregistrerBus(a.copy(heureVisee = d.heure.epochSecond))
                d.quand
            }
            Decision.Abandonner -> {
                NotificationsIos.deprogrammer(listOf(BUS)) // pas annulerAlerteBus : elle couperait ce suivi avant la fin
                app.preferences.enregistrerAlerteBus(null)
                null
            }
        }
    }
}
