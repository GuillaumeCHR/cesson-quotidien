package com.yogistudio.cesson.ui

import kotlin.time.TimeSource
import com.yogistudio.cesson.core.temps.*
import kotlin.time.Duration
import kotlin.time.Instant
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import com.yogistudio.cesson.core.ui.rememberMaintenant
import com.yogistudio.cesson.core.ui.LocalCompact
import com.yogistudio.cesson.core.ui.formaterHeure
import androidx.compose.material3.Surface
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yogistudio.cesson.ServicesCesson
import com.yogistudio.cesson.core.preferences.ConfigAccueil
import com.yogistudio.cesson.core.preferences.PreferencesLocales
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.yogistudio.cesson.core.preferences.deplacer
import com.yogistudio.cesson.core.preferences.ordonnerTuiles
import kotlinx.coroutines.launch
import com.yogistudio.cesson.core.donnees.ResultatRafraichissement
import kotlinx.coroutines.delay

/**
 * Une carte d'un onglet. L'utilisateur ordonne et masque les cartes de chaque onglet ; le choix
 * reste sur le téléphone. Une carte ajoutée par une mise à jour apparaît à la fin de l'onglet,
 * sans effacer l'ordre choisi.
 */
data class Tuile(
    val id: String,
    val titre: String,
    val icone: ImageVector,
    val contenu: @Composable (ServicesCesson) -> Unit,
)

/** Un onglet personnalisable : identifiant des préférences, nom pour les libellés, cartes. */
data class OngletTuiles(
    val id: String,
    val nom: String,
    val tuiles: List<Tuile>,
    /** Cartes proposées mais masquées tant que l'utilisateur ne les a pas choisies (guide ou Personnaliser). */
    val masqueesParDefaut: Set<String> = emptySet(),
)

/**
 * Réglages d'un onglet, cartes masquées par défaut comprises. Une carte absente de l'ordre enregistré n'a jamais été vue
 * par l'utilisateur : elle suit le défaut. Dès qu'il règle l'onglet, l'ordre complet est enregistré et son choix prime.
 */
fun avecDefauts(onglet: OngletTuiles, config: ConfigAccueil): ConfigAccueil =
    config.copy(masquees = config.masquees + onglet.masqueesParDefaut.filter { it !in config.ordre })

fun PreferencesLocales.configDe(onglet: OngletTuiles): Flow<ConfigAccueil> = configOnglet(onglet.id).map { avecDefauts(onglet, it) }

fun cartesVisibles(onglet: OngletTuiles, config: ConfigAccueil): List<Tuile> =
    ordonnerTuiles(onglet.tuiles.map { it.id }, config.ordre)
        .filter { it !in config.masquees }
        .mapNotNull { id -> onglet.tuiles.firstOrNull { it.id == id } }

