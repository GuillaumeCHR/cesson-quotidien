package com.yogistudio.cesson.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Vrai dans l'écran plein d'une carte : la carte y montre tout (toutes les lignes, toutes les séances…). */
val LocalPleinEcran = staticCompositionLocalOf { false }

/** Ouvre l'écran plein de la carte englobante ; fourni par CarteDonnee (null dans l'écran plein lui-même). */
val LocalToutVoir = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * « Tout voir (12) » : en bas d'une carte détaillée résumée, ouvre la même carte en écran plein, sans limite de hauteur.
 * Rien dans l'écran plein lui-même ni hors d'une CarteDonnee.
 */
@Composable
fun BoutonToutVoir(texte: String) {
    val ouvrir = LocalToutVoir.current ?: return
    TextButton(onClick = ouvrir, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
        Text(texte, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}

/** Un dialogue plein écran : une barre de titre, puis [contenu] dans la place qui reste ; le retour ferme. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialoguePleinEcran(titre: String, onFermer: () -> Unit, contenu: @Composable () -> Unit) {
    Dialog(onDismissRequest = onFermer, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // La fenêtre du dialogue a ses propres barres : icônes sombres sur fond clair, sinon l'heure est invisible.
        val vue = LocalView.current
        val sombre = LocalSombre.current
        SideEffect {
            (vue.parent as? DialogWindowProvider)?.window?.let { f ->
                WindowCompat.getInsetsController(f, vue).apply { isAppearanceLightStatusBars = !sombre; isAppearanceLightNavigationBars = !sombre }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TopAppBar(
                    title = { Text(titre, maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = onFermer) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                )
                contenu()
            }
        }
    }
}

/** L'écran plein d'une carte : son titre et son contenu en entier (mode détaillé). */
@Composable
internal fun PleinEcranCarte(
    titre: String,
    fraicheur: com.yogistudio.cesson.core.donnees.Fraicheur?,
    maintenant: java.time.Instant,
    onFermer: () -> Unit,
    contenu: @Composable () -> Unit,
) {
    DialoguePleinEcran(titre, onFermer) {
        // Grand écran : le contenu reste à une largeur lisible, au centre.
        Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 24.dp)) {
                CompositionLocalProvider(LocalCompact provides false, LocalPleinEcran provides true, LocalToutVoir provides null) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        contenu()
                        // La source et la date des données, comme sur la carte (exigence de Google Play).
                        fraicheur?.let {
                            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            LigneFraicheur(it, maintenant)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hauteur maximale d'une carte détaillée : trois fois sa hauteur compacte, entre 300 et 560 dp (sur un écran de
 * téléphone, environ 650 dp sont visibles entre les barres). Les hauteurs compactes sont relevées quand les cartes
 * s'affichent en compact ; tant qu'une carte n'a pas été vue en compact, 560 dp.
 */
object HauteursCompactes {
    private val parCarte = mutableStateMapOf<String, Float>()
    val MIN = 300.dp
    val MAX = 560.dp

    internal fun noter(titre: String, hauteur: Dp) {
        if (parCarte[titre] != hauteur.value) parCarte[titre] = hauteur.value
    }

    fun maxDetaille(titre: String): Dp = parCarte[titre]?.let { (it * 3).dp.coerceIn(MIN, MAX) } ?: MAX
}
