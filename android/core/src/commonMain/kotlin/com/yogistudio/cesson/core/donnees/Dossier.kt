package com.yogistudio.cesson.core.donnees

/**
 * Le dossier du cache hors connexion (manifest, modules, images), fourni par la plateforme : sur Android, le dossier
 * « donnees » de toujours. Les méthodes bloquent : à appeler sur [DispatcherES].
 */
interface Dossier {
    /** Crée le dossier s'il n'existe pas. */
    fun creer()

    /** Contenu texte du fichier [nom], ou null s'il n'existe pas. */
    fun lire(nom: String): String?

    /** Écrit [texte] dans [nom] d'un seul coup (fichier temporaire puis renommage) ; IOException en cas d'échec. */
    fun ecrire(nom: String, texte: String)

    /** Image [nom] du sous-dossier des images, ou null ; une image lue est marquée comme vue maintenant. */
    fun lireImage(nom: String): ByteArray?

    /** Enregistre l'image [nom], sans erreur si l'écriture échoue (ce n'est qu'un cache). */
    fun ecrireImage(nom: String, octets: ByteArray)

    /** Efface les images qui n'ont pas été vues depuis [avantMs] (millisecondes depuis 1970). */
    fun purgerImages(avantMs: Long)
}
