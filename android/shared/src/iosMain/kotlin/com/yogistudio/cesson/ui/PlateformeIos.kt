package com.yogistudio.cesson.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

actual val NOM_SYSTEME: String = "iOS"

// Provisoire (étape 9 du portage, notifications iOS) : aucune notification encore.
@Composable
actual fun rememberAutorisationNotifications(onResultat: (Boolean) -> Unit): AutorisationNotifications = remember {
    object : AutorisationNotifications {
        override fun autorisees() = false
        override fun demander() {}
        override fun ouvrirReglages() {}
    }
}

/** Sur iOS, l'app suit seule le thème choisi : le système n'a pas de réglage par app. */
@Composable
actual fun rememberAffichageSysteme(): (String) -> Unit = remember { { _ -> } }

@Composable
actual fun rememberReducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }
