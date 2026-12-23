package com.yogistudio.cesson.core.donnees

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.IOException
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

/** [Dossier] sur les fichiers d'iOS, hors de la sauvegarde iCloud : tout peut être téléchargé de nouveau. */
@OptIn(ExperimentalForeignApi::class)
class DossierIos(chemin: String) : Dossier {
    private val fs = FileSystem.SYSTEM
    private val dossier = chemin.toPath()
    private val images = dossier / "images"

    override fun creer() {
        signaler { fs.createDirectories(images) }
        NSURL.fileURLWithPath(dossier.toString()).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    override fun lire(nom: String): String? = signaler {
        (dossier / nom).takeIf(fs::exists)?.let { f -> fs.read(f) { readUtf8() } }
    }

    override fun ecrire(nom: String, texte: String) = signaler {
        remplacer(dossier / nom, dossier / ".$nom.tmp", texte.encodeToByteArray())
    }

    override fun lireImage(nom: String): ByteArray? = signaler {
        (images / nom).takeIf(fs::exists)?.let { f ->
            NSFileManager.defaultManager.setAttributes(mapOf<Any?, Any?>(NSFileModificationDate to NSDate()), ofItemAtPath = f.toString(), error = null)
            fs.read(f) { readByteArray() }
        }
    }

    override fun ecrireImage(nom: String, octets: ByteArray) {
        runCatching {
            fs.createDirectories(images)
            remplacer(images / nom, images / ".$nom.tmp", octets)
        }
    }

    override fun purgerImages(avantMs: Long) {
        runCatching {
            fs.listOrNull(images).orEmpty().filter { (fs.metadata(it).lastModifiedAtMillis ?: avantMs) < avantMs }.forEach { fs.delete(it) }
        }
    }

    private fun remplacer(cible: Path, tmp: Path, octets: ByteArray) {
        fs.write(tmp) { write(octets) }
        fs.atomicMove(tmp, cible)
    }

    /** Sur iOS, l'IOException d'Okio n'est pas celle que le dépôt attend : on la traduit. */
    private fun <T> signaler(bloc: () -> T): T = try {
        bloc()
    } catch (e: okio.IOException) {
        throw IOException(e.message ?: "erreur de fichier", e)
    }
}
