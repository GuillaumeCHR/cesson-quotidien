package com.yogistudio.cesson.ui

import kotlin.math.tan
import kotlin.math.log2
import kotlin.math.asinh
import kotlin.math.PI
import org.osmdroid.util.TileSystem
import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import com.yogistudio.cesson.pratique.Balade
import com.yogistudio.cesson.pratique.Piste
import com.yogistudio.cesson.pratique.balades
import com.yogistudio.cesson.pratique.resume
import com.yogistudio.cesson.pratique.TypePiste
import com.yogistudio.cesson.pratique.detail
import com.yogistudio.cesson.pratique.velo
import org.osmdroid.views.overlay.Polyline
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.BuildConfig
import com.yogistudio.cesson.CessonApp
import com.yogistudio.cesson.core.donnees.EtatModule
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.core.ui.DialoguePleinEcran
import com.yogistudio.cesson.core.ui.rememberMaintenant
import com.yogistudio.cesson.equipements.equipements
import com.yogistudio.cesson.equipements.etiquetteOuverture
import com.yogistudio.cesson.equipements.ouverture
import com.yogistudio.cesson.position.Position
import com.yogistudio.cesson.position.rememberDemandePosition
import com.yogistudio.cesson.pratique.bornes
import com.yogistudio.cesson.pratique.accessibilite
import com.yogistudio.cesson.pratique.entreeAccessible
import com.yogistudio.cesson.pratique.pastilles
import com.yogistudio.cesson.pratique.carburants
import com.yogistudio.cesson.pratique.defibrillateurs
import com.yogistudio.cesson.pratique.formaterPuissance
import com.yogistudio.cesson.pratique.toujoursAccessible
import com.yogistudio.cesson.transport.ErreurStar
import com.yogistudio.cesson.transport.ParcRelais
import com.yogistudio.cesson.transport.parcsRelais
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.net.URLEncoder
import java.time.Instant

/** Emprise des tuiles servies par le Pi (backend/deploy/raspberry/tuiles.py) : la commune avec une large marge. */
private val EMPRISE = BoundingBox(48.30, -1.50, 48.05, -1.68)
private val COMMUNE = BoundingBox(48.16041, -1.550313, 48.0866, -1.636682)
private val MAIRIE = GeoPoint(48.1213, -1.6027)

fun dansCesson(c: Coord): Boolean = COMMUNE.contains(c.lat, c.lon)

/** Catégories d'épingles, avec leur couleur et leur filtre. */
enum class Categorie(val libelle: String, val couleur: Color) {
    EQUIPEMENTS("Équipements", Color(0xFF2E7D5B)),
    DEFIBRILLATEURS("Défibrillateurs", Color(0xFFC62828)),
    CARBURANTS("Carburants", Color(0xFFE08A00)),
    BORNES("Bornes de recharge", Color(0xFF1565C0)),
    PARC_RELAIS("Parc relais", Color(0xFF6A3FA0)),
    ACCESSIBLES("Lieux accessibles", Color(0xFF00838F)),
    PARKINGS_VELO("Parkings vélos", Color(0xFF5D4037)),
    GONFLAGE("Gonflage vélo", Color(0xFFAD1457)),
    PISTES("Pistes cyclables", Color(0xFF0D5BA6)),
}

/** Masquées à l'ouverture : elles couvriraient les autres. */
private val MASQUEES_AU_DEPART = setOf(Categorie.BORNES, Categorie.ACCESSIBLES, Categorie.PARKINGS_VELO, Categorie.GONFLAGE, Categorie.PISTES)

private val TypePiste.couleur: Color get() = when (this) {
    TypePiste.PISTE -> Color(0xFF0D5BA6)
    TypePiste.PARTAGEE -> Color(0xFF8E24AA)
    TypePiste.CHAUSSEE -> Color(0xFFD84315)
}

/** Une épingle : ce que la fiche affiche quand on la touche. */
data class Epingle(val categorie: Categorie, val nom: String, val detail: String?, val coord: Coord, val fiche: String? = null)

