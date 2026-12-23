package com.yogistudio.cesson.ui

import com.yogistudio.cesson.actus.RappelSpectacle
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.environnement.CouleurVigilance
import com.yogistudio.cesson.environnement.DonneesMeteo
import com.yogistudio.cesson.environnement.DonneesVigilanceMeteo
import com.yogistudio.cesson.environnement.JourVigilance
import com.yogistudio.cesson.environnement.PhenomeneVigilance
import com.yogistudio.cesson.environnement.mentionSource
import com.yogistudio.cesson.pratique.DonneesCollecte
import com.yogistudio.cesson.pratique.bacsARappeler
import com.yogistudio.cesson.transport.AlerteTrain
import com.yogistudio.cesson.widget.ALERTES_VISIBLES
import com.yogistudio.cesson.widget.Picto
import com.yogistudio.cesson.widget.alerteCollecte
import com.yogistudio.cesson.widget.alerteFavori
import com.yogistudio.cesson.widget.alerteTrain
import com.yogistudio.cesson.widget.alertesVigilance
import com.yogistudio.cesson.widget.bandeau
import com.yogistudio.cesson.widget.invitation
import com.yogistudio.cesson.widget.meteoWidget
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant

/** Le widget sur une ligne : météo du jour, alertes triées, soleil. */
class BandeauWidgetTest {
    private fun <T> lire(chemin: String, s: KSerializer<T>): T =
        JsonCesson.decodeFromString(FichierModule.serializer(s), File(chemin).readText()).donnees

    private val maintenant = Instant.parse("2026-12-19T09:00:00Z")

    private fun jour(debut: String, fin: String, vararg p: Pair<String, CouleurVigilance>) = JourVigilance("J", Instant.parse(debut), Instant.parse(fin),
        phenomenes = p.map { (id, c) -> PhenomeneVigilance(id, mapOf("1" to "vent violent", "2" to "pluie-inondation", "4" to "crues").getValue(id), c) })

    private val vigilance = DonneesVigilanceMeteo("Ille-et-Vilaine", maintenant, listOf(
        jour("2026-12-18T23:00:00Z", "2026-12-19T23:00:00Z", "1" to CouleurVigilance.JAUNE, "4" to CouleurVigilance.ORANGE),
        jour("2026-12-19T23:00:00Z", "2026-12-20T23:00:00Z", "1" to CouleurVigilance.ORANGE, "2" to CouleurVigilance.JAUNE)))

    @Test
    fun unPictogrammeParPhenomeneAuPlusFortSansLesCrues() {
        val b = bandeau(maintenant, null, alertesVigilance(vigilance, maintenant, CouleurVigilance.JAUNE))
        assertEquals(listOf(Picto.VENT, Picto.PLUIE), b.alertes.map { it.picto })
        assertEquals("Vent violent" to "Orange demain", b.alertes[0].titre to b.alertes[0].detail)
    }

    @Test
    fun laSourceDeLaVigilanceSuitLeBandeau() {
        assertEquals("Source : Météo-France, bulletin du 19/12 à 10h00", bandeau(maintenant, null, emptyList(), vigilance.mentionSource()).source)
        assertNull(bandeau(maintenant, null, emptyList()).source)
    }

    @Test
    fun leSeuilChoisiEcarteLeJaune() =
        assertEquals(listOf(Picto.VENT), alertesVigilance(vigilance, maintenant, CouleurVigilance.ORANGE).map { it.picto })

    @Test
    fun soleilDeCessonEnHeureDHorloge() {
        val b = bandeau(maintenant, null, emptyList())
        assertTrue(b.lever!!.startsWith("8h5") && b.coucher!!.startsWith("17h1"))
    }

    @Test
    fun meteoDuJourSeulement() {
        val d = lire("../environnement/src/androidHostTest/resources/meteo.json", DonneesMeteo.serializer())
        val m = meteoWidget(d, d.actuelle.horodatage.plusSeconds(600))
        assertNotNull(m)
        assertTrue(m!!.let { it.temperature in it.min..it.max })
        assertEquals(Math.round(d.actuelle.ventKmh).toInt(), m!!.vent)
        assertNull(meteoWidget(d, maintenant)) // données d'un autre mois : rien plutôt qu'une vieille météo
    }

    @Test
    fun collecteLaVeilleAuSoir() {
        val d = lire("../pratique/src/androidHostTest/resources/collecte.json", DonneesCollecte.serializer())
        assertEquals("Bac gris", alerteCollecte(bacsARappeler(d, Instant.parse("2026-11-22T17:00:00Z")))?.titre)
        assertNull(alerteCollecte(bacsARappeler(d, Instant.parse("2026-11-22T09:00:00Z"))))
    }

    @Test
    fun trainsEtFavorisEnDeuxLignes() {
        alerteTrain(AlerteTrain("c", "Train de 7h08 supprimé", "")).let { assertEquals("Train de 7h08" to "Supprimé", it.titre to it.detail) }
        alerteTrain(AlerteTrain("c", "Train de 7h08 : +10 min", "")).let { assertEquals("Train de 7h08" to "+10 min", it.titre to it.detail) }
        alerteFavori(RappelSpectacle("x|1h|d", "À 20h00 : Cyrano", "")).let { assertEquals("Cyrano" to "À 20h00", it.titre to it.detail) }
        alerteFavori(RappelSpectacle("x|Annulé", "Cyrano : annulé", "")).let { assertEquals("Cyrano" to "Annulé", it.titre to it.detail) }
    }

    @Test
    fun aujourdhuiPuisSortirPuisLeReste() {
        val bac = alerteCollecte(bacsARappeler(lire("../pratique/src/androidHostTest/resources/collecte.json", DonneesCollecte.serializer()),
            Instant.parse("2026-11-22T17:00:00Z")))!!
        val sortie = alerteFavori(RappelSpectacle("x|1h|d", "À 20h00 : Cyrano", ""))
        val train = alerteTrain(AlerteTrain("c", "Train de 7h08 supprimé", ""))
        val b = bandeau(maintenant, null, listOf(bac, sortie, train) + alertesVigilance(vigilance, maintenant, CouleurVigilance.JAUNE))
        assertEquals(listOf(Picto.VENT, Picto.TRAIN, Picto.PLUIE, Picto.FAVORI, Picto.COLLECTE), b.alertes.map { it.picto })
        assertEquals("+3 dans l'app", invitation(b.alertes.size, ALERTES_VISIBLES))
        assertNull(invitation(2, ALERTES_VISIBLES))
    }
}
