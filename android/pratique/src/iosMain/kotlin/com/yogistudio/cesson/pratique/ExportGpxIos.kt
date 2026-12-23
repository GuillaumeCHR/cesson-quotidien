package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL

/** Le GPX passe par la feuille de partage : app de randonnée, Fichiers ou AirDrop. */
@Composable
internal actual fun rememberExportGpx(): ((Balade) -> Unit)? {
    val ecran = LocalUIViewController.current
    return remember(ecran) {
        { b ->
            runCatching {
                val chemin = NSTemporaryDirectory().toPath() / "${b.id}.gpx"
                FileSystem.SYSTEM.write(chemin) { writeUtf8(b.gpx()) }
                ecran.partager(listOf(NSURL.fileURLWithPath(chemin.toString())))
            }
        }
    }
}
