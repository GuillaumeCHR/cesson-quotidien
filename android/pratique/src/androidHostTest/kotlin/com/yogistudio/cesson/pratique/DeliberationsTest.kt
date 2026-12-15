package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class DeliberationsTest {
    // Fichier publié par le serveur le 13/12/2026.
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesDeliberations.serializer()),
        File("src/androidHostTest/resources/deliberations.json").readText()).donnees

    @Test
    fun resumeEtDerniersObjets() {
        assertEquals("Dernier conseil : 20 novembre 2026 – 11 délibérations", resumeDernierConseil(d.seances.first()))
        val trois = derniersObjets(d)
        assertEquals(listOf("2026113CM", "2026112CM", "2026111CM"), trois.map { it.numero })
        assertEquals("Clôture du budget annexe production d'énergies renouvelables", trois.first().objet)
    }

    @Test
    fun aucunParticulierNomme() {
        val tous = d.seances.flatMap { it.deliberations }.joinToString(" ") { it.objet }
        assertFalse(tous.contains("GAPIHAN", ignoreCase = true))
        assertFalse(tous.contains("SOMSON", ignoreCase = true))
    }
}
