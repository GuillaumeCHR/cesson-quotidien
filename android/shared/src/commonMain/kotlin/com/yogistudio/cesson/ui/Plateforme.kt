package com.yogistudio.cesson.ui

import androidx.compose.runtime.Composable

/** Nom du système, dans les messages qui renvoient à ses réglages (« désactivées dans Android »). */
expect val NOM_SYSTEME: String

/** Permission de notification : demandée au moment d'activer une notification, jamais au démarrage. */
interface AutorisationNotifications {
    fun autorisees(): Boolean
    /** Demande la permission ; la réponse arrive dans le onResultat de [rememberAutorisationNotifications]. */
    fun demander()
    fun ouvrirReglages()
}

@Composable
expect fun rememberAutorisationNotifications(onResultat: (Boolean) -> Unit = {}): AutorisationNotifications

/** Confie le choix clair, sombre ou automatique au système, quand il le permet (écran de démarrage compris). */
@Composable
expect fun rememberAffichageSysteme(): (String) -> Unit

/** Animations réduites dans les réglages d'accessibilité du système. */
@Composable
expect fun rememberReducedMotion(): Boolean
