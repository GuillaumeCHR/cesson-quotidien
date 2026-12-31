package com.yogistudio.cesson.position

import androidx.compose.runtime.Composable
import com.yogistudio.cesson.core.modele.Coord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Instant

/**
 * Position de l'utilisateur, demandée quand il touche « Les plus proches de moi » ou « Autour de moi », ou relevée pour la carte des food
 * trucks s'il a déjà donné l'autorisation ([LocaliserSiAutorise]). Gardée en mémoire le temps de l'ouverture de
 * l'app, jamais enregistrée ni envoyée : elle ne sert qu'à trier des listes sur le téléphone. « Arrêts à proximité » demande
 * ensuite à STAR les départs des arrêts affichés, par leur nom : STAR peut en déduire le secteur, pas la position.
 */
object Position {
    val actuelle = MutableStateFlow<Coord?>(null)

    /** Moment où l'appareil a mesuré [actuelle] : en déplacement, une position de dix minutes ne vaut plus rien. */
    val mesureeA = MutableStateFlow<Instant?>(null)

    fun retenir(coord: Coord, quand: Instant) {
        mesureeA.value = quand
        actuelle.value = coord
    }
}

/** Une position de moins de 10 min suffit pour trier des lieux d'une commune. */
const val AGE_MAX_TRI_S = 10 * 60

/**
 * État et action « Les plus proches de moi » : permission demandée au premier appui, puis localisation.
 * [echec] : la dernière demande n'a rien donné (refus, localisation coupée, délai dépassé).
 */
class DemandePosition(val enCours: Boolean, val echec: Boolean = false, val demander: () -> Unit)

/**
 * [ageMaxS] : âge accepté d'une position déjà connue du téléphone. Au-delà, une nouvelle mesure ; plus court que
 * [AGE_MAX_TRI_S], on ne se rabat pas non plus sur une position ancienne si la mesure échoue.
 */
@Composable
expect fun rememberDemandePosition(ageMaxS: Int = AGE_MAX_TRI_S): DemandePosition

/** Relève la position sans rien demander, si l'autorisation est déjà donnée et la position pas encore connue. */
@Composable
expect fun LocaliserSiAutorise()