/**
 * Carte de Cesson-Sévigné : tuiles OpenStreetMap relayées par le serveur de l'app (OpenStreetMap ne voit pas
 * les utilisateurs), lieux de l'app en épingles filtrables, position à la demande. La position reste sur le
 * téléphone ; hors de Cesson, la carte reste sur la commune, sans point « vous êtes ici ».
 *
 * [baladeId] : ouverte depuis une balade, la carte cadre son tracé et masque les épingles ; fermer sa fiche les rend.
 */
@Composable
fun EcranCarte(app: CessonApp, baladeId: String? = null) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val maintenant = rememberMaintenant()
    val equipements by remember(app) { app.depot.equipements() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val defibs by remember(app) { app.depot.defibrillateurs() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val bornes by remember(app) { app.depot.bornes() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val carburants by remember(app) { app.depot.carburants() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val accessibilite by remember(app) { app.depot.accessibilite() }.collectAsStateWithLifecycle(EtatModule.Absent)
    val velo by remember(app) { app.depot.velo() }.collectAsStateWithLifecycle(EtatModule.Absent)
    var parcs by remember { mutableStateOf<List<ParcRelais>>(emptyList()) }
    LaunchedEffect(Unit) { parcs = try { app.star.parcsRelais() } catch (_: ErreurStar) { emptyList() } }
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    val balades by remember(app) { app.depot.balades() }.collectAsStateWithLifecycle(EtatModule.Absent)
    var baladeOuverte by rememberSaveable { mutableStateOf(baladeId != null) }
    val balade = (balades as? EtatModule.Disponible)?.fichier?.donnees?.balades
        ?.firstOrNull { baladeOuverte && it.id == baladeId && it.traces.isNotEmpty() }
    val auDepart = remember { (Categorie.entries - MASQUEES_AU_DEPART).map { it.name }.toSet() }
    var actives by rememberSaveable { mutableStateOf(if (baladeId == null) auDepart else emptySet()) }
    var choisie by remember { mutableStateOf<Epingle?>(null) }
    var horsCesson by remember { mutableStateOf(false) }
    var suivre by remember { mutableStateOf(false) }

    val epingles = buildList {
        (equipements as? EtatModule.Disponible)?.fichier?.donnees?.equipements?.forEach { e ->
            val c = e.lieu.coord ?: return@forEach
            val etat = e.espaces.firstOrNull()?.let { etiquetteOuverture(ouverture(it, maintenant), maintenant) }
            add(Epingle(Categorie.EQUIPEMENTS, e.lieu.nom, etat?.let { (p, d) -> listOfNotNull(p, d).joinToString(" · ") }, c))
        }
        (defibs as? EtatModule.Disponible)?.fichier?.donnees?.defibrillateurs?.forEach { d ->
            val c = d.lieu.coord ?: return@forEach
            add(Epingle(Categorie.DEFIBRILLATEURS, d.lieu.nom,
                if (d.toujoursAccessible) "Dehors, accès libre" else if (d.libreAcces) "Accès libre aux heures du lieu" else "Accès restreint", c))
        }
        (carburants as? EtatModule.Disponible)?.fichier?.donnees?.stations?.forEach { s ->
            val c = s.lieu.coord ?: return@forEach
            add(Epingle(Categorie.CARBURANTS, s.lieu.nom, if (s.automate2424) "Automate 24 h/24" else null, c))
        }
        (bornes as? EtatModule.Disponible)?.fichier?.donnees?.stations?.forEach { s ->
            val c = s.lieu.coord ?: return@forEach
            add(Epingle(Categorie.BORNES, s.lieu.nom, "${formaterPuissance(s.puissanceMax)} · ${s.points} point${if (s.points > 1) "s" else ""}", c))
        }
        // Lieux dont l'entrée est sans marche d'après acceslibre : de plain-pied, ou avec rampe ou ascenseur. Masqués par
        // défaut : près de 300 épingles couvriraient les autres.
        (accessibilite as? EtatModule.Disponible)?.fichier?.donnees?.etablissements?.forEach { e ->
            val c = e.lieu.coord ?: return@forEach
            if (!e.acces.entreeAccessible) return@forEach
            add(Epingle(Categorie.ACCESSIBLES, e.lieu.nom,
                listOfNotNull(e.activite, e.acces.pastilles().joinToString(" · ") { it.first }).joinToString("\n"), c, e.lieu.url))
        }
        (velo as? EtatModule.Disponible)?.fichier?.donnees?.let { d ->
            d.parkings.forEach { p ->
                add(Epingle(Categorie.PARKINGS_VELO, p.lieu.nom, listOfNotNull("${p.type.libelle} · ${p.detail()}", p.lieu.adresse).joinToString("\n"),
                    p.lieu.coord ?: return@forEach))
            }
            d.gonflages.forEach { g -> add(Epingle(Categorie.GONFLAGE, g.lieu.nom, g.detail(), g.lieu.coord ?: return@forEach)) }
        }
        parcs.filter { it.idparc == "CVI" }.forEach { p ->
            val c = p.coordonnees ?: return@forEach
            add(Epingle(Categorie.PARC_RELAIS, "Parc relais ViaSilva",
                if (!p.ouvert) "Fermé" else "${p.jrdinfosoliste} places libres sur ${p.capacitesoliste}", Coord(c.lat, c.lon)))
        }
    }.filter { it.categorie.name in actives }

    val carte = remember { creerCarte(context) }
    // Les pistes, une seule fois par jeu de données : plus de 200 tracés, inutile de les recréer à chaque image.
    val pistes = (velo as? EtatModule.Disponible)?.fichier?.donnees?.pistes.orEmpty()
    val traces = remember(pistes) { pistes.map { traceDePiste(carte, it) } }
    val pistesVisibles = Categorie.PISTES.name in actives && traces.isNotEmpty()
    val traceBalade = remember(balade) { balade?.let { traceDeBalade(carte, it) }.orEmpty() }
    LaunchedEffect(balade) { balade?.let { cadrer(carte, it) } }
    val cycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(cycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> carte.onResume()
                Lifecycle.Event.ON_PAUSE -> carte.onPause()
                else -> {}
            }
        }
        cycle.addObserver(obs)
        onDispose { cycle.removeObserver(obs); carte.onDetach() }
    }
    // Position reçue après un appui sur « Me localiser » : dans Cesson, on y va ; dehors, on le dit et on reste.
    LaunchedEffect(position, suivre) {
        val p = position ?: return@LaunchedEffect
        if (!suivre) return@LaunchedEffect
        if (dansCesson(p)) carte.controller.animateTo(GeoPoint(p.lat, p.lon), 17.0, 600L) else horsCesson = true
        suivre = false
    }

    // osmdroid dessine au-delà de sa vue : sans cette coupe, la carte couvrirait la barre de titre.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView(factory = { carte }, modifier = Modifier.fillMaxSize(), update = { m ->
            m.overlays.removeAll { it is Marker || it is Polyline }
            if (pistesVisibles) m.overlays.addAll(traces) // sous les épingles
            m.overlays.addAll(traceBalade)
            balade?.depart?.coord?.let { d ->
                m.overlays.add(Marker(m).apply {
                    this.position = GeoPoint(d.lat, d.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = pastille(context, Color(0xFF2E7D5B), 9)
                    title = "Départ : ${balade.depart.nom}"
                    setOnMarkerClickListener { _, _ -> true }
                })
            }
            epingles.forEach { e ->
                m.overlays.add(Marker(m).apply {
                    this.position = GeoPoint(e.coord.lat, e.coord.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = pastille(context, e.categorie.couleur, 13)
                    title = e.nom
                    setOnMarkerClickListener { _, _ -> choisie = e; true }
                })
            }
            position?.takeIf { dansCesson(it) }?.let { p ->
                m.overlays.add(Marker(m).apply {
                    this.position = GeoPoint(p.lat, p.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = pastille(context, Color(0xFF1A73E8), 9, halo = true)
                    title = "Vous êtes ici"
                    setOnMarkerClickListener { _, _ -> true }
                })
            }
            m.invalidate()
        })

        // Filtres
        Column {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Categorie.entries.forEach { c ->
                val active = c.name in actives
                FilterChip(
                    selected = active,
                    onClick = { actives = if (active) actives - c.name else actives + c.name },
                    label = { Text(c.libelle) },
                    leadingIcon = { Box(Modifier.padding(2.dp)) { Text("●", color = c.couleur) } },
                    colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            }
        }
        if (pistesVisibles) LegendePistes(Modifier.padding(horizontal = 12.dp))
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (horsCesson) {
                Bandeau("Vous êtes en dehors de Cesson-Sévigné : la carte reste sur la commune.") { horsCesson = false }
            }
            if (balade != null && choisie == null) FicheTrace(balade) { baladeOuverte = false; actives = auDepart }
            choisie?.let { e ->
                Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 4.dp, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(e.categorie.libelle, style = MaterialTheme.typography.labelMedium, color = e.categorie.couleur)
                            Text(e.nom, style = MaterialTheme.typography.titleMedium)
                            e.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            TextButton(onClick = {
                                try {
                                    uri.openUri("geo:${e.coord.lat},${e.coord.lon}?q=${e.coord.lat},${e.coord.lon}(${URLEncoder.encode(e.nom, "UTF-8")})")
                                } catch (_: ActivityNotFoundException) { } catch (_: IllegalArgumentException) { }
                            }) { Text("Itinéraire") }
                            e.fiche?.let { url ->
                                TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text("Fiche acceslibre") }
                            }
                        }
                        IconButton(onClick = { choisie = null }) { Icon(Icons.Rounded.Close, contentDescription = "Fermer la fiche") }
                    }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                FloatingActionButton(onClick = { suivre = true; if (position == null) demande.demander() }) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "Me localiser")
                }
            }
        }
    }
}

