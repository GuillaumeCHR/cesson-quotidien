package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.modele.Coord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

class ArretsProchesTest {
    private val mairie = Coord(48.1213, -1.6027)
    private fun arret(nom: String, vararg quais: Pair<Double, Double>) = ArretStar(nom, quais = quais.map { listOf(it.first, it.second) })

    @Test
    fun duPlusProcheAuPlusLoinParLeQuaiLePlusProche() {
        val reseau = listOf(
            arret("Moyen", 48.1240 to -1.6027),                       // 300 m
            arret("Deux quais", 48.1300 to -1.6027, 48.1222 to -1.6027), // 960 m et 100 m : le second compte
            arret("Trop loin", 48.1500 to -1.6027),                   // 3,2 km
            arret("Sans position"),
        )
        val proches = arretsProches(reseau, mairie, 5)
        assertEquals(listOf("Deux quais", "Moyen"), proches.map { it.arret.nom })
        assertEquals(99.5, proches.first().distance, 1.0)
        // L'itinéraire mène au quai le plus proche, pas à l'autre.
        assertEquals("google.navigation:q=48.1222,-1.6027&mode=w", lienAPied(proches.first().quai))
        assertEquals(listOf(2, 5), proches.map { it.minutesAPied })
        assertEquals(1, arretsProches(reseau, mairie, 1).size)
    }

    @Test
    fun positionDUneAutreCarteRefusee() {
        val appui = 1_000_000L
        assertFalse(positionPourLaCarte(null, Instant.fromEpochSeconds(appui)))        // bouton jamais touché
        assertFalse(positionPourLaCarte(appui, null))
        assertFalse(positionPourLaCarte(appui, Instant.fromEpochSeconds(appui - 600))) // relevée pour une autre liste
        assertTrue(positionPourLaCarte(appui, Instant.fromEpochSeconds(appui - 50)))
        assertTrue(positionPourLaCarte(appui, Instant.fromEpochSeconds(appui + 3)))
    }

    @Test
    fun couleursDeToutLeReseau() {
        val cesson = LigneStar("1002", "b", "b", Mode.METRO, couleur = "#00893e", couleurTexte = "#ffffff")
        // Données d'un serveur pas encore à jour : les lignes de Cesson gardent leur couleur.
        assertEquals("#00893e", DonneesLignesStar(listOf(cesson)).couleursParLigne()["b"]?.fond)
        val d = DonneesLignesStar(listOf(cesson), couleurs = mapOf("a" to CouleurLigne("#ee1d23", "#ffffff")))
        assertEquals(setOf("a", "b"), d.couleursParLigne().keys)
    }
}
