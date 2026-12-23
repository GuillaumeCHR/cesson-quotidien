package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Desktop : le formulaire se règle à l'écran, sans appareil photo. Attention, « Envoyer » écrit vraiment à la ville. */
@Composable
actual fun rememberOutilsSignalement(onPhoto: (String) -> Unit, onSansAppareil: () -> Unit): OutilsSignalement = object : OutilsSignalement {
    override val ouEstLaPhoto = ""
    override fun photographier() = onSansAppareil()
    override suspend fun vignette(photo: String): ImageBitmap? = null
    override suspend fun lire(photo: String): ByteArray? = null
    override fun partager(photo: String, lieu: String?) {}
    override fun copier(titre: String, texte: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(texte), null)
    }
}
