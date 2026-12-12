package com.yogistudio.cesson.familles

import com.yogistudio.cesson.core.temps.*
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class MediationsTest {
    private fun rdv(id: String, du: String, au: String = du, niveaux: List<String> = listOf("elementaire"),
                    seances: List<String> = emptyList(), precision: String? = null, sansDate: Boolean = false) =
        RendezVousScolaire(id = id, titre = id, type = "Spectacle", entite = "Spectacle vivant", niveaux = niveaux,
            classes = "CP", du = LocalDate.parse(du), au = LocalDate.parse(au), seances = seances.map(LocalDate::parse),
            precision = precision, sansDate = sansDate)

    private val aujourdhui = LocalDate.of(2026, 12, 6)

    @Test
    fun `libelles rapportes a la date d'ouverture`() {
        assertEquals("Jeu. 4 févr.", quandMediation(rdv("a", "2027-02-04")))
        assertEquals("Du 4 nov. au 17 déc.", quandMediation(rdv("c", "2026-11-04", "2026-12-17")))  // déjà ouverte
        assertEquals("Du 11 au 12 mars", quandMediation(rdv("b", "2027-03-11", "2027-03-12")))
        assertEquals("Mi-novembre", quandMediation(rdv("e", "2026-11-09", "2026-11-20", precision = "Mi-novembre")))
        assertEquals("Dates à préciser", quandMediation(rdv("f", "2026-09-01", "2027-07-03", sansDate = true)))
    }

    @Test
    fun `seances a venir sous la date d'ouverture`() {
        val abecedaire = rdv("g", "2026-11-07", "2026-12-19",
            seances = listOf("2026-11-13", "2026-11-20", "2026-12-04", "2026-12-11"))
        assertEquals("Séance le ven. 11 déc.", seancesMediation(abecedaire, aujourdhui))
        assertEquals("Séances les 10 et 17 déc.", seancesMediation(rdv("h", "2026-12-10", "2026-12-17",
            seances = listOf("2026-12-10", "2026-12-17")), aujourdhui))
        assertEquals("Séances les 26 nov. et 3 déc.", seancesMediation(rdv("i", "2026-11-26", "2026-12-03",
            seances = listOf("2026-11-26", "2026-12-03")), LocalDate.of(2026, 11, 1)))
        assertEquals(null, seancesMediation(rdv("j", "2026-12-08"), aujourdhui))
    }

    @Test
    fun `filtre par niveau et rendez-vous termines`() {
        val d = DonneesMediations("2026-2027", "https://exemple", rendezVous = listOf(
            rdv("passe", "2026-10-08", niveaux = listOf("lycee")),
            rdv("lycee", "2027-01-22", niveaux = listOf("college", "lycee")),
            rdv("ecole", "2027-02-04", niveaux = listOf("maternelle", "elementaire")),
        ))
        assertEquals(listOf("lycee", "ecole"), prochainesMediations(d, null, aujourdhui).map { it.id })
        assertEquals(listOf("lycee"), prochainesMediations(d, "lycee", aujourdhui).map { it.id })
        assertEquals(listOf("ecole"), prochainesMediations(d, "maternelle", aujourdhui).map { it.id })
    }
}
