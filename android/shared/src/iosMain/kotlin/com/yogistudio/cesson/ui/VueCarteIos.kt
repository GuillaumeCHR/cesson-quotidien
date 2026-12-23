package com.yogistudio.cesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.yogistudio.cesson.InfosApp
import com.yogistudio.cesson.core.modele.Coord
import com.yogistudio.cesson.pratique.Balade
import com.yogistudio.cesson.pratique.Piste
import com.yogistudio.cesson.pratique.TypePiste
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGRectMake
import platform.CoreLocation.CLLocationCoordinate2D
import platform.CoreLocation.CLLocationCoordinate2DMake
import platform.MapKit.MKAnnotationProtocol
import platform.MapKit.MKAnnotationView
import platform.MapKit.MKCoordinateRegionMake
import platform.MapKit.MKCoordinateRegionMakeWithDistance
import platform.MapKit.MKCoordinateSpanMake
import platform.MapKit.MKMapCameraBoundary
import platform.MapKit.MKMapCameraZoomRange
import platform.MapKit.MKMapView
import platform.MapKit.MKMapViewDelegateProtocol
import platform.MapKit.MKMultiPolyline
import platform.MapKit.MKMultiPolylineRenderer
import platform.MapKit.MKOverlayLevelAboveLabels
import platform.MapKit.MKOverlayProtocol
import platform.MapKit.MKOverlayRenderer
import platform.MapKit.MKPointAnnotation
import platform.MapKit.MKPolyline
import platform.MapKit.MKTileOverlay
import platform.MapKit.MKTileOverlayRenderer
import platform.MapKit.addOverlay
import platform.MapKit.overlays
import platform.MapKit.removeOverlays
import platform.UIKit.UIColor
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIUserInterfaceStyle
import platform.darwin.NSObject

/**
 * Carte MapKit sur nos tuiles OpenStreetMap, à la place du plan d'Apple. Le point bleu est dessiné par l'app : la
 * position a déjà été limitée à la commune par l'écran.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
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
    val carte = remember { CarteMapKit(infos.donneesUrl) }
    SideEffect { carte.onChoisir = onChoisir }
    LaunchedEffect(epingles, position, balade) { carte.montrerReperes(epingles, position, balade) }
    LaunchedEffect(pistes, balade) { carte.montrerTraces(pistes, balade) }
    LaunchedEffect(balade) { balade?.let(carte::cadrer) }
    LaunchedEffect(centrage) { centrage?.let { carte.centrer(it.coord) } }

    Box(modifier) {
        UIKitView(
            factory = { carte.vue },
            modifier = Modifier.matchParentSize(),
            // La carte reçoit les gestes tout de suite : rien ne défile autour d'elle.
            properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative),
        )
        // Mention exigée par la licence d'OpenStreetMap ; les tuiles sont claires, même en mode sombre.
        Text("© les contributeurs d'OpenStreetMap", fontSize = 10.sp, color = Color(0xFF333333),
            modifier = Modifier.align(Alignment.BottomCenter).background(Color(0xB3FFFFFF)).padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

/** Repère sur la carte : une [epingle] de l'app, ou le départ d'une balade et la position ([epingle] nulle). */
@OptIn(ExperimentalForeignApi::class)
private class Repere(val epingle: Epingle?, coord: Coord, titre: String, val couleur: Color, val rayon: Double, val halo: Boolean = false) :
    MKPointAnnotation() {
    init {
        setCoordinate(coord.versCL())
        setTitle(titre)
    }
}

/** MKMapView qui attend de connaître sa taille pour cadrer : avant, le calcul du zoom serait faux. */
@OptIn(ExperimentalForeignApi::class)
private class VueMapKit : MKMapView(CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private var enAttente: (() -> Unit)? = null

    private fun mesuree() = bounds.useContents { size.width > 0 && size.height > 0 }

    fun desQueMesuree(action: () -> Unit) {
        if (mesuree()) action() else enAttente = action
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        if (mesuree()) enAttente?.let { enAttente = null; it() }
    }
}

@OptIn(ExperimentalForeignApi::class)
private class CarteMapKit(donneesUrl: String) {
    var onChoisir: (Epingle) -> Unit = {}
    val vue = VueMapKit()

    /** Style de chaque tracé, retrouvé au moment du dessin. */
    private class Trace(val lignes: MKMultiPolyline, val couleur: Color, val largeur: Double, val pointille: Boolean = false)
    private var traces = emptyList<Trace>()
    private var reperes = emptyList<Repere>()

    // MapKit ne garde pas son délégué en mémoire : c'est cette classe qui le retient.
    private val delegue = object : NSObject(), MKMapViewDelegateProtocol {
        override fun mapView(mapView: MKMapView, rendererForOverlay: MKOverlayProtocol): MKOverlayRenderer {
            if (rendererForOverlay is MKTileOverlay) return MKTileOverlayRenderer(tileOverlay = rendererForOverlay)
            val t = traces.firstOrNull { it.lignes == rendererForOverlay } ?: return MKOverlayRenderer(overlay = rendererForOverlay)
            return MKMultiPolylineRenderer(multiPolyline = t.lignes).apply {
                strokeColor = t.couleur.versUIColor()
                lineWidth = t.largeur
                lineJoin = CGLineJoin.kCGLineJoinRound
                if (t.pointille) {
                    lineCap = CGLineCap.kCGLineCapButt
                    lineDashPattern = listOf(7, 4)
                } else lineCap = CGLineCap.kCGLineCapRound
            }
        }

        override fun mapView(mapView: MKMapView, viewForAnnotation: MKAnnotationProtocol): MKAnnotationView? {
            val r = viewForAnnotation as? Repere ?: return null
            val v = mapView.dequeueReusableAnnotationViewWithIdentifier(ID_REPERE) ?: MKAnnotationView(annotation = r, reuseIdentifier = ID_REPERE)
            return v.apply {
                annotation = r
                canShowCallout = false
                enabled = r.epingle != null
                zPriority = if (r.halo) 1000f else 500f // « vous êtes ici » passe devant les épingles
                setFrame(CGRectMake(0.0, 0.0, 2 * r.rayon, 2 * r.rayon))
                backgroundColor = r.couleur.versUIColor()
                layer.cornerRadius = r.rayon
                layer.borderWidth = if (r.halo) 4.0 else 2.0
                layer.borderColor = (if (r.halo) Color(0x551A73E8) else Color.White).versUIColor().CGColor
            }
        }

        override fun mapView(mapView: MKMapView, didSelectAnnotationView: MKAnnotationView) {
            val r = didSelectAnnotationView.annotation as? Repere
            // Désélectionnée aussitôt : toucher deux fois la même épingle doit rouvrir sa fiche.
            mapView.deselectAnnotation(didSelectAnnotationView.annotation, animated = false)
            r?.epingle?.let(onChoisir)
        }
    }

