package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable

// Desktop : pas d'app de randonnée à ouvrir.
@Composable
internal actual fun rememberExportGpx(): ((Balade) -> Unit)? = null
