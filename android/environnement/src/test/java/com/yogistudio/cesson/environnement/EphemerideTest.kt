package com.yogistudio.cesson.environnement

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EphemerideTest {
    private val paris = FuseauParis
    private fun heureLocale(i: Instant?) = i!!.atZone(paris).toLocalTime()
    private fun entre(t: LocalTime, de: String, a: String) =
        assertTrue("$t hors de [$de, $a]", t >= LocalTime.parse(de) && t <= LocalTime.parse(a))

    @Test fun `fetes du calendrier, 29 fevrier compris`() {
        assertEquals(366, FETES_DU_JOUR.size)
        assertEquals(listOf("Gérald"), feteDu(LocalDate.of(2026, 12, 5)).prenoms)
        assertEquals(listOf("Auguste"), feteDu(LocalDate.of(2028, 2, 29)).prenoms)
        assertEquals(listOf("Aubin"), feteDu(LocalDate.of(2027, 3, 1)).prenoms)
        assertEquals("Noël", feteDu(LocalDate.of(2026, 12, 25)).evenement)
        assertEquals(listOf("Sylvestre"), feteDu(LocalDate.of(2026, 12, 31)).prenoms)
    }

    @Test fun `souhait au pluriel`() {
        assertNull(souhait(emptyList()))
        assertEquals("Bonne fête aux Gérald", souhait(listOf("Gérald")))
        assertEquals("Bonne fête aux Pierre et aux Paul", souhait(listOf("Pierre", "Paul")))
        assertEquals("Bonne fête aux Michel, aux Gabriel et aux Raphaël", souhait(listOf("Michel", "Gabriel", "Raphaël")))
    }

    @Test fun `paques et fetes mobiles`() {
        assertEquals(LocalDate.of(2024, 3, 31), paques(2024))
        assertEquals(LocalDate.of(2026, 4, 5), paques(2026))
        assertEquals(LocalDate.of(2027, 3, 28), paques(2027))
        assertEquals(listOf("Ascension"), fetesMobiles(LocalDate.of(2027, 5, 6)))
        assertEquals(listOf("Fête des mères"), fetesMobiles(LocalDate.of(2027, 5, 30)))
        assertEquals(listOf("Pentecôte"), fetesMobiles(LocalDate.of(2024, 5, 19)))
        assertEquals(listOf("Fête des mères"), fetesMobiles(LocalDate.of(2024, 5, 26)))
        // 2034 : Pentecôte le dernier dimanche de mai, fête des mères reportée au 4 juin.
        assertEquals(listOf("Pentecôte"), fetesMobiles(LocalDate.of(2034, 5, 28)))
        assertEquals(listOf("Fête des mères"), fetesMobiles(LocalDate.of(2034, 6, 4)))
        assertEquals(listOf("Fête des pères"), fetesMobiles(LocalDate.of(2027, 6, 20)))
    }

    @Test fun `soleil a Cesson`() {
        val hiver = ephemeride(LocalDate.of(2026, 12, 5), paris)
        entre(heureLocale(hiver.soleil.lever), "08:38", "08:42") // Open-Meteo : 8h40
        entre(heureLocale(hiver.soleil.coucher), "17:11", "17:15") // Open-Meteo : 17h13
        assertTrue(hiver.soleil.ecartVeille!! < Duration.ZERO)
        val ete = ephemeride(LocalDate.of(2027, 6, 21), paris)
        entre(heureLocale(ete.soleil.lever), "06:00", "06:15")
        entre(heureLocale(ete.soleil.coucher), "22:05", "22:20")
    }

    @Test fun `lune, saisons et changement d'heure`() {
        val e = ephemeride(LocalDate.of(2026, 12, 5), paris)
        assertTrue(e.lune.eclairee in 0..100)
        assertTrue(e.lune.prochaineLe > LocalDate.of(2026, 12, 6).atStartOfDay(paris).toInstant())
        assertEquals("Solstice d'hiver", e.prochaineSaison.nom)
        assertNull(e.saisonDuJour)
        assertNull(e.changementHeure)
        assertEquals("Solstice d'hiver", ephemeride(LocalDate.of(2026, 12, 21), paris).saisonDuJour?.nom)
        // Heure d'été 2027 : dimanche 28 mars ; annoncée dès le dimanche précédent… mais pas avant 7 jours.
        assertEquals(1, ephemeride(LocalDate.of(2027, 3, 27), paris).changementHeure?.second)
        assertEquals(-1, ephemeride(LocalDate.of(2027, 10, 31), paris).changementHeure?.second)
        assertNull(ephemeride(LocalDate.of(2027, 3, 20), paris).changementHeure)
    }

    @Test fun `formats`() {
        assertEquals("8 h 05", formaterDuree(Duration.ofMinutes(485)))
        assertEquals("+2 min", formaterEcart(Duration.ofSeconds(110)))
        assertEquals("−1 min", formaterEcart(Duration.ofSeconds(-70)))
        assertEquals("stable", formaterEcart(Duration.ofSeconds(20)))
    }
}
