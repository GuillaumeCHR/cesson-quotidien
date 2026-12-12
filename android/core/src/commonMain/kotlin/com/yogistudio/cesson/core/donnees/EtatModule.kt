package com.yogistudio.cesson.core.donnees

import com.yogistudio.cesson.core.modele.Etat
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.temps.isAfter
import kotlin.time.Instant

/** Ce que l'interface sait d'un module à un instant donné. */
sealed interface EtatModule<out T> {
    /** Rien en cache, première récupération en cours ou jamais réussie. */
    data object Absent : EtatModule<Nothing>

    data class Disponible<T>(val fichier: FichierModule<T>, val fraicheur: Fraicheur) : EtatModule<T>
}

/** Fraîcheur affichée sous chaque carte : « mis à jour il y a 12 min, source … ». */
data class Fraicheur(
    val source: String,
    val licence: String,
    val recupereLe: Instant,
    val valideJusquA: Instant,
    val etat: Etat,
) {
    fun estPerimee(maintenant: Instant): Boolean = etat != Etat.OK || maintenant.isAfter(valideJusquA)
}

sealed interface ResultatRafraichissement {
    data class Reussi(val modulesTelecharges: List<String>) : ResultatRafraichissement
    data class Echec(val cause: String) : ResultatRafraichissement
}
