package com.yogistudio.cesson.core.donnees

import com.yogistudio.cesson.core.modele.Etat
import com.yogistudio.cesson.core.modele.FichierModule
import com.yogistudio.cesson.core.modele.JsonCesson
import com.yogistudio.cesson.core.modele.Manifest
import com.yogistudio.cesson.core.texte.Verrou
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import io.ktor.client.HttpClient
import kotlinx.io.IOException
import kotlin.time.Clock

/**
 * Lit le manifest, ne télécharge que les modules dont la version a changé et garde la dernière
 * version de chaque module sur le disque : l'app reste utilisable sans réseau, y compris
 * pendant une crue.
 *
 * Une donnée périmée n'est jamais masquée : elle reste affichée, signalée comme telle.
 */
class DepotModules(
    private val base: String,
    private val dossier: Dossier,
    private val client: HttpClient,
) {
    private val verrou = Mutex()

    private val _manifest = MutableStateFlow<Manifest?>(null)
    val manifest: StateFlow<Manifest?> = _manifest.asStateFlow()

    /** Contenu JSON brut de chaque module en cache, et la version correspondante. */
    private val bruts = MutableStateFlow<Map<String, String>>(emptyMap())
    private var versions: Map<String, String> = emptyMap()

    private val _rafraichissementEnCours = MutableStateFlow(false)
    val rafraichissementEnCours: StateFlow<Boolean> = _rafraichissementEnCours.asStateFlow()

    private val _derniereErreur = MutableStateFlow<String?>(null)
    val derniereErreur: StateFlow<String?> = _derniereErreur.asStateFlow()

    private var charge = false

    /** Charge le cache disque. Appelée une fois au démarrage, avant tout rafraîchissement. */
    suspend fun chargerCache() = verrou.withLock { chargerCacheSansVerrou() }

    private suspend fun chargerCacheSansVerrou() = withContext(DispatcherES) {
        if (charge) return@withContext
        charge = true
        dossier.creer()
        _manifest.value = dossier.lire(FICHIER_MANIFEST)?.let { decoder(it, Manifest.serializer()) }
        versions = dossier.lire(FICHIER_VERSIONS)?.let { decoder(it, serialiseurVersions) } ?: emptyMap()
        bruts.value = versions.keys.mapNotNull { m -> dossier.lire("$m.json")?.let { m to it } }.toMap()
    }

    suspend fun rafraichir(): ResultatRafraichissement = verrou.withLock {
        chargerCacheSansVerrou()
        _rafraichissementEnCours.value = true
        try {
            withContext(DispatcherES) { rafraichirSansVerrou() }
        } finally {
            _rafraichissementEnCours.value = false
        }
    }

    private suspend fun rafraichirSansVerrou(): ResultatRafraichissement {
        val texteManifest = try {
            telecharger(FICHIER_MANIFEST, frais = true)
        } catch (e: IOException) {
            return echec("Pas de connexion aux données (${e.message ?: e::class.simpleName})")
        }
        val manifest = decoder(texteManifest, Manifest.serializer())
            ?: return echec("Manifest illisible")

        val telecharges = mutableListOf<String>()
        val nouvellesVersions = versions.toMutableMap()
        val nouveauxBruts = bruts.value.toMutableMap()
        var erreurModule: String? = null
        for ((module, entree) in manifest.modules) {
            if (versions[module] == entree.version && module in nouveauxBruts) continue
            try {
                // La version dans l'adresse : un ancien fichier gardé par le cache HTTP ne peut pas passer pour le nouveau.
                val texte = telecharger(entree.fichier, entree.version)
                // On n'écrase jamais une version valide par un fichier inexploitable.
                if (decoder(texte, enveloppeMinimale) == null) {
                    erreurModule = "$module : fichier illisible"
                    continue
                }
                dossier.ecrire("$module.json", texte)
                nouveauxBruts[module] = texte
                nouvellesVersions[module] = entree.version
                telecharges += module
            } catch (e: IOException) {
                erreurModule = "$module : ${e.message}"
            }
        }
        versions = nouvellesVersions
        dossier.ecrire(FICHIER_VERSIONS, JsonCesson.encodeToString(serialiseurVersions, nouvellesVersions))
        dossier.ecrire(FICHIER_MANIFEST, texteManifest)
        bruts.value = nouveauxBruts
        _manifest.value = manifest
        _derniereErreur.value = erreurModule
        return ResultatRafraichissement.Reussi(telecharges)
    }

    /**
     * Suit un module. La fraîcheur vient du manifest quand il décrit la version en cache (le
     * backend y note chaque collecte, même sans changement de données), sinon du bloc Meta.
     */
    fun <T> suivre(module: String, serialiseurDonnees: KSerializer<T>): StateFlow<EtatModule<T>> {
        // Un seul flux par module, qui connaît sa valeur dès qu'on le lit : une carte qui revient à l'écran en
        // défilant s'affiche d'emblée avec ses données, au lieu d'une image « absente » plus courte qui la ferait
        // grandir et sauter la liste (défilement sans fin vers le haut). Le JSON n'est plus décodé à chaque retour.
        val serialiseur = FichierModule.serializer(serialiseurDonnees)
        @Suppress("UNCHECKED_CAST")
        return verrouFlux.avec {
            flux.getOrPut("$module|${serialiseurDonnees.descriptor.serialName}") {
                combine(bruts, _manifest) { b, manifest -> etat(module, serialiseur, b, manifest) }
                    .stateIn(portee, SharingStarted.WhileSubscribed(5_000), etat(module, serialiseur, bruts.value, _manifest.value))
            }
        } as StateFlow<EtatModule<T>>
    }

    private val verrouFlux = Verrou()
    private val flux = HashMap<String, StateFlow<EtatModule<*>>>()
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun <T> etat(module: String, serialiseur: KSerializer<FichierModule<T>>, b: Map<String, String>, manifest: Manifest?): EtatModule<T> {
        val texte = b[module] ?: return EtatModule.Absent
        val fichier = decoder(texte, serialiseur) ?: return EtatModule.Absent
        val entree = manifest?.modules?.get(module)?.takeIf { it.version == versions[module] }
        val meta = fichier.meta
        return EtatModule.Disponible(
            fichier,
            Fraicheur(
                source = meta.source,
                licence = meta.licence,
                recupereLe = entree?.recupereLe ?: meta.recupereLe,
                valideJusquA = entree?.valideJusquA ?: meta.valideJusquA,
                etat = entree?.etat ?: meta.etat,
            ),
        )
    }

    /**
     * Image publiée avec les données (affiche d'un film : « affiches/103.jpg »), gardée sur le disque : une affiche
     * ne change pas, elle n'est téléchargée qu'une fois. Null sans réseau ni copie locale. Les images qu'on n'a pas
     * affichées depuis 90 jours sont effacées.
     */
    suspend fun image(chemin: String): ByteArray? = withContext(DispatcherES) {
        // Affiches et vignettes (affiches/103.jpg), logos des associations (logos-associations/w4F7keZx5-20261105T….png),
        // photos des food trucks (food-trucks/mon-camion-1a2b3c4d.jpg).
        if (!Regex("[a-z0-9_]+/[0-9]+\\.jpg|logos-associations/[A-Za-z0-9_-]+\\.png|food-trucks/[a-z0-9-]+\\.jpg").matches(chemin)) return@withContext null
        val nom = chemin.replace('/', '_')
        dossier.lireImage(nom)?.let { return@withContext it }
        val octets = try {
            val url = resoudreUrl(base, chemin) ?: return@withContext null
            client.lireOctets(url)
        } catch (_: IOException) {
            return@withContext null
        }
        dossier.purgerImages(Clock.System.now().toEpochMilliseconds() - 90L * 24 * 3600 * 1000)
        dossier.ecrireImage(nom, octets)
        octets
    }

    private fun echec(cause: String): ResultatRafraichissement {
        _derniereErreur.value = cause
        return ResultatRafraichissement.Echec(cause)
    }

    private suspend fun telecharger(chemin: String, version: String? = null, frais: Boolean = false): String {
        val url = resoudreUrl(base, chemin)?.let { u -> version?.let { avecParametre(u, "v", it) } ?: u }
            ?: throw IOException("adresse invalide : $chemin")
        return try {
            client.lireTexte(url) { if (frais) sansCache() }
        } catch (e: ErreurHttp) {
            throw ErreurHttp(e.code, "HTTP ${e.code} sur $chemin")
        }
    }

    private fun <T> decoder(texte: String, serialiseur: KSerializer<T>): T? =
        try {
            JsonCesson.decodeFromString(serialiseur, texte)
        } catch (_: IllegalArgumentException) { // SerializationException en hérite
            null
        }

    private companion object {
        const val FICHIER_MANIFEST = "manifest.json"
        const val FICHIER_VERSIONS = "versions.json"
        val serialiseurVersions = MapSerializer(String.serializer(), String.serializer())
        val enveloppeMinimale = FichierModule.serializer(kotlinx.serialization.json.JsonElement.serializer())
    }
}
