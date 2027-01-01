package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Instant

class PerturbationsTest {
    /** Fichier publié par le backend le 1er janvier 2027, pendant la tempête Eric. */
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesTrains.serializer()),
        File("src/androidHostTest/resources/trains_tempete.json").readText()).donnees

    @Test
    fun uneNotificationParEpisodeAvecLeTexteDeLaSncf() {
        val n = notificationsPerturbations(d, ZONES_PERTURBATIONS, emptySet())
        assertEquals(listOf("2027-01-01|bretagne", "2027-01-01|paris"), n.map { it.cle })
        assertEquals("Tempête : trains perturbés en Bretagne", n[0].titre)
        assertTrue("aucun train du réseau BreizhGo ne circulera" in n[0].texte)
        assertEquals(listOf("2027-01-01|paris"), notificationsPerturbations(d, ZONES_PERTURBATIONS, setOf("2027-01-01|bretagne")).map { it.cle })
        assertTrue(d.annoncePerturbation)
    }

    @Test
    fun chaqueZoneSeSuitSeparement() {
        assertEquals(listOf("2027-01-01|bretagne"), notificationsPerturbations(d, setOf(ZONE_BRETAGNE), emptySet()).map { it.cle })
        assertEquals(listOf("2027-01-01|paris"), notificationsPerturbations(d, setOf(ZONE_PARIS), emptySet()).map { it.cle })
        assertTrue(notificationsPerturbations(d, emptySet(), emptySet()).isEmpty())
    }

    @Test
    fun controleToutesLesHeuresEnJournee() {
        fun prochain(t: String) = prochainControlePerturbations(Instant.parse(t)).toString()
        assertEquals("2027-01-01T12:20:00Z", prochain("2027-01-01T11:20:00Z"))
        assertEquals("2027-01-02T05:20:00Z", prochain("2027-01-01T21:30:00Z")) // 22h30 : demain 6h20
    }
}
