package com.yogistudio.cesson.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

internal actual fun proprietesPleinEcran() = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/** La fenêtre du dialogue a ses propres barres : icônes sombres sur fond clair, sinon l'heure est invisible. */
@Composable
internal actual fun BarresDuDialogue(sombre: Boolean) {
    val vue = LocalView.current
    SideEffect {
        (vue.parent as? DialogWindowProvider)?.window?.let { f ->
            WindowCompat.getInsetsController(f, vue).apply { isAppearanceLightStatusBars = !sombre; isAppearanceLightNavigationBars = !sombre }
        }
    }
}
