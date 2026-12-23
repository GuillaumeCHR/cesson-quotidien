package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/** Ce que la carte Signaler demande à la plateforme. Une photo est désignée par son adresse (URI ou chemin). */
interface OutilsSignalement {
    /** Suite de la phrase sur la Métropole quand la photo se retrouve dans les photos du téléphone, sinon vide. */
    val ouEstLaPhoto: String

    /** Ouvre l'appareil photo ; la réponse arrive dans les fonctions de [rememberOutilsSignalement]. */
    fun photographier()

    /** Vignette pour la carte, ou null si la photo est illisible. */
    suspend fun vignette(photo: String): ImageBitmap?

    /** Contenu JPEG de la photo, pour l'envoi à la ville ; null si elle est illisible. */
    suspend fun lire(photo: String): ByteArray?

    /** Partage de la photo, avec le lieu en texte s'il est connu. */
    fun partager(photo: String, lieu: String?)

    fun copier(titre: String, texte: String)
}

/** [onPhoto] : photo prise ; [onSansAppareil] : pas d'appareil photo utilisable. */
@Composable
expect fun rememberOutilsSignalement(onPhoto: (String) -> Unit, onSansAppareil: () -> Unit): OutilsSignalement
