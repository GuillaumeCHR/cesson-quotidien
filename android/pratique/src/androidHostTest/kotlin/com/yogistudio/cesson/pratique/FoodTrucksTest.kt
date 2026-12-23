package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.temps.*
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.modele.Lieu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** Camions inventés : les vraies données appartiennent à HelloTrucks. */
class FoodTrucksTest {
    private val cdc = Coord(48.1309, -1.6246)
    private fun lieu(nom: String, c: Coord?) = Lieu(nom, nom, "food_truck", c)
    private fun passage(camion: String, jour: Int, debut: String, fin: String, c: Coord? = cdc, marche: Boolean = false) =
        PassageCamion(camion, jour, debut, fin, lieu("Place $camion", c), marche)

    private val d = DonneesFoodTrucks(
        camions = listOf("Alpha", "Beta", "Gamma").map { Camion(it, it, listOf("Pizza"), "https://hellotrucks.app/foodtruck/$it") },
        passages = listOf(
            passage("Alpha", 3, "11:30", "13:30"), passage("Beta", 3, "11:00", "14:00", Coord(48.1034, -1.6157)),
            passage("Gamma", 3, "12:00", "14:00", null), passage("Gamma", 5, "18:30", "00:30"),
            passage("Beta", 6, "08:00", "13:00", marche = true), passage("Alpha", 6, "08:30", "13:30", marche = true),
        ),
        joursFeries = listOf(JourFerie(LocalDate.of(2026, 12, 25), "Noël")),
    )
    private fun a(jour: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, jour, h, m)  // 16/12/2026 : mercredi

    @Test
    fun lesServicesTerminesDisparaissentPuisLaJourneeSuit() {
        assertEquals(listOf(16, 18, 19), journeesFoodTrucks(d, a(16, 9)).map { it.jour.dayOfMonth })
        assertEquals(listOf("Beta", "Gamma"), journeesFoodTrucks(d, a(16, 13, 30)).first().services.map { it.camion.nom })
        assertEquals(18, journeesFoodTrucks(d, a(16, 14)).first().jour.dayOfMonth)
        assertEquals(a(19, 0, 30), journeesFoodTrucks(d, a(18, 23)).first().services.single().fin)
    }

    @Test
    fun triParDistanceOuParHeure() {
        val services = journeesFoodTrucks(d, a(16, 9)).first().services
        fun noms(p: Coord?) = lignesFoodTrucks(services, p).map { it.services.single().camion.nom }
        assertEquals(listOf("Beta", "Alpha", "Gamma"), noms(null))
        assertEquals(listOf("Alpha", "Beta", "Gamma"), noms(cdc))  // sans coordonnées : à la fin
        assertNull(lignesFoodTrucks(services, cdc).last().distance)
    }

    @Test
    fun leMarcheTientSurUneLigne() {
        val l = lignesFoodTrucks(journeesFoodTrucks(d, a(19, 7)).first().services, cdc).single()
        assertEquals(listOf("Alpha", "Beta"), l.services.map { it.camion.nom })
        assertEquals("8h – 13h30", horairesLigne(l.debut, l.fin, a(19, 7)))
        assertEquals("jusqu'à 13h30", horairesLigne(l.debut, l.fin, a(19, 8)))
    }

    @Test
    fun jourFerieEtLibelles() {
        val noel = journeesFoodTrucks(d, a(21, 9)).first { it.jour.dayOfMonth == 25 }
        assertEquals("Noël", noel.ferie)
        assertEquals("Demain, vendredi 25 décembre", libelleJournee(noel.jour, LocalDate.of(2026, 12, 24)))
        assertEquals("Vendredi 25 décembre", libelleJournee(noel.jour, LocalDate.of(2026, 12, 21)))
    }

    @Test
    fun rienAujourdhui() {
        fun texte(t: LocalDateTime) = texteRienAujourdhui(d, journeesFoodTrucks(d, t).first(), t.toLocalDate())
        assertNull(texte(a(16, 9)))
        assertEquals("Plus de food truck aujourd'hui. Prochain passage : vendredi 18 décembre.", texte(a(16, 22)))
        assertEquals("Pas de food truck aujourd'hui. Prochain passage : demain, vendredi 18 décembre.", texte(a(17, 9)))
        assertEquals("Pas de food truck aujourd'hui.", texte(a(24, 9)))  // demain : Noël, l'avertissement suit
    }

    @Test
    fun absencesProchaineDateEtRythme() {
        fun le(j: Int) = LocalDate.of(2026, 12, j)
        val p = passage("Alpha", 3, "11:30", "13:30")
        assertEquals(listOf(true, false), listOf(le(16), le(17)).map(p::aLieu))
        val absent = p.copy(absences = listOf(AbsenceCamion(le(10), le(16))))
        assertEquals(listOf(false, true), listOf(le(16), le(23)).map(absent::aLieu))
        assertEquals(false, p.copy(absences = listOf(AbsenceCamion(le(10)))).aLieu(le(23)))
        val suivant = p.copy(prochain = le(23))
        assertEquals(listOf(false, true, true), listOf(le(16), le(23), le(30)).map(suivant::aLieu))
        assertEquals(listOf(true, false), listOf(le(23), le(30)).map(suivant.copy(periodicite = "en semaine paire")::aLieu))
        // Seul camion du jour absent : la journée disparaît, et la carte ne dit pas « Plus de food truck ».
        val seul = d.copy(passages = listOf(absent, passage("Beta", 6, "08:00", "13:00")))
        val journees = journeesFoodTrucks(seul, a(16, 9))
        assertEquals(listOf(19), journees.map { it.jour.dayOfMonth })
        assertEquals("Pas de food truck aujourd'hui. Prochain passage : samedi 19 décembre.", texteRienAujourdhui(seul, journees.first(), le(16)))
    }

    @Test
    fun lectureDuJsonDuServeur() {
        val json = """{"camions":[{"id":"a","nom":"A","cuisines":["Pizza"],"lien":"https://hellotrucks.app/a","mis_a_jour":"2026-11-17"}],
            "passages":[{"camion":"a","jour":1,"debut":"11:00","fin":"14:00","lieu":{"id":"h:1","nom":"Ici","type":"food_truck",
            "coord":{"lat":48.13,"lon":-1.62},"adresse":"Rue","source":"HelloTrucks","url":null},"marche":false,
            "periodicite":null,"prochain":"2026-12-21","absences":[{"debut":"2026-12-22","fin":"2026-12-28"}]}],
            "jours_feries":[{"jour":"2026-12-25","nom":"Noël"}]}"""
        val lu = JsonCesson.decodeFromString(DonneesFoodTrucks.serializer(), json)
        assertEquals("A", journeesFoodTrucks(lu, a(16, 9)).single().services.single().camion.nom)
    }
}
