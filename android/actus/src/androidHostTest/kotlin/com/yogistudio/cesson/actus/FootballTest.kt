package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.ui.FuseauCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Instant

class FootballTest {
    // Collecte réelle du 26 déc. 2026.
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesFootball.serializer()),
        File("src/androidHostTest/resources/football.json").readText()).donnees

    @Test
    fun prochainsMatchsADomicile() {
        val m = prochainsMatchs(d, Instant.parse("2026-12-26T10:00:00Z"))
        assertEquals(7, m.size)
        assertEquals("Saint-Brieuc Ginglin", m.first().adversaire)
        assertEquals("18h", heureMatch(m.first()))
        assertEquals("Lannion", prochainsMatchs(d, Instant.parse("2027-01-24T08:00:00Z")).first().adversaire)
    }

    @Test
    fun dernierMatchADomicileOuALExterieur() {
        val m = d.dernier!!
        assertEquals("Dernier match : défaite 1-2 contre Rennes B, à domicile, le 12 décembre.", phraseDernierMatch(m))
        assertEquals("Dernier match : victoire 3-0 contre Vannes, à l'extérieur, le 12 décembre.",
            phraseDernierMatch(m.copy(domicile = false, adversaire = "Vannes", scoreCesson = 3, scoreAdversaire = 0)))
    }

    @Test
    fun rappelsLaVeilleEtUneHeureAvant() {
        val match = d.aVenir.first()
        val cle = match.cleFavori(ClubMatchs.FOOTBALL)
        assertEquals("football:national-2-12e-journee-saint-brieuc-ginglin", cle)
        assertTrue(estFavoriMatch(cle))
        assertFalse(estFavoriMatch("cinema:1@Film"))
        val r = rappelsMatchs(d, setOf(cle), ZonedDateTime.of(2027, 1, 22, 18, 0, 0, 0, FuseauCesson), emptySet()).single()
        assertEquals("Demain 18h : Cesson – Saint-Brieuc Ginglin", r.titre)
        assertEquals("Football, 12e journée, au stade Roger Belliard. Allez Cesson !", r.texte)
        val e = echeancesFavoris(setOf(cle), matchs = listOf(d)).single()
        assertEquals("À 18h00 : Cesson – Saint-Brieuc Ginglin", e.titre)
        // Un favori de handball ne déclenche rien au football, même avec le même identifiant.
        assertTrue(echeancesFavoris(setOf(match.cleFavori(ClubMatchs.HANDBALL)), matchs = listOf(d)).isEmpty())
    }
}
