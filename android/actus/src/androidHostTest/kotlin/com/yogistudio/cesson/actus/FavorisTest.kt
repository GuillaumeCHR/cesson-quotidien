package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import com.yogistudio.cesson.core.ui.FuseauCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavorisTest {
    private val suzane = Evenement(id = "openagenda:1", titre = "Suzane", du = LocalDate.of(2026, 11, 19),
        au = LocalDate.of(2026, 11, 19), horaires = "20h00 – 22h00", lieu = "Carré Sévigné", lien = "https://x", saison = true)
    private val agenda = DonneesAgenda(listOf(suzane))
    private fun a(jour: Int, h: Int, m: Int = 0): Instant = ZonedDateTime.of(2026, 11, jour, h, m, 0, 0, FuseauCesson).toInstant()
    private val film = Film("Le Mage du Kremlin", seances = listOf(Seance(a(19, 20, 30), version = "VF"), Seance(a(20, 14, 0))))
    private val cinema = DonneesCinema(salle = "Cinéma Le Sévigné", films = listOf(film), grille = "https://x")

    @Test fun debutDesSpectacles() {
        assertEquals(a(19, 20), debutSpectacle(suzane))
        assertEquals(a(19, 9, 30), debutSpectacle(suzane.copy(horaires = "9h30")))
        assertEquals(a(19, 17), debutSpectacle(suzane.copy(horaires = "17h")))
        assertNull(debutSpectacle(suzane.copy(horaires = null)))
        assertNull(debutSpectacle(suzane.copy(au = LocalDate.of(2026, 11, 22))))  // exposition sur plusieurs jours
    }

    @Test fun cleDesSeances() {
        val cle = cleFavoriSeance(film, film.seances[0])
        assertTrue(cle.startsWith(PREFIXE_FAVORI_SEANCE) && "|" !in cle)
        assertEquals(a(19, 20, 30), debutSeanceFavorite(cle))
        assertNull(debutSeanceFavorite("openagenda:1"))
    }

    @Test fun animationsDeLaMediatheque() {
        val conte = Animation("bw:1", "Heure du conte", seances = listOf(SeanceAnimation(a(21, 10, 30)), SeanceAnimation(a(28, 10, 30))),
            lien = "https://x")
        val cle = cleFavoriAnimation(conte, conte.seances[0])
        assertTrue(cle.startsWith(PREFIXE_FAVORI_ANIMATION) && "|" !in cle)
        assertEquals(a(21, 10, 30), debutSeanceFavorite(cle))
        val e = echeancesFavoris(setOf(cle), mediatheque = DonneesMediatheque(listOf(conte))).single()
        assertEquals(a(21, 10, 30), e.debut)
        assertEquals("À 10h30 : Heure du conte", e.titre)
        assertEquals(1, rappelsUneHeureAvant(listOf(e), a(21, 9, 45), emptySet()).size)
    }

    @Test fun uneHeureAvant() {
        val seance = cleFavoriSeance(film, film.seances[0])
        val e = echeancesFavoris(setOf(suzane.id, seance), agenda = agenda, cinema = cinema)
        assertEquals(2, e.size)
        // 18h59 : rien ; 19h00 : le spectacle de 20h ; 19h40 : la séance de 20h30 (le spectacle est déjà rappelé).
        assertEquals(emptyList<RappelSpectacle>(), rappelsUneHeureAvant(e, a(19, 18, 59), emptySet()))
        val r = rappelsUneHeureAvant(e, a(19, 19), emptySet()).single()
        assertEquals("À 20h00 : Suzane", r.titre)
        val s = rappelsUneHeureAvant(e, a(19, 19, 40), setOf(r.cle)).single()
        assertEquals("À 20h30 : Le Mage du Kremlin", s.titre)
        assertEquals("Cinéma Le Sévigné, en VF. Bonne séance !", s.texte)
        assertTrue(s.cle.startsWith("$seance|"))
        // Après le début : trop tard, plus de rappel.
        assertEquals(emptyList<RappelSpectacle>(), rappelsUneHeureAvant(e, a(19, 20, 31), setOf(r.cle)))
        assertEquals(a(19, 19), prochainRappelUneHeureAvant(e, a(19, 10)))
        assertEquals(a(19, 19, 30), prochainRappelUneHeureAvant(e, a(19, 19, 5)))
    }

    @Test fun pasDeRappelPourUnSpectacleAnnule() {
        val annule = DonneesAgenda(listOf(suzane.copy(statut = "Annulé")))
        assertEquals(emptyList<Echeance>(), echeancesFavoris(setOf(suzane.id), agenda = annule))
    }
}
