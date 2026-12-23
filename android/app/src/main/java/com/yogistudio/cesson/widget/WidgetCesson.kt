package com.yogistudio.cesson.widget

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Clock
import kotlin.time.Instant
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.MainActivity
import com.yogistudio.cesson.R
import com.yogistudio.cesson.core.preferences.AFFICHAGE_CLAIR
import com.yogistudio.cesson.core.preferences.AFFICHAGE_SOMBRE
import com.yogistudio.cesson.core.ui.CouleursClaires
import com.yogistudio.cesson.core.ui.CouleursSombres
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** En dessous, une seule ligne ; au-dessus (deux cases de haut), la ligne et des tuiles. */
private val HAUTEUR_GRAND = 150.dp

/** À partir de cette largeur, il y a la place d'écrire les alertes et de mettre deux colonnes. */
private val LARGEUR_CONFORT = 290.dp

/** En dessous, une alerte prend la place du maximum et du minimum : son niveau doit rester lisible en entier. */
private val LARGEUR_MIN_MAX = 330.dp

/** Une case de haut fait jusqu'à 140 dp sur un écran allongé : la ligne garde une hauteur soignée, centrée. */
private val HAUTEUR_LIGNE_MAX = 84.dp

/** Une ligne de texte de 12 sp, interligne compris. */
private val HAUTEUR_TEXTE = 15.5.dp

/** Au-delà, le titre d'une alerte ne tient pas sur une ligne, à côté de son pictogramme. */
private const val TITRE_UNE_LIGNE = 16

/** Même chose pour le détail d'une tuile du grand format. */
private const val DETAIL_UNE_LIGNE = 18

/** Une tuile du grand format : de quoi mettre un texte sur deux lignes, puis de quoi y mettre les deux. */
private val HAUTEUR_TUILE_RETOUR = 45.dp
private val HAUTEUR_TUILE_CONFORT = 66.dp

/** En dessous, « Vagues-submersion » ne tient pas sur la ligne d'une tuile. */
private val LARGEUR_TITRE_ENTIER = 360.dp

/** La mention de Météo-France sous la ligne. */
private val HAUTEUR_SOURCE = 14.dp

/**
 * Widget de l'écran d'accueil. Sur une ligne (4 × 1) : météo du jour, alertes, lever et coucher du soleil. Plus haut :
 * la même ligne en tête, puis des tuiles (alertes, puis bus, train, collecte). Android le rafraîchit toutes les 30 min
 * (et l'app à chaque actualisation) ; un appui ouvre l'app. Il ne lit que des données publiques et n'envoie rien.
 *
 * [exemple] : contenu d'aperçu pour les Réglages, sans réseau.
 */
class WidgetCesson(private val exemple: ContenuWidget? = null) : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as CessonApp
        val p = app.preferences
        val transparence = p.transparenceWidget.first()
        val teinte = p.teinteWidget.first()
        val version = versionWidget.value
        val premier = exemple ?: run {
            app.depot.chargerCache()
            withTimeoutOrNull(10_000) { runCatching { app.depot.rafraichir() } } // hors connexion : le cache suffit
            lireContenu(app.services)
        }
        provideContent {
            // Glance ne relance pas provideGlance() pour un widget déjà en cours d'affichage : on suit donc ici les
            // réglages et les demandes d'actualisation.
            val t by p.transparenceWidget.collectAsState(transparence)
            val couleurs by p.teinteWidget.collectAsState(teinte)
            val v by versionWidget.collectAsState(version)
            val contenu by produceState(premier, v) { if (exemple == null && v != version) value = lireContenu(app.services) }
            GlanceTheme(colors = palette(couleurs)) {
                if (LocalSize.current.height < HAUTEUR_GRAND) Ligne(contenu.bandeau, fond(couleurs, t))
                else Grand(contenu, fond(couleurs, t))
            }
        }
    }
}

private fun palette(teinte: String) = when (teinte) {
    AFFICHAGE_CLAIR -> ColorProviders(light = CouleursClaires, dark = CouleursClaires)
    AFFICHAGE_SOMBRE -> ColorProviders(light = CouleursSombres, dark = CouleursSombres)
    else -> ColorProviders(light = CouleursClaires, dark = CouleursSombres)
}

