package com.yogistudio.cesson.position

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

// Provisoire : CoreLocation arrive à l'étape 6 du portage.
@Composable
actual fun rememberDemandePosition(): DemandePosition = remember { DemandePosition(enCours = false) {} }

// Provisoire : CoreLocation arrive à l'étape 6 du portage.
@Composable
actual fun LocaliserSiAutorise() = Unit