/**
 * Écran commun aux onglets : glisser vers le bas pour actualiser, cartes dans l'ordre choisi,
 * appui long pour masquer. [entete] et [pied] accueillent ce qui ne se personnalise pas (bandeau
 * crue en tête de l'accueil, liste « bientôt » en bas des onglets).
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EcranTuiles(
    app: ServicesCesson,
    onglet: OngletTuiles,
    onPersonnaliser: () -> Unit,
    entete: (@Composable () -> Unit)? = null,
    pied: (@Composable () -> Unit)? = null,
) {
    // Un écran de cartes gardé composé au-dessus et au-dessous de la vue : une carte qui revient en défilant est déjà
    // prête (pas de recomposition ni de changement de hauteur à son arrivée), le défilement reste fluide.
    val liste = rememberLazyListState(LazyLayoutCacheWindow(1f, 1f))
    val portee = rememberCoroutineScope()
    val config by remember(onglet.id) { app.preferences.configDe(onglet) }.collectAsState(initial = null)
    val enCours by app.depot.rafraichissementEnCours.collectAsStateWithLifecycle()
    val erreur by app.depot.derniereErreur.collectAsStateWithLifecycle()
    val messages = remember { SnackbarHostState() }
    val manifest by app.depot.manifest.collectAsStateWithLifecycle()
    // Réglage « Cartes » : compactes (par défaut) ou détaillées, pour tous les écrans.
    val detaillees by app.preferences.cartesDetaillees.collectAsStateWithLifecycle()
    val maintenant = rememberMaintenant()
    val cfg = config ?: return
    val visibles = cartesVisibles(onglet, cfg)
    val premiereTuile = remember { mutableIntStateOf(0) }
    val grille = rememberLazyStaggeredGridState()
    // Dernière hauteur de chaque carte, gardée quand elle sort de l'écran (voir hauteurStable).
    val hauteurs = remember(onglet.id) {
        HauteursCartes {
            Snapshot.withoutReadObservation {
                liste.layoutInfo.visibleItemsInfo.map { it.key } + grille.layoutInfo.visibleItemsInfo.map { it.key }
            }
        }
    }
    val hauteurRaccourcis = remember { mutableIntStateOf(0) }

    // Actualisation « tirer vers le bas » : elle ne lit souvent que le manifest et dure une fraction de seconde. On garde
    // l'indicateur au moins 0,7 s et on dit toujours ce qui s'est passé, sinon le geste semble ne rien faire.
    var tire by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = enCours || tire,
        onRefresh = {
            portee.launch {
                tire = true
                val debut = TimeSource.Monotonic.markNow()
                val r = app.depot.rafraichir()
                delay((700 - debut.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
                tire = false
                messages.currentSnackbarData?.dismiss()
                messages.showSnackbar(messageActualisation(r))
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        // Serveur figé : il répond peut-être, mais ne renouvelle plus ses données (Pi en panne, collectes arrêtées).
        val genere = manifest?.genereLe
        val avis: (@Composable () -> Unit)? = when {
            genere != null && serveurFige(genere, maintenant) && !enCours -> { { AvisServeurFige(genere, maintenant) } }
            erreur != null && !enCours -> { { AvisHorsConnexion() } }
            else -> null
        }
        val carte: @Composable (Int, Tuile) -> Unit = { index, tuile ->
            EntreeCarte(onglet.id, index, Modifier.hauteurStable(tuile.id, hauteurs, portee)) {
                TuileMasquable(
                    tuile = tuile,
                    app = app,
                    nomOnglet = onglet.nom,
                    onMasquer = {
                        val ordre = ordonnerTuiles(onglet.tuiles.map { it.id }, cfg.ordre)
                        portee.launch {
                            app.preferences.enregistrerOnglet(onglet.id, ConfigAccueil(ordre, cfg.masquees + tuile.id))
                            val r = messages.showSnackbar("Carte « ${tuile.titre} » masquée", actionLabel = "Annuler",
                                duration = SnackbarDuration.Long)
                            if (r == SnackbarResult.ActionPerformed) app.preferences.enregistrerOnglet(onglet.id, cfg)
                        }
                    },
                    onPersonnaliser = onPersonnaliser,
                )
            }
        }
        val vide: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("Toutes les cartes sont masquées.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onPersonnaliser) { Text("Personnaliser ${onglet.nom}") }
            }
        }
        CompositionLocalProvider(LocalMessages provides messages, LocalCompact provides !detaillees) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val colonnes = nombreColonnes(maxWidth, LocalDensity.current.fontScale)
        if (colonnes > 1) {
            GrilleTuiles(grille, colonnes, ecranBas(LocalWindowInfo.current.containerDpSize.height), visibles, listOfNotNull(entete, avis), carte, vide, pied)
        } else LazyColumn(
            state = liste,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Index des éléments de la liste, pour que les raccourcis sautent à la bonne carte.
            var rang = 0
            if (visibles.size >= 2) {
                stickyHeader("raccourcis") {
                    // La barre reste collée en haut : on arrête la carte juste dessous, sinon son titre passe sous les puces.
                    Raccourcis(visibles, Modifier.onSizeChanged { hauteurRaccourcis.intValue = it.height }) { i ->
                        portee.launch { liste.animateScrollToItem(premiereTuile.intValue + i, -hauteurRaccourcis.intValue) }
                    }
                }
                rang++
            } else {
                item("marge") { Spacer(Modifier.height(4.dp)) }
                rang++
            }
            if (entete != null) { item("entete") { entete() }; rang++ }
            if (avis != null) { item("avis") { avis() }; rang++ }
            premiereTuile.intValue = rang
            itemsIndexed(visibles, key = { _, t -> t.id }) { index, tuile -> carte(index, tuile) }
            if (visibles.isEmpty()) item("vide") { vide() }
            if (pied != null) item("pied") { pied() }
        }
        }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Les cartes sur plusieurs colonnes (tablette, pliable, téléphone couché), dans l'ordre choisi : chaque carte se place dans
 * la colonne la moins remplie. Sur un écran bas, les raccourcis défilent avec les cartes au lieu de rester en haut.
 */
