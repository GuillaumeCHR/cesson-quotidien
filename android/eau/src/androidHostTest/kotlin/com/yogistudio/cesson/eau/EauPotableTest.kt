package com.yogistudio.cesson.eau

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fichier publié par le backend le 5 déc. 2026 : réseaux nord et sud de Cesson, derniers prélèvements conformes. */
class EauPotableTest {
    private val d = JsonCesson.decodeFromString(
        FichierModule.serializer(DonneesEauPotable.serializer()), File("src/androidHostTest/resources/eau_potable.json").readText()).donnees

    @Test fun deuxSecteurs() {
        assertEquals(listOf("Nord de Cesson", "Sud de Cesson"), d.secteurs.map { it.titre() })
        val nord = d.secteurs[0]
        assertTrue(nord.conforme)
        assertEquals(LocalDate.of(2026, 10, 27), nord.dernierPrelevement)
        assertEquals("21 analyses du réseau en 12 mois, dont 1 non conforme", nord.bilan())
        assertEquals("214 analyses du réseau en 12 mois, toutes conformes", d.secteurs[1].bilan())
        assertEquals("50 mg/L", nord.mesures.first { it.code == "nitrates" }.limite)
    }

    @Test fun durete() {
        assertEquals("eau douce", qualifierDurete(10.0))
        assertEquals("eau moyennement dure", qualifierDurete(15.5))
        assertEquals("eau très dure", qualifierDurete(45.0))
    }
}
