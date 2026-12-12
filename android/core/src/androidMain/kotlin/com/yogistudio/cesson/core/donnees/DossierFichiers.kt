package com.yogistudio.cesson.core.donnees

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.IOException

actual val DispatcherES: CoroutineDispatcher = Dispatchers.IO

/** [Dossier] sur des fichiers java.io (Android, et plus tard le bureau). */
class DossierFichiers(private val dossier: File) : Dossier {
    private val images get() = File(dossier, "images")

    override fun creer() {
        dossier.mkdirs()
    }

    override fun lire(nom: String): String? = File(dossier, nom).takeIf { it.isFile }?.readText()

    override fun ecrire(nom: String, texte: String) {
        val tmp = File(dossier, ".$nom.tmp")
        tmp.writeText(texte)
        if (!tmp.renameTo(File(dossier, nom))) {
            tmp.delete()
            throw IOException("écriture impossible : $nom")
        }
    }

    override fun lireImage(nom: String): ByteArray? {
        val fichier = File(images.apply { mkdirs() }, nom)
        if (!fichier.isFile) return null
        fichier.setLastModified(System.currentTimeMillis())
        return fichier.readBytes()
    }

    override fun ecrireImage(nom: String, octets: ByteArray) {
        val dossierImages = images.apply { mkdirs() }
        val tmp = File(dossierImages, ".$nom.tmp")
        runCatching { tmp.writeBytes(octets); tmp.renameTo(File(dossierImages, nom)) }
    }

    override fun purgerImages(avantMs: Long) {
        images.listFiles()?.filter { it.lastModified() < avantMs }?.forEach { it.delete() }
    }
}
