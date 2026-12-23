package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.uikit.LocalUIViewController
import com.yogistudio.cesson.core.donnees.DispatcherES
import com.yogistudio.cesson.core.ui.decoderImage
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.darwin.NSObject

/** Signalement sur iOS : appareil photo du système, feuille de partage, presse-papiers. */
@Composable
actual fun rememberOutilsSignalement(onPhoto: (String) -> Unit, onSansAppareil: () -> Unit): OutilsSignalement {
    val ecran = LocalUIViewController.current
    val outils = remember(ecran) { OutilsIos(ecran) }
    SideEffect {
        outils.onPhoto = onPhoto
        outils.onSansAppareil = onSansAppareil
    }
    return outils
}

/** Côté le plus long de la photo envoyée, en pixels : bien assez lisible, et légère à envoyer en 4G. */
private const val COTE_MAX = 2048.0

@OptIn(ExperimentalForeignApi::class)
private class OutilsIos(private val ecran: UIViewController) : OutilsSignalement {
    var onPhoto: (String) -> Unit = {}
    var onSansAppareil: () -> Unit = {}

    // La photo reste dans le dossier temporaire de l'app : le bouton « Partager » permet de la garder.
    override val ouEstLaPhoto = ""

    // UIImagePickerController ne garde pas son délégué en mémoire : c'est cette classe qui le retient.
    private val delegue = object : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
        override fun imagePickerController(picker: UIImagePickerController, didFinishPickingMediaWithInfo: Map<Any?, *>) {
            picker.dismissViewControllerAnimated(true, completion = null)
            (didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage)?.let(::enregistrer)?.let { onPhoto(it) }
        }

        override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
            picker.dismissViewControllerAnimated(true, completion = null)
        }
    }

    override fun photographier() {
        val appareil = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
        if (!UIImagePickerController.isSourceTypeAvailable(appareil)) return onSansAppareil()
        ecran.auPremierPlan().presentViewController(UIImagePickerController().apply {
            sourceType = appareil
            delegate = delegue
        }, animated = true, completion = null)
    }

    /**
     * Redessinée droite et réduite, puis écrite en JPEG ; rend son chemin. L'image redessinée ne porte ni lieu ni modèle
     * d'appareil : la ville ne reçoit que ce qui est écrit dans le formulaire. Une seule photo à la fois est gardée.
     */
    private fun enregistrer(image: UIImage): String? {
        val (largeur, hauteur) = image.size.useContents { width to height }
        val echelle = minOf(1.0, COTE_MAX / maxOf(largeur, hauteur))
        val format = UIGraphicsImageRendererFormat.defaultFormat().apply { scale = 1.0; opaque = true }
        val droite = UIGraphicsImageRenderer(size = CGSizeMake(largeur * echelle, hauteur * echelle), format = format).imageWithActions {
            image.drawInRect(CGRectMake(0.0, 0.0, largeur * echelle, hauteur * echelle))
        }
        val dossier = NSTemporaryDirectory().toPath() / "signalements"
        runCatching { FileSystem.SYSTEM.deleteRecursively(dossier) }
        return runCatching {
            FileSystem.SYSTEM.createDirectories(dossier)
            val chemin = (dossier / "signalement-${NSUUID().UUIDString}.jpg").toString()
            chemin.takeIf { UIImageJPEGRepresentation(droite, 0.85)?.writeToFile(it, atomically = true) == true }
        }.getOrNull()
    }

    override suspend fun vignette(photo: String): ImageBitmap? = lire(photo)?.let { withContext(DispatcherES) { decoderImage(it) } }

    override suspend fun lire(photo: String): ByteArray? = withContext(DispatcherES) {
        runCatching { FileSystem.SYSTEM.read(photo.toPath()) { readByteArray() } }.getOrNull()
    }

    override fun partager(photo: String, lieu: String?) = ecran.partager(listOfNotNull(NSURL.fileURLWithPath(photo), lieu))

    override fun copier(titre: String, texte: String) {
        UIPasteboard.generalPasteboard.string = texte
    }
}

/** L'écran affiché par-dessus tous les autres : iOS refuse d'en ouvrir un depuis un écran déjà recouvert. */
private fun UIViewController.auPremierPlan(): UIViewController {
    var v = this
    while (true) v = v.presentedViewController ?: return v
}

/** Feuille de partage d'iOS, pour des textes et des adresses de fichiers. */
internal fun UIViewController.partager(elements: List<Any>) {
    auPremierPlan().presentViewController(UIActivityViewController(activityItems = elements, applicationActivities = null),
        animated = true, completion = null)
}
