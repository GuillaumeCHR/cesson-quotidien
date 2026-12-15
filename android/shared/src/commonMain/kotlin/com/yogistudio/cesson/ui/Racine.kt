package com.yogistudio.cesson.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.LocalInfosApp
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.preferences.AFFICHAGE_CLAIR
import com.yogistudio.cesson.core.preferences.AFFICHAGE_SOMBRE
import com.yogistudio.cesson.core.preferences.AFFICHAGE_TELEPHONE
import com.yogistudio.cesson.core.signalement.LocalSignaleur
import com.yogistudio.cesson.core.signalement.Signaleur
import com.yogistudio.cesson.core.ui.CessonTheme
import com.yogistudio.cesson.ui.intro.IntroCesson

/** Racine de l'interface : thème choisi, intro au démarrage puis l'app. [signaleur] ouvre la messagerie ;
 * [ongletDemande] est l'onglet voulu par une notification touchée. */
@Composable
fun RacineCesson(app: ServicesCesson, signaleur: Signaleur, ongletDemande: String? = null, onOngletOuvert: () -> Unit = {}) {
    val affichage by app.preferences.affichage.collectAsStateWithLifecycle(AFFICHAGE_TELEPHONE)
    val sombre = when (affichage) {
        AFFICHAGE_CLAIR -> false
        AFFICHAGE_SOMBRE -> true
        else -> isSystemInDarkTheme()
    }
    CessonTheme(sombre) {
        CompositionLocalProvider(LocalSignaleur provides signaleur, LocalInfosApp provides app.infos) {
            // L'intro se joue pendant que le cache et les données se chargent (lancés par l'app au démarrage) ;
            // elle ne rejoue pas après une rotation de l'écran. Désactivée dans les Réglages, l'app s'ouvre
            // sur l'accueil ; le temps de lire ce réglage, la fenêtre garde le fond du démarrage.
            val intro by app.preferences.introDemarrage.collectAsStateWithLifecycle(null)
            var introVue by rememberSaveable { mutableStateOf(false) }
            // Ouverte sans intro, l'app ne la joue pas en cours de route si on la réactive dans les Réglages.
            LaunchedEffect(intro) { if (intro == false) introVue = true }
            when {
                introVue || intro == false -> AppCesson(app, ongletDemande, onOngletOuvert)
                intro == true -> IntroCesson(onFinished = { introVue = true })
            }
        }
    }
}
