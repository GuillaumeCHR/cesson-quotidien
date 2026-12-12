package com.yogistudio.cesson.actus

import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AssociationsTest {
    // Fichier publié par le serveur le 5 déc. 2026 : 79 associations, sans aucune coordonnée.
    private val d = JsonCesson.decodeFromString(FichierModule.serializer(DonneesAssociations.serializer()),
        File("src/androidHostTest/resources/associations.json").readText()).donnees

    @Test fun uneEntreeParAssociation() {
        assertEquals(79, d.associations.size)
        assertEquals(d.associations.size, d.associations.map { it.id }.toSet().size)
    }

    @Test fun libellesDesPublics() {
        assertEquals(listOf("Adultes", "Enfants et ados", "Moins de 5 ans"), d.publics.map(::libellePublic))
    }

    @Test fun rechercheSansAccentsNiMajuscules() {
        val karate = filtrerAssociations(d.associations, "karate", null)
        assertTrue(karate.isNotEmpty() && karate.all { a -> a.activites.any { "karaté" in it } || "KARATE" in a.nom.uppercase() || a.presentation.orEmpty().contains("karat", true) })
        assertTrue(filtrerAssociations(d.associations, "danse", null).first().let { "DANSE" in it.nom.uppercase() || it.activites.any { a -> "danse" in a } })
        assertEquals(emptyList<Association>(), filtrerAssociations(d.associations, "zzzz", null))
    }

    @Test fun filtreParPublic() {
        val petits = filtrerAssociations(d.associations, "", "Jeunes enfants (- 5 ans)")
        assertTrue(petits.isNotEmpty() && petits.all { "Jeunes enfants (- 5 ans)" in it.publics })
        assertTrue(petits.size < d.associations.size)
    }
}
