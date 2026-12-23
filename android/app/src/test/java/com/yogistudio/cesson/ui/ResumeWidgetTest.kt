package com.yogistudio.cesson.ui

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.pratique.DonneesCollecte
import com.yogistudio.cesson.transport.DonneesTrains
import com.yogistudio.cesson.widget.Picto
import com.yogistudio.cesson.widget.TuileWidget
import com.yogistudio.cesson.widget.choisirTuiles
import com.yogistudio.cesson.widget.informations
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Tuiles du grand format du widget, sur les fichiers réels publiés par le backend (ressources de test des autres modules). */
class ResumeWidgetTest {
    private fun <T> lire(chemin: String, s: KSerializer<T>): T =
        JsonCesson.decodeFromString(FichierModule.serializer(s), File(chemin).readText()).donnees

    private val collecte = lire("../pratique/src/androidHostTest/resources/collecte.json", DonneesCollecte.serializer())
    private val trains = lire("../transport/src/androidHostTest/resources/trains.json", DonneesTrains.serializer())

    private fun tuile(p: Picto, titre: String = p.name) = TuileWidget(p, titre, "", 0, glypheClair = true)

    @Test
    fun prochaineCollecte() {
        val r = informations(Instant.parse("2026-11-22T17:00:00Z"), null, null, null, collecte)
        assertEquals(listOf("Bac gris" to "Demain"), r.map { it.titre to it.detail })
    }

    @Test
    fun prochainsTrainsEnHeureDHorloge() {
        // Dimanche 15 nov. 2026, 10h : prochains trains de la journée dans chaque direction.
        val r = informations(Instant.parse("2026-11-15T09:00:00Z"), null, null, trains, null)
        assertEquals(2, r.size)
        assertTrue(r.any { it.titre == "Train → Rennes" } && r.all { Regex("\\d{1,2}h\\d{2}").containsMatchIn(it.detail) })
    }

    @Test
    fun sansDonneesAucuneTuile() = assertTrue(informations(Instant.EPOCH, null, null, null, null).isEmpty())

    @Test
    fun lesAlertesPassentDevantLesInformations() {
        val infos = listOf(tuile(Picto.BUS), tuile(Picto.TRAIN), tuile(Picto.COLLECTE), tuile(Picto.METRO))
        val t = choisirTuiles(listOf(tuile(Picto.VENT), tuile(Picto.COLLECTE, "Bac gris ce soir")), infos, 4)
        assertEquals(listOf("VENT", "Bac gris ce soir", "BUS", "TRAIN"), t.visibles.map { it.titre })
        assertEquals("METRO", choisirTuiles(listOf(tuile(Picto.COLLECTE)), infos, 4).visibles.last().titre) // collecte dite une fois
        assertEquals(0, t.alertesCachees)
    }

    @Test
    fun tropDAlertesLaDernierePlaceInviteAOuvrirLApp() {
        val t = choisirTuiles(List(6) { tuile(Picto.VENT, "$it") }, listOf(tuile(Picto.BUS)), 4)
        assertEquals(listOf("0", "1", "2"), t.visibles.map { it.titre })
        assertEquals(3, t.alertesCachees)
    }
}
