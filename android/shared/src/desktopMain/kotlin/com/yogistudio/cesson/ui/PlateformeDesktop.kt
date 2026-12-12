package com.yogistudio.cesson.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

// Desktop : fenêtre de mise au point de l'interface, sans notifications ni réglages système.
actual val NOM_SYSTEME: String = "le système"

@Composable
actual fun rememberAutorisationNotifications(onResultat: (Boolean) -> Unit): AutorisationNotifications = remember {
    object : AutorisationNotifications {
        override fun autorisees() = true
        override fun demander() = onResultat(true)
        override fun ouvrirReglages() {}
    }
}

@Composable
actual fun rememberAffichageSysteme(): (String) -> Unit = remember { { _ -> } }

@Composable
actual fun rememberReducedMotion(): Boolean = false
