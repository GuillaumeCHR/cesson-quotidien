package com.yogistudio.cesson.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiseEnPageTest {
    @Test
    fun ongletsSelonLaFenetre() {
        assertTrue(!ongletsSurLeCote(412.dp, 892.dp)) // téléphone debout
        assertTrue(ongletsSurLeCote(892.dp, 412.dp)) // téléphone couché
        assertTrue(ongletsSurLeCote(640.dp, 360.dp)) // petit téléphone couché
        assertTrue(!ongletsSurLeCote(674.dp, 841.dp)) // pliable ouvert
        assertTrue(ongletsSurLeCote(800.dp, 1280.dp)) // tablette debout
        assertTrue(!ongletsSurLeCote(400.dp, 380.dp)) // écran partagé : en bas, même sur un écran bas
    }

    @Test
    fun colonnesSelonLaPlace() {
        assertEquals(1, nombreColonnes(412.dp, 1f))
        assertEquals(2, nombreColonnes(674.dp, 1f))
        assertEquals(2, nombreColonnes(720.dp, 1f))
        assertEquals(3, nombreColonnes(1200.dp, 1f))
        assertEquals(1, nombreColonnes(674.dp, 1.3f)) // texte agrandi : des cartes plus larges
        assertEquals(2, nombreColonnes(674.dp, 0.85f))
    }
}
