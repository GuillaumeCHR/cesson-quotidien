package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fichier publié par le backend le 15 déc. 2026 (30 premiers tracés de pistes). */
class VeloTest {
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesVelo.serializer()),
        File("src/androidHostTest/resources/velo.json").readText()).donnees

    @Test
    fun protegesEnTete() {
        assertEquals(122, d.parkings.size)
        assertEquals(5, d.parkings.takeWhile { it.protege }.size)
        assertEquals("100 places · Abonnement Korrigo", d.parkings.first().detail())
    }

    @Test
    fun gonflageLePlusProcheDeLaGare() {
        val gare = Coord(48.1128, -1.6022)
        assertEquals("Gare de Cesson", parProximite(d.gonflages, gare) { it.lieu }.first().first.lieu.nom)
        assertEquals(1, d.gonflages.count { it.reparation })
    }

    @Test
    fun tracesLatitudePuisLongitude() {
        assertEquals(30, d.pistes.size)
        assertTrue(d.pistes.all { p -> p.trace.size >= 2 && p.trace.all { (lat, lon) -> lat in 48.0..48.2 && lon in -1.7..-1.5 } })
    }
}