@Composable
private fun GrilleTuiles(
    grille: LazyStaggeredGridState,
    colonnes: Int,
    bas: Boolean,
    visibles: List<Tuile>,
    tetes: List<@Composable () -> Unit>,
    carte: @Composable (Int, Tuile) -> Unit,
    vide: @Composable () -> Unit,
    pied: (@Composable () -> Unit)?,
) {
    val portee = rememberCoroutineScope()
    val puces = visibles.size >= 2
    val premiere = (if (puces && bas) 1 else 0) + tetes.size
    val raccourcis: @Composable () -> Unit = {
        Raccourcis(visibles) { i -> portee.launch { grille.animateScrollToItem(premiere + i) } }
    }
    Column(Modifier.fillMaxSize()) {
        if (puces && !bas) Box(Modifier.padding(horizontal = 16.dp)) { raccourcis() }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(colonnes),
            state = grille,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalItemSpacing = 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (puces && bas) item("raccourcis", span = StaggeredGridItemSpan.FullLine) { raccourcis() }
            tetes.forEachIndexed { i, tete -> item("tete$i", span = StaggeredGridItemSpan.FullLine) { tete() } }
            itemsIndexed(visibles, key = { _, t -> t.id }) { index, tuile -> carte(index, tuile) }
            if (visibles.isEmpty()) item("vide", span = StaggeredGridItemSpan.FullLine) { vide() }
            if (pied != null) item("pied", span = StaggeredGridItemSpan.FullLine) { pied() }
        }
    }
}