private fun fond(teinte: String, transparence: Int): ColorProvider {
    val opacite = 1f - transparence / 100f
    val clair = CouleursClaires.surface.copy(alpha = opacite)
    val sombre = CouleursSombres.surface.copy(alpha = opacite)
    return ColorProvider(day = if (teinte == AFFICHAGE_SOMBRE) sombre else clair, night = if (teinte == AFFICHAGE_CLAIR) clair else sombre)
}

private fun IconeMeteo.image(): Int = when (this) {
    IconeMeteo.SOLEIL -> R.drawable.ic_meteo_soleil
    IconeMeteo.LUNE -> R.drawable.ic_meteo_lune
    IconeMeteo.SOLEIL_NUAGE -> R.drawable.ic_meteo_soleil_nuage
    IconeMeteo.LUNE_NUAGE -> R.drawable.ic_meteo_lune_nuage
    IconeMeteo.NUAGE -> R.drawable.ic_meteo_nuage
    IconeMeteo.BROUILLARD -> R.drawable.ic_meteo_brouillard
    IconeMeteo.BRUINE -> R.drawable.ic_meteo_bruine
    IconeMeteo.PLUIE -> R.drawable.ic_meteo_pluie
    IconeMeteo.NEIGE -> R.drawable.ic_meteo_neige
    IconeMeteo.ORAGE -> R.drawable.ic_meteo_orage
}

private fun Picto.image(): Int = when (this) {
    Picto.VENT -> R.drawable.ic_alerte_vent
    Picto.PLUIE -> R.drawable.ic_alerte_pluie
    Picto.ORAGES -> R.drawable.ic_alerte_orages
    Picto.CRUES -> R.drawable.ic_alerte_crues
    Picto.NEIGE -> R.drawable.ic_alerte_neige
    Picto.CANICULE -> R.drawable.ic_alerte_canicule
    Picto.FROID -> R.drawable.ic_alerte_froid
    Picto.AVALANCHES -> R.drawable.ic_alerte_avalanches
    Picto.VAGUES -> R.drawable.ic_alerte_vagues
    Picto.POLLUTION -> R.drawable.ic_alerte_pollution
    Picto.POLLENS -> R.drawable.ic_alerte_pollens
    Picto.MALADIE -> R.drawable.ic_alerte_maladie
    Picto.COLLECTE -> R.drawable.ic_alerte_collecte
    Picto.TRAIN -> R.drawable.ic_alerte_train
    Picto.FAVORI -> R.drawable.ic_alerte_favori
    Picto.BUS -> R.drawable.ic_alerte_bus
    Picto.METRO -> R.drawable.ic_alerte_metro
}

