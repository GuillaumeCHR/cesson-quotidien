package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fichier publié par le backend le 21 déc. 2026 : Cesson, Thorigné-Fouillard et la Plaine de Baud. */
class DecheterieTest {
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesDecheterie.serializer()),
        File("src/androidHostTest/resources/decheterie.json").readText()).donnees

    @Test
    fun troisSitesEtLeurRepartition() {
        assertEquals(listOf("Cesson", "Thorigné-Fouillard", "la Plaine de Baud"), d.sites.map { it.nom })
        assertEquals("Seulement à Cesson", libelleSites(d.repartition.first().sites, d.sites))
        assertEquals(listOf("Souches", "Pneus", "Amiante"), d.repartition.first().dechets)
        val verre = d.repartition.first { "Verre" in it.dechets }
        assertEquals("À Thorigné-Fouillard et à la Plaine de Baud", libelleSites(verre.sites, d.sites))
        assertTrue("Végétaux" in d.partout)
        assertEquals(listOf("Plastiques rigides"), d.nullePart)
    }

    @Test
    fun ancienFichierSansVoisines() {
        val ancien = JsonCesson.decodeFromString(DonneesDecheterie.serializer(),
            """{"nom":"Déchetterie de Cesson-Sévigné","acceptes":["Végétaux"],"refuses":[],"reemploi":true}""")
        assertTrue(ancien.sites.isEmpty() && ancien.repartition.isEmpty())
    }
}
