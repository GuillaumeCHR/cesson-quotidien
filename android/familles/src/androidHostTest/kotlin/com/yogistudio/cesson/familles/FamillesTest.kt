package com.yogistudio.cesson.familles

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fichier publié par le backend le 15 nov. 2026 : menus de novembre, actualités publiques du portail. */
class FamillesTest {
    private val d = JsonCesson.decodeFromString(
        FichierModule.serializer(DonneesFamilles.serializer()), File("src/androidHostTest/resources/familles.json").readText()).donnees

    @Test
    fun semaineAVenir() {
        val jours = joursDeMenu(d, LocalDate.of(2026, 11, 15)) // un dimanche
        assertEquals(LocalDate.of(2026, 11, 16), jours.first().jour)
        assertEquals(5, jours.size)
        assertEquals(listOf("Entrée", "Plat", "Laitage", "Dessert", "Goûter"), jours.first().rubriques().map { it.first })
    }

    @Test
    fun apresLeDejeunerLeJourSuivant() {
        val lundi = LocalDate.of(2026, 11, 16)
        val jours = joursDeMenu(d, lundi)
        assertEquals(0, jourParDefaut(jours, lundi, LocalTime.of(9, 0)))
        assertEquals(1, jourParDefaut(jours, lundi, LocalTime.of(15, 0)))
    }

    @Test
    fun actualitesPubliques() {
        assertTrue(d.actualites.isNotEmpty())
        assertTrue(d.actualites.none { it.titre.startsWith("Menu", ignoreCase = true) })
    }

    // --- Vacances scolaires -------------------------------------------------------------------------

    private val vacances = JsonCesson.decodeFromString(
        FichierModule.serializer(DonneesVacances.serializer()), File("src/androidHostTest/resources/vacances_scolaires.json").readText()).donnees

    /** Menus de décembre (14-18) et de la reprise (4-8 janvier), plus une mention « vacances » le 21/12. */
    private fun menu(j: String, note: String? = null) =
        MenuDuJour(jour = LocalDate.parse(j), plat = if (note == null) listOf("Plat") else emptyList(), note = note)
    private val autourDeNoel = DonneesFamilles(menus = listOf("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17",
        "2026-12-18").map { menu(it) } + menu("2026-12-21", "Vacances scolaires") +
        listOf("2027-01-04", "2027-01-05", "2027-01-06", "2027-01-07", "2027-01-08").map { menu(it) })

    @Test
    fun avantLesVacancesOnCoupeEtOnAnnonce() {
        val vue = vueMenus(autourDeNoel, vacances, LocalDate.of(2026, 12, 16))
        assertEquals(listOf(16, 17, 18), vue.jours.map { it.jour.dayOfMonth })
        assertEquals(null, vue.enCours)
        assertEquals("Puis vacances de Noël à partir du samedi 19 décembre, reprise le lundi 4 janvier.",
            texteVacancesEnsuite(vue.ensuite!!, vue.centreEnsuite))
    }

    @Test
    fun pendantLesVacancesLaReprise() {
        val noel = LocalDate.of(2026, 12, 22)
        val vue = vueMenus(autourDeNoel, vacances, noel)
        assertEquals("Vacances de Noël", vue.enCours!!.nom)
        assertEquals(LocalDate.of(2027, 1, 4), vue.jours.first().jour) // la mention du 21/12 est écartée
        assertEquals(5, vue.jours.size)
        assertEquals("Pas de cantine jusqu'au dimanche 3 janvier, reprise le lundi 4 janvier.",
            texteVacancesEnCours(vue.enCours!!, noel, vue.centreEnCours))
        assertTrue(pucePorteLeMois(vue.jours.first().jour, noel))
    }

    @Test
    fun pendantLesVacancesRepriseNonPubliee() {
        val sansJanvier = autourDeNoel.copy(menus = autourDeNoel.menus.filter { it.jour.year == 2026 })
        val vue = vueMenus(sansJanvier, vacances, LocalDate.of(2026, 12, 22))
        assertTrue(vue.jours.isEmpty())
        assertEquals("Vacances de Noël", vue.enCours!!.nom)
    }

    @Test
    fun vraiMenuPendantLesVacancesGarde() {
        val avecCentre = autourDeNoel.copy(menus = autourDeNoel.menus + menu("2026-12-23"))
        val vue = vueMenus(avecCentre, vacances, LocalDate.of(2026, 12, 22))
        assertEquals(LocalDate.of(2026, 12, 23), vue.jours.first().jour)
        assertEquals(LocalDate.of(2026, 12, 23), vue.centreEnCours!!.dernierJour)
        assertTrue(LocalDate.of(2026, 12, 23) in vue.centre)
    }

    // --- Centre de loisirs : menu de décembre 2026 (21-24 servis, 25 « Noël », semaine du 28 vide) ----------

    private val decembre = DonneesFamilles(menus = listOf("2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17",
        "2026-12-18", "2026-12-21", "2026-12-22", "2026-12-23", "2026-12-24").map { menu(it) } + menu("2026-12-25", "Noël"))

