package com.yogistudio.cesson.pratique

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ElectionsTest {
    // Fichier publié par le serveur le 5 déc. 2026, depuis les fiches de Service-Public.fr.
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesElections.serializer()),
        File("src/androidHostTest/resources/elections.json").readText()).donnees
    private val presidentielle = d.elections.first()

    @Test fun nomsCourts() {
        assertEquals(listOf("Présidentielle", "Départementales", "Régionales", "Européennes", "Législatives", "Municipales"),
            d.elections.map { it.nomCourt })
    }

    @Test fun dates() {
        assertEquals("dimanche 18 avril et dimanche 2 mai 2027", presidentielle.quand())
        assertEquals("mars 2028", d.elections[1].quand())
        assertEquals("2029", d.elections[3].quand())
        assertEquals("vendredi 1er mars 2030", jourElection(LocalDate.of(2030, 3, 1)))
    }

    @Test fun scrutinsReunis() {
        assertEquals(listOf("Départementales et régionales" to "mars 2028", "Européennes et législatives" to "2029",
            "Municipales" to "2032"), regroupees(d.elections.drop(1)))
    }

    @Test fun prochainTourEtCompteARebours() {
        assertEquals(1 to LocalDate.of(2027, 4, 18), prochainTour(presidentielle, LocalDate.of(2026, 12, 5)))
        assertEquals(2 to LocalDate.of(2027, 5, 2), prochainTour(presidentielle, LocalDate.of(2027, 4, 19)))
        assertEquals("Dans 134 jours", dans(134))
        // Le lendemain du 2d tour, la présidentielle sort de la carte.
        assertEquals("Départementales", prochaines(d, LocalDate.of(2027, 5, 3)).first().nomCourt)
    }

    @Test fun inscription() {
        val i = d.inscription!!
        assertEquals(EtatInscription.Ouverte(LocalDate.of(2027, 3, 12), 97), etatInscription(i, LocalDate.of(2026, 12, 5)))
        assertEquals(EtatInscription.CasParticuliers(LocalDate.of(2027, 4, 8)), etatInscription(i, LocalDate.of(2027, 3, 13)))
        assertEquals(EtatInscription.Close, etatInscription(i, LocalDate.of(2027, 4, 9)))
        assertTrue(texteInscription(i).endsWith("jusqu'au jeudi 8 avril 2027."))
        assertTrue(texteInscription(null).contains("6e vendredi"))
    }
}
