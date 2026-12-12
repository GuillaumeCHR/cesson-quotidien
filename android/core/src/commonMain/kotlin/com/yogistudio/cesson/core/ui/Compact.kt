package com.yogistudio.cesson.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Cartes compactes (réglage « Cartes », par défaut) : chaque carte ne garde que l'essentiel, et la ligne
 * « Mis à jour… » ne s'affiche que si les données sont anciennes. Fourni par les écrans à onglets (EcranTuiles).
 */
val LocalCompact = staticCompositionLocalOf { false }
