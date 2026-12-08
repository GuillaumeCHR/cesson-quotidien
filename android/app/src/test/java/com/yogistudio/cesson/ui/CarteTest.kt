package com.yogistudio.cesson.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarteTest {
    @Test
    fun `le zoom minimal garde l'écran couvert de tuiles`() {
        // Fairphone 6 en portrait (vue de la carte 1116 x 2180 px, tuiles de 256 px) : la hauteur contraint.
        val portrait = zoomMinimalCouvrant(1116, 2180, 256.0)
        assertEquals(13.74, portrait, 0.01)
        assertTrue("la commune entière doit tenir à l'écran (zoom 14,15)", portrait < 14.15)
        assertTrue("le zoom d'ouverture (14) doit rester permis", portrait <= 14.0)
        // En paysage, la largeur contraint : on zoome davantage plutôt que de montrer du gris.
        assertEquals(14.24, zoomMinimalCouvrant(2484, 800, 256.0), 0.01)
        // Petit écran ou vue pas encore mesurée : le plancher de 12.
        assertEquals(12.0, zoomMinimalCouvrant(0, 0, 256.0), 0.0)
    }
}