@Composable
private fun AvisServeurFige(genere: Instant, maintenant: Instant) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text("Les données de Cesson'App ne sont plus mises à jour depuis ${formaterHeure(genere, maintenant)}. " +
                "Les dernières reçues restent affichées, avec leur date.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AvisHorsConnexion() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text("Hors connexion : dernières données reçues affichées.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Raccourcis en haut de l'écran : une puce par carte affichée, qui y mène directement. La barre reste
 * en haut pendant le défilement.
 */
@Composable
private fun Raccourcis(tuiles: List<Tuile>, modifier: Modifier = Modifier, onChoisir: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = modifier.fillMaxWidth()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier.semantics { contentDescription = "Aller à une carte" },
        ) {
            itemsIndexed(tuiles, key = { _, t -> t.id }) { i, t ->
                AssistChip(
                    onClick = { onChoisir(i) },
                    label = { Text(t.titre) },
                    leadingIcon = { Icon(t.icone, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
        }
    }
}

/** Le manifest est régénéré toutes les 2 à 3 min : au-delà de 45 min, le serveur ne publie plus. */
val SERVEUR_FIGE_APRES: Duration = Duration.ofMinutes(45)

fun serveurFige(genereLe: Instant, maintenant: Instant): Boolean =
    Duration.between(genereLe, maintenant) > SERVEUR_FIGE_APRES

/** Barre de messages de l'écran courant, pour qu'une carte confirme une action (« Alerte armée… »). */
val LocalMessages = staticCompositionLocalOf<SnackbarHostState?> { null }

/** Onglets dont les cartes ont déjà fait leur entrée depuis le lancement de l'app. */
private val entreesJouees = mutableSetOf<String>()

/**
 * Hauteurs des cartes d'un écran, gardées quand elles sortent de l'écran (voir [hauteurStable]). [visiblesAvant] donne
 * les clés des éléments affichés à l'image précédente, lues sans abonnement ; [relache] fait remesurer les cartes à la
 * fin d'un maintien.
 */
private class HauteursCartes(val visiblesAvant: () -> List<Any>) {
    val tailles = HashMap<String, Int>()
    val maintenues = HashMap<String, Long>()
    val relache = mutableIntStateOf(0)
}

/**
 * Une carte qui revient à l'écran garde d'abord sa dernière hauteur connue, le temps que ses données, préférences,
 * position ou images arrivent ([MAINTIEN_HAUTEUR_MS]). Sinon, revenue par le haut de la liste, elle s'afficherait
 * plus courte puis grandirait : la liste garde le haut de la carte en place, tout le reste descend d'autant, et l'on
 * remonte sans fin (Pratique le 13/12, Aujourd'hui au-dessus de la Circulation le 21/12).
 *
 * Le retour se repère à la liste elle-même : la carte n'était pas affichée à l'image précédente. Ni la composition (la
 * liste la réutilise parfois sans remettre son état à zéro), ni le temps depuis la dernière mesure (une carte immobile
 * n'est pas remesurée : elle restait maintenue sans fin, d'où de grands vides). Seul le raccourcissement est retenu :
 * une carte qui grandit le fait tout de suite.
 */
private fun Modifier.hauteurStable(cle: String, h: HauteursCartes, portee: CoroutineScope): Modifier = layout { mesurable, contraintes ->
    h.relache.intValue // relu : la fin d'un maintien remesure la carte
    val p = mesurable.measure(contraintes)
    val maintenant = HORLOGE.elapsedNow().inWholeMilliseconds
    val gardee = h.tailles[cle]
    if (gardee != null && cle !in h.visiblesAvant() && h.maintenues[cle]?.let { maintenant - it < MAINTIEN_HAUTEUR_MS } != true) {
        h.maintenues[cle] = maintenant
        portee.launch { delay(MAINTIEN_HAUTEUR_MS); h.relache.intValue++ }
    }
    val maintenue = h.maintenues[cle]?.let { maintenant - it < MAINTIEN_HAUTEUR_MS } == true
    val hauteur = if (maintenue && gardee != null && p.height < gardee) gardee.coerceIn(contraintes.minHeight, contraintes.maxHeight)
    else p.height.also { h.tailles[cle] = it }
    layout(p.width, hauteur) { p.place(0, 0) }
}

/** Horloge qui ne recule jamais, comptée depuis le lancement. */
private val HORLOGE = TimeSource.Monotonic.markNow()

private const val MAINTIEN_HAUTEUR_MS = 800L

/**
 * Entrée des cartes au premier affichage d'un onglet : elles montent et apparaissent l'une après l'autre.
 * Une seule fois par lancement : changer d'onglet ou revenir en arrière ne rejoue rien.
 */
@Composable
private fun EntreeCarte(onglet: String, index: Int, modifier: Modifier = Modifier, contenu: @Composable () -> Unit) {
    val etat = remember { MutableTransitionState(onglet in entreesJouees).apply { targetState = true } }
    LaunchedEffect(Unit) { entreesJouees += onglet }
    AnimatedVisibility(
        visibleState = etat,
        modifier = modifier,
        enter = fadeIn(tween(320, delayMillis = 60 * index.coerceAtMost(6))) +
            slideInVertically(tween(380, delayMillis = 60 * index.coerceAtMost(6), easing = FastOutSlowInEasing)) { it / 5 },
    ) { contenu() }
}

/**
 * Appui long sur une carte : « Masquer cette carte » / « Personnaliser… ». Les mêmes actions sont
 * proposées à TalkBack (menu des actions), l'appui long n'y étant pas découvrable.
 */
@Composable
private fun TuileMasquable(
    tuile: Tuile,
    app: ServicesCesson,
    nomOnglet: String,
    onMasquer: () -> Unit,
    onPersonnaliser: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptique = LocalHapticFeedback.current
    Box(
        Modifier
            .pointerInput(tuile.id) {
                detectTapGestures(onLongPress = {
                    haptique.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu = true
                })
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Masquer cette carte") { onMasquer(); true },
                    CustomAccessibilityAction("Personnaliser $nomOnglet") { onPersonnaliser(); true },
                )
            },
    ) {
        tuile.contenu(app)
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Masquer cette carte") },
                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, contentDescription = null) },
                onClick = { menu = false; onMasquer() },
            )
            DropdownMenuItem(
                text = { Text("Personnaliser $nomOnglet") },
                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                onClick = { menu = false; onPersonnaliser() },
            )
        }
    }
}