    init {
        vue.delegate = delegue
        vue.rotateEnabled = false
        vue.pitchEnabled = false
        vue.showsCompass = false
        vue.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleLight
        vue.addOverlay(MKTileOverlay(uRLTemplate = "${donneesUrl}tuiles/{z}/{x}/{y}.png").apply {
            setCanReplaceMapContent(true)
            minimumZ = 12
            maximumZ = 18
        }, level = MKOverlayLevelAboveLabels)
        // Le centre reste dans la commune et le zoom entre la rue et la commune entière : la vue ne sort guère des
        // tuiles servies par le Pi (EMPRISE, zooms 12 à 18).
        limiter(COMMUNE, altitudeMax = 28_000.0)
        vue.desQueMesuree { aller(MAIRIE, 5_000.0, anime = false) }
    }

    /** Le centre de la carte reste dans [zone], vue d'au plus [altitudeMax] mètres. */
    private fun limiter(zone: Emprise, altitudeMax: Double) {
        vue.setCameraBoundary(MKMapCameraBoundary(coordinateRegion = MKCoordinateRegionMake(
            CLLocationCoordinate2DMake((zone.nord + zone.sud) / 2, (zone.est + zone.ouest) / 2),
            MKCoordinateSpanMake(zone.nord - zone.sud, zone.est - zone.ouest))), animated = false)
        vue.setCameraZoomRange(MKMapCameraZoomRange(minCenterCoordinateDistance = 600.0, maxCenterCoordinateDistance = altitudeMax), animated = false)
    }

    fun centrer(c: Coord) = vue.desQueMesuree { aller(c, 600.0, anime = true) }

    private fun aller(c: Coord, metres: Double, anime: Boolean) =
        vue.setRegion(MKCoordinateRegionMakeWithDistance(c.versCL(), metres, metres), animated = anime)

    /** Cadre la carte sur le tracé entier : de la place en haut pour les filtres, davantage en bas pour la fiche. */
    fun cadrer(b: Balade) = vue.desQueMesuree {
        // Les grandes boucles à vélo sortent de la commune : il faut plus de recul pour les voir entières.
        limiter(EMPRISE, altitudeMax = 50_000.0)
        if (b.traces.isNotEmpty()) vue.setVisibleMapRect(lignes(b.traces).boundingMapRect, UIEdgeInsetsMake(80.0, 20.0, 220.0, 20.0), animated = false)
    }

    fun montrerReperes(epingles: List<Epingle>, position: Coord?, balade: Balade?) {
        vue.removeAnnotations(reperes)
        reperes = buildList {
            balade?.depart?.coord?.let { add(Repere(null, it, "Départ : ${balade.depart.nom}", Color(0xFF2E7D5B), 9.0)) }
            epingles.forEach { add(Repere(it, it.coord, it.nom, it.categorie.couleur, 13.0)) }
            position?.let { add(Repere(null, it, "Vous êtes ici", Color(0xFF1A73E8), 9.0, halo = true)) }
        }
        vue.addAnnotations(reperes)
    }

    /** Pistes regroupées par type (plus de 200 tracés, trois dessins), puis la balade : trait épais sur liseré blanc. */
    fun montrerTraces(pistes: List<Piste>, balade: Balade?) {
        vue.removeOverlays(traces.map { it.lignes })
        traces = buildList {
            pistes.groupBy { it.type }.forEach { (type, p) ->
                add(Trace(lignes(p.map { it.trace }), type.couleur, 3.5, pointille = type == TypePiste.CHAUSSEE))
            }
            balade?.traces?.takeIf { it.isNotEmpty() }?.let {
                add(Trace(lignes(it), Color.White, 7.0))
                add(Trace(lignes(it), COULEUR_BALADE, 4.0))
            }
        }
        traces.forEach { vue.addOverlay(it.lignes, level = MKOverlayLevelAboveLabels) }
    }

    private fun lignes(morceaux: List<List<List<Double>>>) = MKMultiPolyline(polylines = morceaux.map(::ligne))

    private fun ligne(points: List<List<Double>>): MKPolyline = memScoped {
        val c = allocArray<CLLocationCoordinate2D>(points.size)
        points.forEachIndexed { i, (lat, lon) -> c[i].latitude = lat; c[i].longitude = lon }
        MKPolyline.polylineWithCoordinates(c, points.size.toULong())
    }

    private companion object {
        const val ID_REPERE = "repere"
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun Coord.versCL(): CValue<CLLocationCoordinate2D> = CLLocationCoordinate2DMake(lat, lon)

private fun Color.versUIColor() = UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())
