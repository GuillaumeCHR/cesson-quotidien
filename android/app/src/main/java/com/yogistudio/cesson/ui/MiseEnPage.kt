package com.yogistudio.cesson.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Mise en page selon la fenêtre (téléphone debout ou couché, pliable, tablette, écran partagé). On regarde la place
 * disponible, jamais le type d'appareil.
 */

/** Écran bas (téléphone couché) : les barres laissent le plus de place possible aux cartes. */
fun ecranBas(hauteur: Dp): Boolean = hauteur < 480.dp

/**
 * Onglets sur le côté plutôt qu'en bas : sur une tablette, ou sur un écran bas. Entre les deux (pliable ouvert), la barre
 * reste en bas : sur le côté, elle ne laisserait pas la place de deux colonnes.
 */
fun ongletsSurLeCote(largeur: Dp, hauteur: Dp): Boolean = largeur >= 720.dp || (ecranBas(hauteur) && largeur >= 600.dp)

/** Nombre de colonnes de cartes pour la [largeur] disponible ; un texte agrandi demande des cartes plus larges. */
fun nombreColonnes(largeur: Dp, echelleTexte: Float): Int {
    val utile = largeur / echelleTexte.coerceAtLeast(1f)
    return when {
        utile < 600.dp -> 1
        utile < 1080.dp -> 2
        else -> 3
    }
}

/** Pages de texte et de réglages : des lignes de longueur confortable, au centre d'un grand écran. */
@Composable
fun LargeurLimitee(contenu: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 640.dp)) { contenu() }
    }
}