/**
 * Personnaliser un onglet : monter, descendre, afficher ou masquer chaque carte. Des boutons
 * plutôt qu'un glisser-déposer : ils fonctionnent tels quels avec TalkBack et au clavier.
 */
@Composable
fun EcranPersonnaliser(app: ServicesCesson, onglet: OngletTuiles) {
    val portee = rememberCoroutineScope()
    val config by remember(onglet.id) { app.preferences.configDe(onglet) }.collectAsState(initial = null)
    val cfg = config ?: return
    val ordre = ordonnerTuiles(onglet.tuiles.map { it.id }, cfg.ordre)

    fun enregistrer(c: ConfigAccueil) = portee.launch { app.preferences.enregistrerOnglet(onglet.id, c) }

    LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Text(
                "Choisissez les cartes affichées dans ${onglet.nom} et leur ordre. Ce réglage reste sur votre téléphone.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(ordre, key = { it }) { id ->
            val tuile = onglet.tuiles.first { it.id == id }
            val visible = id !in cfg.masquees
            val index = ordre.indexOf(id)
            ListItem(
                headlineContent = { Text(tuile.titre) },
                supportingContent = { Text(if (visible) "Affichée" else "Masquée") },
                leadingContent = { Icon(tuile.icone, contentDescription = null) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = index > 0, onClick = { enregistrer(cfg.copy(ordre = deplacer(ordre, id, -1))) }) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Monter ${tuile.titre}")
                        }
                        IconButton(enabled = index < ordre.lastIndex,
                            onClick = { enregistrer(cfg.copy(ordre = deplacer(ordre, id, +1))) }) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Descendre ${tuile.titre}")
                        }
                        Switch(
                            checked = visible,
                            onCheckedChange = { afficher ->
                                val m = if (afficher) cfg.masquees - id else cfg.masquees + id
                                enregistrer(ConfigAccueil(ordre, m))
                            },
                            modifier = Modifier.semantics {
                                stateDescription = if (visible) "${tuile.titre} affichée" else "${tuile.titre} masquée"
                            },
                        )
                    }
                },
            )
        }
        item {
            TextButton(onClick = { enregistrer(ConfigAccueil(emptyList(), emptySet())) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Rétablir l'ordre par défaut")
            }
        }
    }
}

/** Ce que l'utilisateur lit après avoir tiré vers le bas. */
internal fun messageActualisation(r: ResultatRafraichissement): String = when (r) {
    is ResultatRafraichissement.Echec -> "Actualisation impossible : ${r.cause}"
    is ResultatRafraichissement.Reussi -> when (val n = r.modulesTelecharges.size) {
        0 -> "Tout est déjà à jour."
        1 -> "1 donnée mise à jour."
        else -> "$n données mises à jour."
    }
}
