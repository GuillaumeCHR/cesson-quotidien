package com.yogistudio.cesson.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.appwidget.runComposition
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.core.preferences.AFFICHAGE_CLAIR
import com.yogistudio.cesson.core.preferences.AFFICHAGE_SOMBRE
import com.yogistudio.cesson.core.preferences.AFFICHAGE_TELEPHONE
import com.yogistudio.cesson.core.ui.CarteDonnee
import com.yogistudio.cesson.core.ui.CessonTheme
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val HAUTEUR_APERCU = 76.dp
private val HAUTEUR_APERCU_GRAND = 184.dp

/** L'aperçu montre toujours une alerte : sans alerte en cours, celle-ci, annoncée comme un exemple. */
private val ALERTE_EXEMPLE = TuileWidget(Picto.VENT, "Vent violent", "Vigilance orange", 0xFFF2994A, glypheClair = false, rang = 10)
private val METEO_EXEMPLE = MeteoWidget(9, 6, 11, "Nuageux", 2, jour = true, vent = 20)

/** Transparence et couleurs du widget, avec son vrai rendu sur un fond clair et foncé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReglageWidget(app: CessonApp) {
    val portee = rememberCoroutineScope()
    val transparence by app.preferences.transparenceWidget.collectAsStateWithLifecycle(0)
    val teinte by app.preferences.teinteWidget.collectAsStateWithLifecycle(AFFICHAGE_TELEPHONE)
    val reel by produceState<ContenuWidget?>(null) {
        value = ContenuWidget(lireBandeau(app.services)) // tout de suite, avec le cache
        value = lireContenu(app.services) // puis les prochains bus (réseau)
    }
    val discret = MaterialTheme.typography.bodySmall
    val couleurDiscrete = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Sur une ligne : la météo du jour, les vigilances, les alertes dont la notification est activée, le lever et le " +
            "coucher du soleil. Agrandi en hauteur, il détaille les alertes et ajoute le bus, le train et la collecte.",
            style = discret, color = couleurDiscrete)
        reel?.let { c ->
            val b = c.bandeau
            val exemple = b.alertes.isEmpty()
            Apercu(c.copy(bandeau = b.copy(meteo = b.meteo ?: METEO_EXEMPLE, alertes = b.alertes.ifEmpty { listOf(ALERTE_EXEMPLE) })))
            if (exemple) Text("Aperçu avec une vigilance d'exemple : il n'y a pas d'alerte en ce moment.", style = discret, color = couleurDiscrete)
        }
        Text("Transparence du fond : $transparence %", style = MaterialTheme.typography.bodyLarge)
        var curseur by remember(transparence) { mutableFloatStateOf(transparence.toFloat()) }
        Slider(
            value = curseur, valueRange = 0f..100f, steps = 9,
            onValueChange = { v ->
                curseur = v
                portee.launch { app.preferences.enregistrerTransparenceWidget((v / 10).roundToInt() * 10) }
            },
            modifier = Modifier.semantics { contentDescription = "Transparence du fond du widget"; stateDescription = "$transparence %" },
        )
        Text("Couleur du texte", style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(AFFICHAGE_TELEPHONE to "Automatique", AFFICHAGE_SOMBRE to "Clair", AFFICHAGE_CLAIR to "Foncé").forEach { (id, libelle) ->
                FilterChip(selected = teinte == id, onClick = { portee.launch { app.preferences.enregistrerTeinteWidget(id) } }, label = { Text(libelle) })
            }
        }
        Text("Automatique suit le mode clair ou sombre du téléphone. Sur un fond très transparent, choisissez la couleur qui " +
            "se lit le mieux sur votre fond d'écran.", style = discret, color = couleurDiscrete)
    }
}

@Composable
private fun Apercu(c: ContenuWidget) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF24425C), Color(0xFF5F8FA8), Color(0xFFE8D9B8))))
            .padding(8.dp),
    ) {
        val largeur = maxWidth
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Rendu(c, largeur, HAUTEUR_APERCU)
            if (c.informations.isNotEmpty()) Rendu(c, largeur, HAUTEUR_APERCU_GRAND)
        }
        // L'aperçu ne s'ouvre pas au toucher, et TalkBack n'y lit pas une fausse alerte.
        Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        })
    }
}

/** Le widget lui-même, dessiné par Glance : il suit les réglages en direct. */
@OptIn(ExperimentalGlanceApi::class)
@Composable
private fun Rendu(c: ContenuWidget, largeur: Dp, hauteur: Dp) {
    val context = LocalContext.current
    val vues by remember(c, largeur, hauteur) {
        WidgetCesson(c).runComposition(context, sizes = listOf(DpSize(largeur, hauteur))).catch { }
    }.collectAsState(null as RemoteViews?)
    AndroidView(
        // TalkBack lit « Aperçu du widget », pas une alerte d'exemple.
        factory = { FrameLayout(it).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS } },
        modifier = Modifier.fillMaxWidth().height(hauteur).clearAndSetSemantics { contentDescription = "Aperçu du widget" },
        update = { cadre ->
            vues?.let { v ->
                cadre.removeAllViews()
                cadre.addView(v.apply(cadre.context, cadre))
            }
        },
    )
}

/** Réglage ouvert par un appui long sur le widget (Android 12 et plus). Le choix vaut pour tous les widgets de l'app. */
class ReglageWidgetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as CessonApp
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        lifecycleScope.launch { app.depot.chargerCache() }
        setContent {
            val affichage by app.preferences.affichage.collectAsStateWithLifecycle(AFFICHAGE_TELEPHONE)
            val sombre = when (affichage) {
                AFFICHAGE_CLAIR -> false
                AFFICHAGE_SOMBRE -> true
                else -> isSystemInDarkTheme()
            }
            CessonTheme(sombre) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CarteDonnee("Widget", Icons.Rounded.Widgets) { ReglageWidget(app) }
                        Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text("Terminé") }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        lifecycleScope.launch { actualiserWidgets(application) }
    }
}