/** Les trois sortes de pistes : la couleur, et le trait pointillé pour celles sur la chaussée. */
@Composable
private fun LegendePistes(modifier: Modifier = Modifier) {
    Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp, modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TypePiste.entries.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(width = 28.dp, height = 4.dp)) {
                        drawPath(Path().apply { moveTo(0f, center.y); lineTo(size.width, center.y) }, t.couleur,
                            style = Stroke(size.height, pathEffect = if (t == TypePiste.CHAUSSEE)
                                PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx())) else null))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(t.libelle, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Le tracé d'une piste ; il ne réagit pas au toucher, pour laisser les épingles et la carte répondre. */
private fun traceDePiste(carte: MapView, piste: Piste): Polyline = Polyline(carte, true, false).apply { // par un Path : sinon, pas de pointillé avant Android 9
    val d = carte.resources.displayMetrics.density
    setPoints(piste.trace.map { (lat, lon) -> GeoPoint(lat, lon) })
    outlinePaint.apply {
        color = piste.type.couleur.toArgb()
        strokeWidth = 3.5f * d
        if (piste.type == TypePiste.CHAUSSEE) pathEffect = DashPathEffect(floatArrayOf(7 * d, 4 * d), 0f)
        else strokeCap = Paint.Cap.ROUND
    }
    infoWindow = null
    setOnClickListener { _, _, _ -> false }
}

/** La carte de Cesson sur une balade, par-dessus la liste des balades. */
@Composable
fun CarteDeBalade(app: CessonApp, id: String, onFermer: () -> Unit) {
    DialoguePleinEcran("Carte de Cesson", onFermer) { EcranCarte(app, id) }
}

private val COULEUR_BALADE = Color(0xFFC2185B)

/** Le tracé d'une balade : un trait épais sur un liseré blanc, lisible sur tous les fonds. */
private fun traceDeBalade(carte: MapView, balade: Balade): List<Polyline> {
    val d = carte.resources.displayMetrics.density
    return listOf(Color.White to 7f, COULEUR_BALADE to 4f).flatMap { (couleur, largeur) ->
        balade.traces.map { morceau ->
            Polyline(carte, true, false).apply {
                setPoints(morceau.map { (lat, lon) -> GeoPoint(lat, lon) })
                outlinePaint.apply {
                    color = couleur.toArgb()
                    strokeWidth = largeur * d
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                infoWindow = null
                setOnClickListener { _, _, _ -> false }
            }
        }
    }
}

/** Cadre la carte sur le tracé entier, dès que sa taille est connue. */
private fun cadrer(carte: MapView, balade: Balade) {
    val trace = BoundingBox.fromGeoPoints(balade.traces.flatten().map { (lat, lon) -> GeoPoint(lat, lon) })
    // De la place en haut pour les filtres, et davantage en bas pour la fiche et le bouton de localisation.
    val h = trace.latitudeSpan
    val cadre = BoundingBox(trace.latNorth + 0.15 * h, trace.lonEast, trace.latSouth - 0.45 * h, trace.lonWest)
    val marge = (20 * carte.resources.displayMetrics.density).toInt()
    if (carte.isLayoutOccurred) carte.zoomToBoundingBox(cadre, false, marge)
    else carte.addOnFirstLayoutListener { _, _, _, _, _ -> carte.zoomToBoundingBox(cadre, false, marge) }
}

@Composable
private fun FicheTrace(balade: Balade, onFermer: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 4.dp, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 4.dp)) {
                Text("Balade ${balade.mode.libelle.lowercase()}", style = MaterialTheme.typography.labelMedium, color = COULEUR_BALADE)
                Text(balade.nom, style = MaterialTheme.typography.titleMedium)
                Text(balade.resume(), style = MaterialTheme.typography.bodyMedium)
                Text("Tracé indicatif : suivez le balisage sur place.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onFermer) { Icon(Icons.Rounded.Close, contentDescription = "Fermer la balade") }
        }
    }
}

