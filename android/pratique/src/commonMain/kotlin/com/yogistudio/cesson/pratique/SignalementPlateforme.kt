package com.yogistudio.cesson.pratique

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.preferences.CoordonneesSignalement

/**
 * Signaler un problème sur l'espace public : photo prise depuis l'app, lieu (position GPS ajoutée d'un geste), puis
 * envoi direct par le formulaire en ligne de la ville, rempli ici. Photo, lieu et coordonnées partent du téléphone
 * vers le site de la ville seulement, quand la personne appuie sur « Envoyer ». Pour ce qui relève de Rennes Métropole
 * (voirie, éclairage, eau, déchets), la carte renvoie vers son guichet. L'appareil photo, le presse-papiers et le
 * partage dépendent de la plateforme.
 */
@Composable
expect fun CarteSignalement(
    position: Coord?,
    rechercheEnCours: Boolean,
    onDemanderPosition: () -> Unit,
    envoi: EnvoiSignalement,
    coordonnees: CoordonneesSignalement?,
    retenirCoordonnees: suspend (CoordonneesSignalement?) -> Unit,
    modifier: Modifier = Modifier,
)
