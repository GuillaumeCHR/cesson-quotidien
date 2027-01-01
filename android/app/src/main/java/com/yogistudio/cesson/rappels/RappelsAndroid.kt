package com.yogistudio.cesson.rappels

import android.content.Context
import com.yogistudio.cesson.Rappels
import com.yogistudio.cesson.transport.AlerteBus
import com.yogistudio.cesson.transport.TrainFavori

/** Les rappels des écrans partagés, confiés à WorkManager. */
class RappelsAndroid(private val context: Context) : Rappels {
    override suspend fun planifierCollecte() = RappelsCollecte.planifier(context)
    override suspend fun planifierMeteoMatin() = MeteoMatin.planifier(context)
    override suspend fun planifierAir() = AlertesAir.planifier(context)
    override suspend fun verifierAir() = AlertesAir.verifier(context)
    override suspend fun planifierSpectacles() = RappelsSpectacles.planifier(context)
    override suspend fun verifierSpectacles() = RappelsSpectacles.verifier(context)
    override suspend fun basculerSpectacleFavori(id: String) = RappelsSpectacles.basculer(context, id)
    override suspend fun enregistrerTrainsFavoris(favoris: List<TrainFavori>) = AlertesTrains.enregistrer(context, favoris)
    override suspend fun suivrePerturbationsTrains(zones: Set<String>, suivies: Boolean) =
        AlertesTrains.suivrePerturbations(context, zones, suivies)
    override suspend fun armerAlerteBus(alerte: AlerteBus) = AlertesBus.armer(context, alerte)
    override suspend fun annulerAlerteBus() = AlertesBus.annuler(context)
}
