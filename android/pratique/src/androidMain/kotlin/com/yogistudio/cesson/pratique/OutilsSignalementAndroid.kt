package com.yogistudio.cesson.pratique

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Signalement sur Android : application d'appareil photo, MediaStore (voir PhotoSignalement), presse-papiers. */
@Composable
actual fun rememberOutilsSignalement(onPhoto: (String) -> Unit, onSansAppareil: () -> Unit): OutilsSignalement {
    val context = LocalContext.current
    // Gardée si Android arrête l'app pendant la prise de vue.
    var enAttente by rememberSaveable { mutableStateOf<String?>(null) }
    val prendre = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { reussie ->
        val uri = enAttente?.let(Uri::parse)
        if (reussie && uri != null) onPhoto(uri.toString())
        else if (uri != null) PhotoSignalement.abandonner(context, uri)
        enAttente = null
    }
    return object : OutilsSignalement {
        override val ouEstLaPhoto =
            if (PhotoSignalement.dansLesPhotos()) " Votre photo est dans vos photos, dossier CessonApp." else ""

        override fun photographier() {
            val uri = PhotoSignalement.nouvelle(context) ?: return
            enAttente = uri.toString()
            try { prendre.launch(uri) } catch (_: ActivityNotFoundException) {
                PhotoSignalement.abandonner(context, uri)
                enAttente = null
                onSansAppareil()
            }
        }

        override suspend fun vignette(photo: String): ImageBitmap? =
            withContext(Dispatchers.IO) { PhotoSignalement.miniature(context, Uri.parse(photo))?.asImageBitmap() }

        override suspend fun lire(photo: String): ByteArray? =
            withContext(Dispatchers.IO) { PhotoSignalement.lire(context, Uri.parse(photo)) }

        override fun partager(photo: String, lieu: String?) = PhotoSignalement.partager(context, Uri.parse(photo), lieu)

        override fun copier(titre: String, texte: String) {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(titre, texte))
        }
    }
}
