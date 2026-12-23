package com.yogistudio.cesson.pratique

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

@Composable
internal actual fun rememberExportGpx(): ((Balade) -> Unit)? {
    val context = LocalContext.current
    return remember(context) { { b -> exporterGpx(context, b) } }
}

/** Écrit le GPX dans le cache de l'app, puis l'ouvre dans une app de randonnée ; sans app pour le lire, le partage. */
private fun exporterGpx(context: Context, balade: Balade) {
    val uri = runCatching {
        val dossier = File(context.cacheDir, "balades").apply { mkdirs() }
        val fichier = File(dossier, "${balade.id}.gpx").apply { writeText(balade.gpx()) }
        FileProvider.getUriForFile(context, "${context.packageName}.photos", fichier)
    }.getOrNull() ?: return
    val type = "application/gpx+xml"
    val lire = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(lire)
    } catch (_: ActivityNotFoundException) {
        val envoyer = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        envoyer.clipData = ClipData.newRawUri(balade.nom, uri) // droit de lecture et aperçu du partage
        runCatching { context.startActivity(Intent.createChooser(envoyer, "Exporter « ${balade.nom} »")) }
    }
}
