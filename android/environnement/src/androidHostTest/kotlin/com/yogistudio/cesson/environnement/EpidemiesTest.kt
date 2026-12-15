package com.yogistudio.cesson.environnement

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.modele.Tendance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpidemiesTest {
    // Fichier publié par le serveur le 13/12/2026 (urgences jusqu'à 2026-S49, eaux usées jusqu'à S46).
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesEpidemies.serializer()),
        File("src/androidHostTest/resources/epidemies.json").readText()).donnees
    private val grippe = d.indicateurs.first { it.id == "grippe" }

    /** La grippe passée à [niveau] pour [semaine]. */
    private fun avec(niveau: NiveauEpidemie, semaine: String = "2026-S49") =
        d.copy(indicateurs = d.indicateurs.map { if (it.id == "grippe") it.copy(niveau = niveau, semaine = semaine) else it })

    @Test
    fun lectureDuFichierDuServeur() {
        assertEquals(listOf("grippe", "covid", "covid_eaux_usees"), d.indicateurs.map { it.id })
        assertEquals(Tendance.HAUSSE, grippe.tendance)
        assertEquals(NiveauEpidemie.ELEVE, grippe.niveau)
        assertTrue(grippe.saison.isNotEmpty())
    }

    @Test
    fun ligneCompacteSansCouleurSeule() {
        assertEquals("Grippe : en hausse ↑ – 0,6 % des passages aux urgences (Ille-et-Vilaine, S49) – niveau élevé",
            ligneCompacte(grippe))
        val eaux = d.indicateurs.first { it.id == "covid_eaux_usees" }
        assertEquals("Covid-19 : en hausse ↑ – eaux usées (Rennes, S46) – niveau très élevé", ligneCompacte(eaux))
    }

    @Test
    fun valeursLisibles() {
        assertEquals("0,6 %", valeurLisible(574.61, true))
        assertEquals("12,0 %", valeurLisible(12000.0, true))
        assertEquals("7 673", valeurLisible(7672.93, false).replace(' ', ' '))
    }

    @Test
    fun niveauSousLeSeuilNePrevientPas() {
        val r = notificationsEpidemies(d, setOf("grippe", "covid"), NiveauEpidemie.TRES_ELEVE, emptySet())
        assertTrue(r.notifications.isEmpty())
    }

    @Test
    fun tresEleveUneFoisParSemaine() {
        val r = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, emptySet())
        val n = r.notifications.single()
        assertEquals("epidemie:grippe:2026-S49", n.cle)
        assertEquals("Grippe : circulation très élevée en Ille-et-Vilaine", n.titre)
        assertTrue(n.texte.contains("semaine du 30 novembre") && n.texte.contains("gestes barrières"))
        // Contrôle suivant, même semaine : rien.
        assertTrue(notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, r.etat)
            .notifications.isEmpty())
    }

    @Test
    fun pasDeNouvelleAlerteSansRedescente() {
        val s49 = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, emptySet())
        // Semaine suivante, toujours très élevé : pas de nouveau message.
        val s50 = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE, "2026-S50"), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, s49.etat)
        assertTrue(s50.notifications.isEmpty())
        // Redescend en élevé, puis remonte : on prévient de nouveau.
        val s51 = notificationsEpidemies(avec(NiveauEpidemie.ELEVE, "2026-S51"), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, s50.etat)
        assertTrue(s51.notifications.isEmpty() && "au-dessus:grippe" !in s51.etat)
        val s52 = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE, "2026-S52"), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, s51.etat)
        assertEquals("epidemie:grippe:2026-S52", s52.notifications.single().cle)
        assertEquals(setOf("au-dessus:grippe", "envoye:grippe:2026-S52"), s52.etat)
    }

    @Test
    fun redescenteEtRemonteeDansLaMemeSemaine() {
        // Une révision des données fait redescendre puis remonter la même semaine : un seul message pour la semaine.
        val a = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, emptySet())
        val b = notificationsEpidemies(avec(NiveauEpidemie.ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, a.etat)
        val c = notificationsEpidemies(avec(NiveauEpidemie.TRES_ELEVE), setOf("grippe"), NiveauEpidemie.TRES_ELEVE, b.etat)
        assertTrue(c.notifications.isEmpty())
    }

    @Test
    fun seuilEleveEtMaladiesSuivies() {
        // Le 13/12, grippe et Covid-19 élevés (seuils du Covid-19 depuis 2023) : prévenu pour chaque maladie suivie, au
        // seuil « élevé » ; rien au seuil « très élevé ».
        assertEquals(1, notificationsEpidemies(d, setOf("grippe"), NiveauEpidemie.ELEVE, emptySet()).notifications.size)
        assertEquals(2, notificationsEpidemies(d, setOf("grippe", "covid"), NiveauEpidemie.ELEVE, emptySet()).notifications.size)
        assertTrue(notificationsEpidemies(d, setOf("grippe", "covid"), NiveauEpidemie.TRES_ELEVE, emptySet()).notifications.isEmpty())
        assertTrue(notificationsEpidemies(d, emptySet(), NiveauEpidemie.ELEVE, emptySet()).notifications.isEmpty())
    }

    @Test
    fun eauxUseesJamaisNotifiees() {
        val tout = d.copy(indicateurs = d.indicateurs.map { it.copy(niveau = NiveauEpidemie.TRES_ELEVE) })
        val r = notificationsEpidemies(tout, setOf("grippe", "covid", "covid_eaux_usees"), NiveauEpidemie.TRES_ELEVE, emptySet())
        assertEquals(listOf("epidemie:grippe:2026-S49", "epidemie:covid:2026-S49"), r.notifications.map { it.cle })
    }

    @Test
    fun niveauInconnuNeChangeRien() {
        val r = notificationsEpidemies(avec(NiveauEpidemie.INCONNU), setOf("grippe"), NiveauEpidemie.ELEVE, setOf("au-dessus:grippe"))
        assertTrue(r.notifications.isEmpty())
        assertEquals(setOf("au-dessus:grippe"), r.etat)
    }
}