@Composable
private fun Bandeau(texte: String, onFermer: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(texte, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onFermer) { Icon(Icons.Rounded.Close, contentDescription = "Fermer") }
        }
    }
}

/** Carte osmdroid réglée pour Cesson : tuiles du Pi, emprise et zooms bornés, attribution OpenStreetMap. */
private fun creerCarte(context: Context): MapView {
    Configuration.getInstance().apply {
        userAgentValue = "CessonApp/${BuildConfig.VERSION_NAME}"
        osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmdroidTileCache = File(context.cacheDir, "osmdroid/tuiles")
    }
    val source = XYTileSource("CessonPi", 12, 18, 256, ".png", arrayOf("${BuildConfig.DONNEES_URL}tuiles/"),
        "© les contributeurs d'OpenStreetMap")
    return MapView(context).apply {
        setTileSource(source)
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        // Tuiles du Pi : zooms 12 à 18. Au-delà de 18, osmdroid agrandit les tuiles du 18 : rien de plus à télécharger.
        minZoomLevel = 12.0
        maxZoomLevel = 20.0
        setScrollableAreaLimitDouble(EMPRISE)
        isVerticalMapRepetitionEnabled = false
        isHorizontalMapRepetitionEnabled = false
        controller.setZoom(14.0)
        controller.setCenter(MAIRIE)
        overlays.add(CopyrightOverlay(context))
        // Zoom minimal selon la taille de l'écran : la vue ne doit jamais dépasser l'emprise servie, sinon le fond gris
        // d'osmdroid apparaît là où le Pi n'a pas de tuile.
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val m = v as MapView
            val min = zoomMinimalCouvrant(r - l, b - t, TileSystem.getTileSize().toDouble())
            m.minZoomLevel = min
            if (m.zoomLevelDouble < min) m.controller.setZoom(min)
        }
    }
}

