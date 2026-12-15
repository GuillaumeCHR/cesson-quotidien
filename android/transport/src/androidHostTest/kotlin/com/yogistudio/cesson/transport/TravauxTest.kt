package com.yogistudio.cesson.transport

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TravauxTest {
    // Publié par le backend le 4 décembre 2026 (instantané réel de Rennes Métropole).
    private val texte = File("src/androidHostTest/resources/travaux.json").readText()
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesTravaux.serializer()), texte).donnees
    private val le4 = LocalDate.of(2026, 12, 4)

    private fun chantier(debut: String, fin: String, fermeture: Boolean = false, gene: Gene = Gene.NULLE) =
        Chantier(0, "Rue", mesures = listOf("Voie rétrécie"), fermeture = fermeture, gene = gene,
            debut = LocalDate.parse(debut), fin = LocalDate.parse(fin))

    @Test
    fun instantaneReel() {
        val v = vueTravaux(d, le4)
        assertEquals("40 Rue de Rennes, Rond-point, Rue du Taillis", v.enCours.first().lieu)
        assertEquals(Gene.A_EVITER, v.enCours.first().gene)
        assertTrue(v.aVenir.all { it.debut.isAfter(le4) })
        assertEquals("Avenue de la Touraudais", v.aVenir.first().lieu)
    }

    @Test
    fun chantierFiniRetire() {
        // Le 19 décembre, l'app n'a peut-être pas encore reçu la collecte du jour : les chantiers finis la veille partent.
        val v = vueTravaux(d, LocalDate.of(2026, 12, 19))
        assertTrue((v.enCours + v.aVenir).all { !it.fin.isBefore(LocalDate.of(2026, 12, 19)) })
    }

    @Test
    fun resume() {
        assertEquals("Aucun chantier sur la voirie de Cesson aujourd'hui.", resumeTravaux(emptyList()))
        val barree = chantier("2026-12-01", "2026-12-09", fermeture = true)
        val autre = chantier("2026-12-01", "2026-12-09")
        assertEquals("1 rue barrée, 2 autres chantiers aujourd'hui.", resumeTravaux(listOf(barree, autre, autre)))
        assertEquals("2 chantiers aujourd'hui.", resumeTravaux(listOf(autre, autre)))
        assertEquals("2 rues barrées aujourd'hui.", resumeTravaux(listOf(barree, barree)))
    }

    @Test
    fun periodes() {
        assertEquals("jusqu'au mercredi 9 décembre", periode(chantier("2026-11-26", "2026-12-09"), le4))
        assertEquals("aujourd'hui seulement", periode(chantier("2026-12-04", "2026-12-04"), le4))
        assertEquals("jusqu'à demain", periode(chantier("2026-12-01", "2026-12-05"), le4))
        assertEquals("demain", periode(chantier("2026-12-05", "2026-12-05"), le4))
        assertEquals("mercredi 9 décembre", periode(chantier("2026-12-09", "2026-12-09"), le4))
        assertEquals("du 10 au 11 décembre", periode(chantier("2026-12-10", "2026-12-11"), le4))
        assertEquals("du 28 décembre au 1er janvier", periode(chantier("2026-12-28", "2027-01-01"), le4))
        assertEquals("à partir de demain, jusqu'au vendredi 18 décembre", periode(chantier("2026-12-05", "2026-12-18"), le4))
        assertEquals("jusqu'au vendredi 1er janvier", periode(chantier("2026-12-01", "2027-01-01"), le4))
    }

    @Test
    fun notable() {
        assertTrue(chantier("2026-12-01", "2026-12-09", fermeture = true).notable())
        assertTrue(chantier("2026-12-01", "2026-12-09", gene = Gene.LIMITEE).notable())
        assertTrue(!chantier("2026-12-01", "2026-12-09").notable())
    }

    @Test
    fun carteSecteursAEviterDabord() {
        val difficile = chantier("2026-12-01", "2026-12-09", gene = Gene.DIFFICILE).copy(id = 1)
        val limitee = chantier("2026-12-01", "2026-12-09", gene = Gene.LIMITEE).copy(id = 2)
        val aEviterDemain = chantier("2026-12-05", "2026-12-09", gene = Gene.A_EVITER).copy(id = 3)
        val aEviterLoin = chantier("2026-12-20", "2026-12-22", gene = Gene.A_EVITER).copy(id = 4)
        val sansGene = chantier("2026-12-01", "2026-12-09").copy(id = 5)
        val v = vueTravaux(DonneesTravaux(listOf(limitee, difficile, aEviterDemain, aEviterLoin, sansGene)), le4)
        val compact = v.pourCarte(le4, 3, 2)
        assertEquals(listOf(1), compact.enCours.map { it.id })
        assertEquals(listOf(3), compact.aVenir.map { it.id })
        assertEquals(listOf(1, 2, 3), v.pourCarte(le4, 7, 5).let { it.enCours + it.aVenir }.map { it.id })
    }
}
