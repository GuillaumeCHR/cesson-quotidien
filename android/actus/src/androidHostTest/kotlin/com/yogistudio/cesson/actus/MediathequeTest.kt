package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediathequeTest {
    private fun seance(debut: String, fin: String? = null) = SeanceAnimation(Instant.parse(debut), fin?.let { Instant.parse(it) })

    private val ecriture = Animation(
        id = "1448321", titre = "Atelier d'écriture créative", lien = "https://www.billetweb.fr/atelier-decriture211",
        seances = listOf(seance("2026-12-08T17:30:00Z", "2026-12-08T19:30:00Z"), seance("2027-01-05T17:30:00Z"),
            seance("2027-02-02T17:30:00Z"), seance("2027-03-16T17:30:00Z"), seance("2027-04-13T16:30:00Z")),
    )
    private val noel = Animation(id = "1501229", titre = "Atelier créatif de Noël", lien = "https://www.billetweb.fr/atelier-creatif54",
        seances = listOf(seance("2026-12-23T14:00:00Z")))

    @Test
    fun `libelle de seance en heure de Paris`() {
        assertEquals("Mar. 8 déc. · 18h30-20h30", libelleSeance(ecriture.seances[0]))
        assertEquals("Mer. 23 déc. · 15h", libelleSeance(noel.seances[0]))
        assertEquals("Mar. 13 avr. · 18h30", libelleSeance(ecriture.seances[4]))  // heure d'été
    }

    @Test
    fun `seances suivantes`() {
        assertEquals("Aussi le 5 janv., le 2 févr. et le 16 mars", autresSeances(ecriture))
        assertNull(autresSeances(noel))
    }

    @Test
    fun `seances passees retirees et tri par prochaine seance`() {
        val d = DonneesMediatheque(listOf(ecriture, noel))
        val apres = prochainesAnimations(d, Instant.parse("2026-12-09T12:00:00Z"))
        assertEquals(listOf("1501229", "1448321"), apres.map { it.id })
        assertEquals(Instant.parse("2027-01-05T17:30:00Z"), apres[1].seances[0].debut)
        // Sans heure de fin : affichée jusqu'à une heure après le début.
        assertEquals(1, prochainesAnimations(d, Instant.parse("2026-12-23T14:30:00Z")).count { it.id == "1501229" })
        assertEquals(0, prochainesAnimations(d, Instant.parse("2026-12-23T15:30:00Z")).count { it.id == "1501229" })
    }

    @Test
    fun `doublons de l'agenda retires, le reste de la mediatheque garde`() {
        val jour = LocalDate.of(2026, 12, 8)
        fun ev(id: String, titre: String, du: LocalDate = jour, au: LocalDate = du) =
            Evenement(id = id, titre = titre, du = du, au = au, lien = "https://openagenda.com/$id", famille = "mediatheque",
                lieu = "Médiathèque de la ville de Cesson-Sévigné Pont des Arts")
        val atelier = ev("1", "Atelier d'écriture")
        val autreJour = ev("2", "Atelier d'écriture", du = jour.plusDays(2))
        val expo = ev("3", "Exposition Dans l'atelier du typographe", du = jour.minusDays(30), au = jour.plusDays(11))
        val plumes = ev("4", "Plumes à lire", du = jour.plusDays(3))
        val animations = listOf(ecriture, noel)
        assertEquals(true, estAnimationMediatheque(atelier, animations))
        assertEquals(false, estAnimationMediatheque(autreJour, animations))
        assertEquals(false, estAnimationMediatheque(expo, animations))
        val restants = agendaParJour(DonneesAgenda(listOf(atelier, expo, plumes)), null, jour, animations).flatMap { it.second }
        assertEquals(listOf("3", "4"), restants.map { it.id })
    }
}