/**
 * Plus petit zoom (au moins 12) auquel une vue de [largeur] x [hauteur] px tient entièrement dans [EMPRISE], pour des
 * tuiles de [tailleTuile] px : la largeur et la hauteur de l'emprise, en projection de Mercator, doivent couvrir la vue.
 */
internal fun zoomMinimalCouvrant(largeur: Int, hauteur: Int, tailleTuile: Double): Double {
    if (largeur <= 0 || hauteur <= 0) return 12.0
    fun y(lat: Double) = (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2
    val fx = (EMPRISE.lonEast - EMPRISE.lonWest) / 360
    val fy = y(EMPRISE.latSouth) - y(EMPRISE.latNorth)
    return maxOf(12.0, log2(largeur / (fx * tailleTuile)), log2(hauteur / (fy * tailleTuile)))
}

/** Pastille ronde de couleur, bordée de blanc, pour une épingle (ou la position, avec un halo). */
private fun pastille(context: Context, couleur: Color, rayonDp: Int, halo: Boolean = false): GradientDrawable {
    val d = context.resources.displayMetrics.density
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(couleur.toArgb())
        setStroke(((if (halo) 4 else 2) * d).toInt(), if (halo) Color(0x551A73E8).toArgb() else android.graphics.Color.WHITE)
        setSize((2 * rayonDp * d).toInt(), (2 * rayonDp * d).toInt())
    }
}
