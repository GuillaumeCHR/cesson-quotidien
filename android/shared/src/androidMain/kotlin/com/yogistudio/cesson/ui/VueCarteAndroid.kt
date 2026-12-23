package com.yogistudio.cesson.ui

import android.content.Context
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yogistudio.cesson.InfosApp
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.pratique.Balade
import com.yogistudio.cesson.pratique.Piste
import com.yogistudio.cesson.pratique.TypePiste
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File

@Composable
actual fun VueCarte(
    epingles: List<Epingle>,
    pistes: List<Piste>,
    balade: Balade?,
    position: Coord?,
    centrage: DemandeCentrage?,
    infos: InfosApp,
    onChoisir: (Epingle) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val carte = remember { creerCarte(context, infos) }
    // Les pistes, une seule fois par jeu de données : plus de 200 tracés, inutile de les recréer à chaque image.
    val traces = remember(pistes) { pistes.map { traceDePiste(carte, it) } }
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
    LaunchedEffect(centrage) {
        val c = centrage?.coord ?: return@LaunchedEffect
        carte.controller.animateTo(GeoPoint(c.lat, c.lon), 17.0, 600L)
    }

    AndroidView(factory = { carte }, modifier = modifier, update = { m ->
        m.overlays.removeAll { it is Marker || it is Polyline }
        m.overlays.addAll(traces) // sous les épingles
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
                setOnMarkerClickListener { _, _ -> onChoisir(e); true }
            })
        }
        position?.let { p ->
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
}

/** Carte osmdroid réglée pour Cesson : tuiles du Pi, emprise et zooms bornés, attribution OpenStreetMap. */
private fun creerCarte(context: Context, infos: InfosApp): MapView {
    Configuration.getInstance().apply {
        userAgentValue = "CessonApp/${infos.version}"
        osmdroidBasePath = File(context.cacheDir, "osmdroid")
        osmdroidTileCache = File(context.cacheDir, "osmdroid/tuiles")
    }
    val source = XYTileSource("CessonPi", 12, 18, 256, ".png", arrayOf("${infos.donneesUrl}tuiles/"),
        "© les contributeurs d'OpenStreetMap")
    return MapView(context).apply {
        setTileSource(source)
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        // Tuiles du Pi : zooms 12 à 18. Au-delà de 18, osmdroid agrandit les tuiles du 18 : rien de plus à télécharger.
        minZoomLevel = 12.0
        maxZoomLevel = 20.0
        setScrollableAreaLimitDouble(BoundingBox(EMPRISE.nord, EMPRISE.est, EMPRISE.sud, EMPRISE.ouest))
        isVerticalMapRepetitionEnabled = false
        isHorizontalMapRepetitionEnabled = false
        controller.setZoom(14.0)
        controller.setCenter(GeoPoint(MAIRIE.lat, MAIRIE.lon))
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