    @Test
    fun avantLesVacancesLeCentreDeLoisirsSuit() {
        val auj = LocalDate.of(2026, 12, 17)
        val vue = vueMenus(decembre, vacances, auj)
        assertEquals(listOf(17, 18, 21, 22, 23), vue.jours.map { it.jour.dayOfMonth })
        assertEquals(setOf(21, 22, 23), vue.centre.map { it.dayOfMonth }.toSet())
        assertEquals("Puis vacances de Noël : centre de loisirs jusqu'au jeudi 24 décembre, cantine fermée du lundi " +
            "28 décembre au dimanche 3 janvier, reprise le lundi 4 janvier.", texteVacancesEnsuite(vue.ensuite!!, vue.centreEnsuite))
    }

    @Test
    fun premiereSemaineCentreDeLoisirs() {
        val auj = LocalDate.of(2026, 12, 22)
        // Le menu de janvier publié ne se colle pas au jeudi 24 : les puces s'arrêtent à la fermeture.
        val avecJanvier = decembre.copy(menus = decembre.menus + menu("2027-01-04"))
        val vue = vueMenus(avecJanvier, vacances, auj)
        assertEquals(listOf(22, 23, 24), vue.jours.map { it.jour.dayOfMonth }) // le 25 (Noël) est écarté
        assertEquals("Centre de loisirs jusqu'au jeudi 24 décembre, cantine fermée du lundi 28 décembre au dimanche " +
            "3 janvier, reprise le lundi 4 janvier.", texteVacancesEnCours(vue.enCours!!, auj, vue.centreEnCours))
    }

    @Test
    fun deuxiemeSemaineCantineFermee() {
        val auj = LocalDate.of(2026, 12, 29)
        val vue = vueMenus(decembre.copy(menus = decembre.menus + menu("2027-01-04")), vacances, auj)
        assertEquals(null, vue.centreEnCours)
        assertEquals(LocalDate.of(2027, 1, 4), vue.jours.first().jour)
        assertTrue(vue.centre.isEmpty())
        assertEquals("Pas de cantine jusqu'au dimanche 3 janvier, reprise le lundi 4 janvier.",
            texteVacancesEnCours(vue.enCours!!, auj, vue.centreEnCours))
    }

    @Test
    fun fermetureInconnueSiLeMoisNEstPasPublie() {
        // Vacances d'hiver à cheval sur deux mois : sans le menu de mars, on n'annonce pas de fermeture.
        val hiver = vacances.periodes.first { it.nom.contains("Hiver", ignoreCase = true) }
        val dernierDeFevrier = hiver.du.withDayOfMonth(hiver.du.lengthOfMonth())
        val jours = generateSequence(hiver.du) { it.plusDays(1) }.takeWhile { !it.isAfter(dernierDeFevrier) }
            .filter { it.dayOfWeek.value <= 5 }.map { menu(it.toString()) }.toList()
        val c = centreDeLoisirs(jours, hiver)!!
        assertEquals(null, c.fermeDu)
    }

    @Test
    fun semaineOrdinaireSansMois() {
        val vue = vueMenus(d, vacances, LocalDate.of(2026, 11, 16))
        assertEquals(5, vue.jours.size)
        assertEquals(null, vue.ensuite)
        assertTrue(vue.jours.none { pucePorteLeMois(it.jour, LocalDate.of(2026, 11, 16)) })
    }

    @Test
    fun toutesLesPeriodesBienEcrites() {
        val textes = vacances.periodes.map { texteVacancesEnCours(it, it.du) }
        textes.forEach { println(it) }
        assertEquals("Pas de cantine jusqu'au dimanche 7 mars, reprise le lundi 8 mars.", textes[1])
        assertEquals("Pas de cantine aujourd'hui, reprise le lundi 10 mai.", textes[3]) // pont de l'Ascension
        assertEquals("Pas de cantine jusqu'au mercredi 1er septembre, reprise le jeudi 2 septembre.", textes[4])
        assertEquals(listOf("Vacances de Noël", "Vacances d'hiver", "Vacances de printemps", "Pont de l'Ascension",
            "Vacances d'été", "Vacances de la Toussaint", "Vacances de Noël", "Vacances d'hiver"), vacances.periodes.map { it.nomAffiche })
        assertEquals("Puis vacances d'été à partir du samedi 3 juillet, reprise le jeudi 2 septembre.",
            texteVacancesEnsuite(vacances.periodes[4]))
    }

    @Test
    fun `date des actualités comme celles de la ville`() {
        val auj = LocalDate.of(2026, 12, 8)
        assertEquals("Aujourd'hui", formaterDateActu(auj, auj))
        assertEquals("Hier", formaterDateActu(auj.minusDays(1), auj))
        assertEquals("27 avr.", formaterDateActu(LocalDate.of(2026, 4, 27), auj))
        assertEquals("18 nov. 2020", formaterDateActu(LocalDate.of(2020, 11, 18), auj))
        val actu = ActuFamille(id = "1", titre = "t", lien = "l", publie_le = auj.minusDays(3))
        assertTrue(estRecente(actu, auj))
        assertTrue(!estRecente(actu.copy(publie_le = auj.minusDays(10)), auj))
        assertTrue(!estRecente(actu.copy(publie_le = null), auj))
    }
}
