package com.yogistudio.cesson.ui

import com.yogistudio.cesson.core.temps.*
import kotlin.time.Instant
import kotlin.math.tan
import kotlin.math.log2
import kotlin.math.asinh
import kotlin.math.PI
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.InfosApp
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.texte.encoderFormulaire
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

/** Rectangle de latitudes et longitudes (en degrés), bords compris. */
class Emprise(val nord: Double, val est: Double, val sud: Double, val ouest: Double) {
    fun contient(lat: Double, lon: Double): Boolean = lat in sud..nord && lon in ouest..est
}

/** Emprise des tuiles servies par le Pi (backend/deploy/raspberry/tuiles.py) : la commune avec une large marge. */
internal val EMPRISE = Emprise(48.30, -1.50, 48.05, -1.68)
internal val COMMUNE = Emprise(48.16041, -1.550313, 48.0866, -1.636682)
internal val MAIRIE = Coord(48.1213, -1.6027)

fun dansCesson(c: Coord): Boolean = COMMUNE.contient(c.lat, c.lon)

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

internal val TypePiste.couleur: Color get() = when (this) {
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
fun EcranCarte(app: ServicesCesson, baladeId: String? = null) {
    val uri = LocalUriHandler.current
    val maintenant = rememberMaintenant()
    val equipements by remember(app) { app.depot.equipements() }.collectAsStateWithLifecycle()
    val defibs by remember(app) { app.depot.defibrillateurs() }.collectAsStateWithLifecycle()
    val bornes by remember(app) { app.depot.bornes() }.collectAsStateWithLifecycle()
    val carburants by remember(app) { app.depot.carburants() }.collectAsStateWithLifecycle()
    val accessibilite by remember(app) { app.depot.accessibilite() }.collectAsStateWithLifecycle()
    val velo by remember(app) { app.depot.velo() }.collectAsStateWithLifecycle()
    var parcs by remember { mutableStateOf<List<ParcRelais>>(emptyList()) }
    LaunchedEffect(Unit) { parcs = try { app.star.parcsRelais() } catch (_: ErreurStar) { emptyList() } }
    val position by Position.actuelle.collectAsStateWithLifecycle()
    val demande = rememberDemandePosition()
    val balades by remember(app) { app.depot.balades() }.collectAsStateWithLifecycle()
    var baladeOuverte by rememberSaveable { mutableStateOf(baladeId != null) }
    val balade = (balades as? EtatModule.Disponible)?.fichier?.donnees?.balades
        ?.firstOrNull { baladeOuverte && it.id == baladeId && it.traces.isNotEmpty() }
    val auDepart = remember { (Categorie.entries - MASQUEES_AU_DEPART).map { it.name }.toSet() }
    var actives by rememberSaveable { mutableStateOf(if (baladeId == null) auDepart else emptySet()) }
    var choisie by remember { mutableStateOf<Epingle?>(null) }
    var horsCesson by remember { mutableStateOf(false) }
    var suivre by remember { mutableStateOf(false) }
    var centrage by remember { mutableStateOf<DemandeCentrage?>(null) }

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

    val pistes = (velo as? EtatModule.Disponible)?.fichier?.donnees?.pistes.orEmpty()
    val pistesVisibles = Categorie.PISTES.name in actives && pistes.isNotEmpty()

    // Position reçue après un appui sur « Me localiser » : dans Cesson, on y va ; dehors, on le dit et on reste.
    LaunchedEffect(position, suivre) {
        val p = position ?: return@LaunchedEffect
        if (!suivre) return@LaunchedEffect
        if (dansCesson(p)) centrage = DemandeCentrage(p) else horsCesson = true
        suivre = false
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        VueCarte(epingles, if (pistesVisibles) pistes else emptyList(), balade, position?.takeIf { dansCesson(it) }, centrage, app.infos,
            onChoisir = { choisie = it }, Modifier.fillMaxSize())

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
                                    uri.openUri("geo:${e.coord.lat},${e.coord.lon}?q=${e.coord.lat},${e.coord.lon}(${encoderFormulaire(e.nom)})")
                                } catch (_: Exception) { }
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

/** La carte de Cesson sur une balade, par-dessus la liste des balades. */
@Composable
fun CarteDeBalade(app: ServicesCesson, id: String, onFermer: () -> Unit) {
    DialoguePleinEcran("Carte de Cesson", onFermer) { EcranCarte(app, id) }
}

internal val COULEUR_BALADE = Color(0xFFC2185B)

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

/** Demande de recentrer la carte sur [coord] (zoom de rue) : chaque appui sur « Me localiser » en crée une nouvelle. */
class DemandeCentrage(val coord: Coord)

/**
 * Fond de carte de la plateforme (osmdroid sur Android, MapKit sur iOS), bornée à [EMPRISE] et centrée sur la
 * mairie : les [pistes] cyclables et le tracé de la [balade] ouverte (que la carte
 * cadre à son arrivée) sous les [epingles], la [position] (déjà limitée à la commune) en point bleu, un recentrage à chaque [centrage].
 */
@Composable
expect fun VueCarte(
    epingles: List<Epingle>,
    pistes: List<Piste>,
    balade: Balade?,
    position: Coord?,
    centrage: DemandeCentrage?,
    infos: InfosApp,
    onChoisir: (Epingle) -> Unit,
    modifier: Modifier = Modifier,
)

/**
 * Plus petit zoom (au moins 12) auquel une vue de [largeur] x [hauteur] px tient entièrement dans [EMPRISE], pour des
 * tuiles de [tailleTuile] px : la largeur et la hauteur de l'emprise, en projection de Mercator, doivent couvrir la vue.
 */
internal fun zoomMinimalCouvrant(largeur: Int, hauteur: Int, tailleTuile: Double): Double {
    if (largeur <= 0 || hauteur <= 0) return 12.0
    fun y(lat: Double) = (1 - asinh(tan(lat * (PI / 180))) / PI) / 2
    val fx = (EMPRISE.est - EMPRISE.ouest) / 360
    val fy = y(EMPRISE.sud) - y(EMPRISE.nord)
    return maxOf(12.0, log2(largeur / (fx * tailleTuile)), log2(hauteur / (fy * tailleTuile)))
}
