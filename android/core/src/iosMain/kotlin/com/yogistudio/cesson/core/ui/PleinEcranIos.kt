package com.yogistudio.cesson.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties

internal actual fun proprietesPleinEcran() = DialogProperties(usePlatformDefaultWidth = false)

@Composable
internal actual fun BarresDuDialogue(sombre: Boolean) = Unit