@Composable
private fun Ligne(b: BandeauWidget, fond: ColorProvider) {
    val taille = LocalSize.current
    val large = taille.width >= LARGEUR_CONFORT
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val hauteur = minOf(taille.height, HAUTEUR_LIGNE_MAX)
        Column(
            GlanceModifier.fillMaxWidth().height(hauteur).background(fond).cornerRadius(24.dp)
                .padding(horizontal = if (large) 16.dp else 10.dp).clickable(actionStartActivity<MainActivity>()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val place = if (b.source == null) hauteur else hauteur - HAUTEUR_SOURCE
            Tete(b, large, place, GlanceModifier.fillMaxWidth().defaultWeight())
            // Tout en bas et très petite : la licence de Météo-France l'exige, même sur une ligne.
            b.source?.let {
                Box(GlanceModifier.height(HAUTEUR_SOURCE), contentAlignment = Alignment.TopCenter) {
                    Text(it, style = style(8, GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
                }
            }
        }
    }
}

/** Météo à gauche, alertes au milieu (ou le temps qu'il fait, quand tout va bien), soleil à droite. */
@Composable
private fun Tete(b: BandeauWidget, large: Boolean, hauteur: Dp, modifier: GlanceModifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val m = b.meteo
        if (m == null) {
            Text("Ouvrez Cesson'App pour charger la météo.", style = style(13, GlanceTheme.colors.onSurface), maxLines = 2,
                modifier = GlanceModifier.defaultWeight())
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(ImageProvider(iconeMeteo(m.code, m.jour).image()), contentDescription = m.libelle,
                    modifier = GlanceModifier.size(if (m.vent == null) 38.dp else if (hauteur < 54.dp) 26.dp else 32.dp))
                m.vent?.let {
                    Row(GlanceModifier.semantics { contentDescription = "Vent : $it kilomètres par heure" },
                        verticalAlignment = Alignment.CenterVertically) {
                        Image(ImageProvider(R.drawable.ic_alerte_vent), contentDescription = null, modifier = GlanceModifier.size(12.dp),
                            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant))
                        Spacer(GlanceModifier.width(3.dp))
                        Text("$it km/h", style = style(11, GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
                    }
                }
            }
            val alerte = b.alertes.isNotEmpty()
            val ecart = if (alerte) 6.dp else 8.dp
            Spacer(GlanceModifier.width(ecart))
            Text("${m.temperature}°", style = style(26, GlanceTheme.colors.onSurface, FontWeight.Medium), maxLines = 1)
            if (!alerte || LocalSize.current.width >= LARGEUR_MIN_MAX * agrandissement()) {
                Spacer(GlanceModifier.width(ecart))
                Column(GlanceModifier.semantics { contentDescription = "Maximum ${m.max} degrés, minimum ${m.min} degrés" }) {
                    Text("${m.max}°", style = style(13, GlanceTheme.colors.onSurface, FontWeight.Bold), maxLines = 1)
                    Text("${m.min}°", style = style(13, GlanceTheme.colors.onSurfaceVariant), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.width(if (!large) 8.dp else if (alerte) 10.dp else 14.dp))
            Row(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                if (b.alertes.isEmpty()) Text(m.libelle, style = style(14, GlanceTheme.colors.onSurface), maxLines = 2)
                else Alertes(b.alertes, large, hauteur)
            }
        }
        Spacer(GlanceModifier.width(8.dp))
        Column {
            b.lever?.let { Soleil(R.drawable.ic_soleil_lever, "Lever du soleil", it) }
            Spacer(GlanceModifier.height(3.dp))
            b.coucher?.let { Soleil(R.drawable.ic_soleil_coucher, "Coucher du soleil", it) }
        }
    }
}

/**
 * Deux cases de haut et plus : la ligne en tête, sans ses alertes, qui prennent ici chacune une tuile avec leur
 * niveau écrit. Puis les informations pratiques, sur deux colonnes (une seule si le widget est étroit).
 */
@Composable
private fun Grand(c: ContenuWidget, fond: ColorProvider) {
    val taille = LocalSize.current
    val large = taille.width >= LARGEUR_CONFORT
    val colonnes = if (large) 2 else 1
    val source = c.bandeau.source
    // Avec la mention de la source, les tuiles se serrent un peu : deux rangées tiennent encore sur deux cases.
    val rangeesMax = (if (source == null) (taille.height.value - 94f) / 42f else (taille.height.value - 108f) / 38f).toInt().coerceIn(1, if (large) 3 else 6)
    // Sans les marges (16), la tête (68), le trait (5) et la mention.
    val placeTuiles = taille.height - 89.dp - if (source == null) 0.dp else HAUTEUR_SOURCE
    // Une alerte au texte long : des rangées moins nombreuses, assez hautes pour l'écrire sur deux lignes.
    val longue = large && c.bandeau.alertes.any { it.detail.length > DETAIL_UNE_LIGNE || it.titre.length > TITRE_UNE_LIGNE }
    val rangees = if (longue && rangeesMax > 2) (placeTuiles / (HAUTEUR_TUILE_RETOUR * agrandissement())).toInt().coerceIn(2, rangeesMax) else rangeesMax
    val t = choisirTuiles(c.bandeau.alertes, c.informations, rangees * colonnes)
    val cases: List<TuileWidget?> = if (t.alertesCachees > 0) t.visibles + null else t.visibles // null : l'invitation
    Column(
        GlanceModifier.fillMaxSize().background(fond).cornerRadius(24.dp).padding(horizontal = if (large) 16.dp else 10.dp, vertical = 8.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Tete(c.bandeau.copy(alertes = emptyList()), large, 68.dp, GlanceModifier.fillMaxWidth().height(68.dp))
        if (cases.isNotEmpty()) {
            Box(GlanceModifier.fillMaxWidth().height(1.dp).background(GlanceTheme.colors.surfaceVariant)) {}
            Spacer(GlanceModifier.height(4.dp))
        }
        val lignesTuiles = cases.chunked(colonnes)
        val hauteurTuile = placeTuiles / maxOf(1, lignesTuiles.size)
        lignesTuiles.forEach { rangee ->
            Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                rangee.forEachIndexed { i, tuile ->
                    if (i > 0) Spacer(GlanceModifier.width(10.dp))
                    Row(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        if (tuile != null) Tuile(tuile, hauteurTuile / agrandissement()) else Invitation("+${t.alertesCachees} dans l'app")
                    }
                }
                if (rangee.size < colonnes) {
                    Spacer(GlanceModifier.width(10.dp))
                    Spacer(GlanceModifier.defaultWeight())
                }
            }
        }
        source?.let { Text(it, style = style(10, GlanceTheme.colors.onSurfaceVariant), maxLines = 1) }
    }
}

/**
 * Le pictogramme, le titre et le détail. Un texte trop long passe à la ligne si la tuile est assez haute ([hauteur], à
 * taille de texte normale) ; si elle l'est tout juste, le détail d'abord, en caractères un peu plus petits.
 */
@Composable
private fun Tuile(a: TuileWidget, hauteur: Dp) {
    val largeur = LocalSize.current.width
    val deuxColonnes = largeur >= LARGEUR_CONFORT // sur une seule colonne, tout tient sur la ligne
    val detailLong = deuxColonnes && a.detail.length > DETAIL_UNE_LIGNE
    val titreLong = deuxColonnes && a.titre.length > TITRE_UNE_LIGNE
    val serree = hauteur < HAUTEUR_TUILE_CONFORT
    val retour = hauteur >= HAUTEUR_TUILE_RETOUR && (detailLong || titreLong)
    val moins = if (retour && serree) 1 else 0
    val lignesTitre = if (retour && (!serree || !detailLong)) 2 else 1
    val titre = when {
        lignesTitre == 2 -> titre(a, 2)
        titreLong && largeur < LARGEUR_TITRE_ENTIER * agrandissement() -> titre(a, 1)
        else -> a.titre
    }
    Badge(a, 30.dp)
    Spacer(GlanceModifier.width(8.dp))
    Column {
        Text(titre, style = style(13 - moins, GlanceTheme.colors.onSurface, FontWeight.Bold), maxLines = lignesTitre)
        Text(a.detail, style = style(12 - moins, GlanceTheme.colors.onSurfaceVariant), maxLines = if (retour && detailLong) 2 else 1)
    }
}

/**
 * Une alerte : son pictogramme et deux lignes. À plusieurs : les deux premières, une par ligne, puis l'invitation à
 * ouvrir l'app pour le reste (tout le widget l'ouvre). Faute de hauteur ou de largeur, une seule est montrée.
 */
@Composable
private fun Alertes(alertes: List<TuileWidget>, large: Boolean, hauteur: Dp) {
    val premiere = alertes.first()
    if (!large) {
        Badge(premiere, 30.dp)
        invitation(alertes.size, 1)?.let {
            Spacer(GlanceModifier.width(4.dp))
            Text(it.substringBefore(" "), style = style(13, GlanceTheme.colors.primary, FontWeight.Bold), maxLines = 1)
        }
        return
    }
    // Le niveau sous le pictogramme, sur toute la largeur, et des retours à la ligne : à côté, il était coupé.
    val lignes = (hauteur / (HAUTEUR_TEXTE * agrandissement())).toInt()
    if (alertes.size == 1 || lignes < 4) {
        val suite = invitation(alertes.size, 1)
        // Faute de place pour les deux, le niveau passe avant la fin du titre.
        val deuxLignes = lignes >= 4 || (lignes == 3 && titreLong(premiere) && LocalSize.current.width >= LARGEUR_MIN_MAX * agrandissement())
        Column {
            LigneAlerte(premiere, if (deuxLignes) 2 else 1)
            if (suite != null) Invitation(suite) else Niveau(premiere, if (lignes >= 4 || (lignes == 3 && !deuxLignes)) 2 else 1)
        }
        return
    }
    val suite = invitation(alertes.size, ALERTES_VISIBLES)
    Column {
        alertes.take(ALERTES_VISIBLES).forEachIndexed { i, a ->
            if (i > 0) Spacer(GlanceModifier.height(3.dp))
            LigneAlerte(a)
            if (suite == null && lignes >= 5) Niveau(a, 1)
        }
        suite?.let { Invitation(it) }
    }
}

/** Taille du texte choisie dans les réglages d'Android : 1 par défaut. */
@Composable
private fun agrandissement() = LocalContext.current.resources.configuration.fontScale

/** Les vigilances à deux mots : « Pluie-inondation », « Neige-verglas », « Vagues-submersion ». */
private val PHENOMENES_COMPOSES = setOf(Picto.PLUIE, Picto.NEIGE, Picto.VAGUES)

private fun titreLong(a: TuileWidget) = a.picto in PHENOMENES_COMPOSES || a.titre.length > TITRE_UNE_LIGNE

/** Sur une seule ligne, « Pluie-inondation » devient « Pluie » : le pictogramme dit le reste. */
private fun titre(a: TuileWidget, lignes: Int) = when {
    !titreLong(a) || "-" !in a.titre || a.picto !in PHENOMENES_COMPOSES -> a.titre
    lignes == 1 -> a.titre.substringBefore("-")
    else -> a.titre.replace("-", "-\u200B") // Android ne coupe pas de lui-même après un trait d'union
}

@Composable
private fun LigneAlerte(a: TuileWidget, lignes: Int = 1) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge(a, 20.dp)
        Spacer(GlanceModifier.width(5.dp))
        Text(titre(a, lignes),
            style = style(12, GlanceTheme.colors.onSurface, FontWeight.Bold), maxLines = lignes)
    }
}

@Composable
private fun Niveau(a: TuileWidget, lignes: Int) =
    Text(a.detail, style = style(12, GlanceTheme.colors.onSurfaceVariant), maxLines = lignes)

@Composable
private fun Invitation(texte: String) =
    Text("$texte ›", style = style(12, GlanceTheme.colors.primary, FontWeight.Bold), maxLines = 1)

@Composable
private fun Badge(a: TuileWidget, cote: Dp) {
    Box(GlanceModifier.size(cote).semantics { contentDescription = "${a.titre}, ${a.detail}" }, contentAlignment = Alignment.Center) {
        Image(ImageProvider(R.drawable.fond_badge), contentDescription = null, modifier = GlanceModifier.size(cote),
            colorFilter = ColorFilter.tint(ColorProvider(Color(a.fond))))
        Image(ImageProvider(a.picto.image()), contentDescription = null, modifier = GlanceModifier.size(cote * 0.66f),
            colorFilter = ColorFilter.tint(ColorProvider(if (a.glypheClair) Color.White else Color(0xFF2B1F08))))
    }
}

@Composable
private fun Soleil(icone: Int, description: String, heure: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(icone), contentDescription = description, modifier = GlanceModifier.size(17.dp))
        Spacer(GlanceModifier.width(5.dp))
        Text(heure, style = style(13, GlanceTheme.colors.onSurface), maxLines = 1)
    }
}

private fun style(taille: Int, couleur: ColorProvider, graisse: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = taille.sp, color = couleur, fontWeight = graisse)

/** Entrée « 4 × 1 » du menu des widgets d'Android. */
class RecepteurWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WidgetCesson()
}

/** Entrée « 4 × 2 » : le même widget, seule la taille de départ change (la présentation suit la hauteur). */
class RecepteurGrandWidget : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WidgetCesson()
}
