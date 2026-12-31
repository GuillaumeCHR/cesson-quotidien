package com.yogistudio.cesson.ui

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import com.yogistudio.cesson.core.preferences.ConfigAccueil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TuilesTest {
    @Test
    fun ordreChoisiPuisNouvellesCartesSansLesMasquees() {
        val config = ConfigAccueil(ordre = listOf("mon_arret", "arrets"), masquees = setOf("carburants"))
        // « parc_relais », « trains » et « circulation » n'existaient pas quand l'ordre a été enregistré : il arrive à sa place par défaut, après.
        assertEquals(listOf("mon_arret", "arrets", "parc_relais", "trains", "arrets_proches", "velo", "circulation", "travaux", "bornes"), cartesVisibles(ONGLET_BOUGER, config).map { it.id })
    }

    @Test
    fun carteMasqueeParDefautTantQuElleNEstPasChoisie() {
        fun visibles(c: ConfigAccueil) = cartesVisibles(ONGLET_ACCUEIL, avecDefauts(ONGLET_ACCUEIL, c)).map { it.id }
        val toutes = ONGLET_ACCUEIL.tuiles.map { it.id }
        assertTrue("velo" !in visibles(ConfigAccueil(emptyList(), emptySet())))
        // Un accueil réglé avant l'arrivée de la carte ne change pas.
        assertTrue("velo" !in visibles(ConfigAccueil(toutes - "velo", setOf("air"))))
        // Choisie dans le guide ou dans Personnaliser : l'ordre complet est enregistré, elle s'affiche.
        assertTrue("velo" in visibles(ConfigAccueil(toutes, emptySet())))
    }

    @Test
    fun chaqueOngletASesCartesSansDoublon() {
        ONGLETS_PERSONNALISABLES.forEach { o ->
            assertTrue(o.id, o.tuiles.isNotEmpty())
            assertEquals(o.id, o.tuiles.size, o.tuiles.map { it.id }.toSet().size)
        }
        assertEquals(listOf("accueil", "bouger", "sortir", "familles", "environnement", "pratique"), ONGLETS_PERSONNALISABLES.map { it.id })
    }

    @Test
    fun serveurFigeApres45Minutes() {
        val t = Instant.parse("2026-11-15T12:00:00Z")
        assertTrue(!serveurFige(t, t.plusSeconds(10 * 60)))
        assertTrue(serveurFige(t, t.plusSeconds(46 * 60)))
    }
}
