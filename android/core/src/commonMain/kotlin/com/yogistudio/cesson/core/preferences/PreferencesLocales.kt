package com.yogistudio.cesson.core.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import com.yogistudio.cesson.core.donnees.DispatcherES
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Préférences qui restent sur le téléphone : aucune n'est envoyée nulle part.
 * Cartes de chaque onglet (ordre et cartes masquées), guide de démarrage, carburant, arrêt et équipements suivis,
 * rappel de collecte.
 */
data class CoordonneesSignalement(val prenom: String, val nom: String, val courriel: String, val telephone: String)

data class ConfigAccueil(val ordre: List<String>, val masquees: Set<String>)

const val ACCUEIL = "accueil"
const val AFFICHAGE_TELEPHONE = "telephone"
const val AFFICHAGE_CLAIR = "clair"
const val AFFICHAGE_SOMBRE = "sombre"

/** Météo du matin à 7 h, et les heures proposées (en minutes après minuit). */
const val HEURE_METEO_MATIN_DEFAUT = 7 * 60
val HEURES_METEO_MATIN: List<Int> = listOf(6 * 60, 6 * 60 + 30, 7 * 60, 7 * 60 + 30, 8 * 60)

/**
 * [preferencesCesson] est le magasin de la plateforme : sur Android, le fichier « preferences » de toujours
 * (voir PreferencesLocalesAndroid.kt), pour que les réglages de chacun survivent à la mise à jour.
 */
class PreferencesLocales(private val preferencesCesson: DataStore<Preferences>) {
    /**
     * Toutes les préférences, lues une fois au lancement puis tenues à jour ; null avant la première lecture du disque.
     * Chaque préférence en tire sa valeur sans attendre : une carte qui revient à l'écran s'affiche d'emblée avec
     * l'arrêt, la gare ou les équipements choisis, au lieu d'une image « par défaut » d'une autre hauteur qui ferait
     * sauter la liste. Une erreur de lecture vaut préférences par défaut, comme un premier lancement.
     */
    private val instantane: StateFlow<Preferences?> = preferencesCesson.data
        .catch { emit(emptyPreferences()) }
        .stateIn(CoroutineScope(SupervisorJob() + DispatcherES), SharingStarted.Eagerly, null)

    private fun <T> preference(lire: (Preferences) -> T): StateFlow<T> = Preference(instantane, lire)

    private val guideVu = booleanPreferencesKey("guide_demarrage_vu")
    private val cleAffichage = stringPreferencesKey("affichage")
    private val cleIntroDemarrage = booleanPreferencesKey("intro_demarrage")
    private val cleAlerteBus = stringPreferencesKey("alerte_bus")
    private val cleDelaiAlerte = intPreferencesKey("alerte_bus_delai")
    private val cleEquipementsMasques = stringSetPreferencesKey("equipements_masques")
    private val carburant = stringPreferencesKey("carburant_suivi")
    private val arret = stringPreferencesKey("arret_suivi")
    private val cleLignePreferee = stringPreferencesKey("ligne_preferee")
    private val cleDestination = stringPreferencesKey("arret_destination")
    private val cleGareDestination = stringPreferencesKey("gare_destination")
    private val rappelCollecte = booleanPreferencesKey("rappel_collecte")
    private val cleAccueilDetaille = booleanPreferencesKey("accueil_detaille")
    private val dernierRappel = stringPreferencesKey("rappel_collecte_dernier")
    private val cleMeteoMatin = booleanPreferencesKey("meteo_matin")
    private val cleHeureMeteoMatin = intPreferencesKey("meteo_matin_minutes")
    private val cleDerniereMeteoMatin = stringPreferencesKey("meteo_matin_dernier")
    private val cleAlertePollens = booleanPreferencesKey("alerte_pollens")
    private val cleSeuilPollens = intPreferencesKey("alerte_pollens_seuil")
    private val cleAlerteEpisodes = booleanPreferencesKey("alerte_episodes")
    private val cleAlertesAirEnvoyees = stringSetPreferencesKey("alertes_air_envoyees")
    private val cleAlerteVigilance = booleanPreferencesKey("alerte_vigilance")
    private val cleSeuilVigilance = stringPreferencesKey("alerte_vigilance_seuil")
    private val cleAlerteQualiteAir = booleanPreferencesKey("alerte_qualite_air")
    private val cleSeuilQualiteAir = intPreferencesKey("alerte_qualite_air_seuil")
    private val cleMaladiesVirales = stringSetPreferencesKey("alerte_maladies_virales")
    private val cleSeuilMaladiesVirales = stringPreferencesKey("alerte_maladies_virales_seuil")
    private val cleEtatMaladiesVirales = stringSetPreferencesKey("alerte_maladies_virales_etat")
    private val cleTrainsFavoris = stringPreferencesKey("trains_favoris")
    private val cleZonesPerturbationsTrains = stringSetPreferencesKey("perturbations_trains_zones")
    private val clePerturbationsTrainsEnvoyees = stringSetPreferencesKey("perturbations_trains_envoyees")
    private val cleAlertesTrainsEnvoyees = stringSetPreferencesKey("alertes_trains_envoyees")
    private val cleSpectaclesFavoris = stringSetPreferencesKey("spectacles_favoris")
    private val cleRappelsSpectaclesActifs = booleanPreferencesKey("rappels_spectacles_actifs")
    private val cleRappelsMatchsActifs = booleanPreferencesKey("rappels_matchs_actifs")
    private val cleRappelsFavorisActifs = booleanPreferencesKey("rappels_favoris_actifs")
    private val cleRappelsSpectaclesEnvoyes = stringSetPreferencesKey("rappels_spectacles_envoyes")
    private val cleDeplacements = stringSetPreferencesKey("deplacements")
    private val cleMotorisation = stringPreferencesKey("motorisation")
    private val cleTransparenceWidget = intPreferencesKey("widget_transparence")
    private val cleTeinteWidget = stringPreferencesKey("widget_teinte")
    private val cleSignalementPrenom = stringPreferencesKey("signalement_prenom")
    private val cleSignalementNom = stringPreferencesKey("signalement_nom")
    private val cleSignalementCourriel = stringPreferencesKey("signalement_courriel")
    private val cleSignalementTelephone = stringPreferencesKey("signalement_telephone")

    // L'accueil garde ses clés d'origine ; chaque onglet a les siennes (« onglet_bouger_ordre »…).
    private fun cleOrdre(onglet: String) = stringPreferencesKey(if (onglet == ACCUEIL) "accueil_ordre" else "onglet_${onglet}_ordre")
    private fun cleMasquees(onglet: String) =
        stringSetPreferencesKey(if (onglet == ACCUEIL) "accueil_masquees" else "onglet_${onglet}_masquees")

    /** Ordre et cartes masquées d'un onglet (« accueil », « bouger », « sortir », « pratique »). */
    fun configOnglet(onglet: String): Flow<ConfigAccueil> = preferencesCesson.data.map { p ->
        ConfigAccueil(
            ordre = p[cleOrdre(onglet)]?.split(',')?.filter { it.isNotBlank() } ?: emptyList(),
            masquees = p[cleMasquees(onglet)] ?: emptySet(),
        )
    }

    suspend fun enregistrerOnglet(onglet: String, config: ConfigAccueil) {
        preferencesCesson.edit {
            it[cleOrdre(onglet)] = config.ordre.joinToString(",")
            it[cleMasquees(onglet)] = config.masquees
        }
    }

    val configAccueil: Flow<ConfigAccueil> get() = configOnglet(ACCUEIL)

    suspend fun enregistrerAccueil(config: ConfigAccueil) = enregistrerOnglet(ACCUEIL, config)

    /** Thème : « telephone » (par défaut, suit le réglage d'Android), « clair » ou « sombre ». */
    val affichage: StateFlow<String> = preference { it[cleAffichage] ?: AFFICHAGE_TELEPHONE }

    suspend fun enregistrerAffichage(mode: String) {
        preferencesCesson.edit { it[cleAffichage] = mode }
    }

    /** Animation d'ouverture au lancement ; par défaut jouée. Désactivée, l'app s'ouvre directement sur l'accueil. */
    val introDemarrage: StateFlow<Boolean> = preference { it[cleIntroDemarrage] ?: true }

    suspend fun enregistrerIntroDemarrage(active: Boolean) {
        preferencesCesson.edit { it[cleIntroDemarrage] = active }
    }

    /** Widget : transparence du fond en %, de 0 (opaque, par défaut) à 100 (sans fond). */
    val transparenceWidget: StateFlow<Int> = preference { (it[cleTransparenceWidget] ?: 0).coerceIn(0, 100) }

    suspend fun enregistrerTransparenceWidget(pourcent: Int) {
        preferencesCesson.edit { it[cleTransparenceWidget] = pourcent.coerceIn(0, 100) }
    }

    /** Widget : « telephone » (par défaut, suit Android), « clair » (texte foncé) ou « sombre » (texte clair). */
    val teinteWidget: StateFlow<String> = preference { it[cleTeinteWidget] ?: AFFICHAGE_TELEPHONE }

    suspend fun enregistrerTeinteWidget(teinte: String) {
        preferencesCesson.edit { it[cleTeinteWidget] = teinte }
    }

    /** Cartes détaillées sur tous les écrans ; par défaut compactes (l'essentiel). Clé d'origine conservée. */
    val cartesDetaillees: StateFlow<Boolean> = preference { it[cleAccueilDetaille] ?: false }

    suspend fun enregistrerCartesDetaillees(detaille: Boolean) {
        preferencesCesson.edit { it[cleAccueilDetaille] = detaille }
    }

    /** Alerte de passage armée (JSON d'AlerteBus), null sans alerte. */
    val alerteBus: StateFlow<String?> = preference { it[cleAlerteBus] }

    suspend fun enregistrerAlerteBus(json: String?) {
        preferencesCesson.edit { if (json == null) it.remove(cleAlerteBus) else it[cleAlerteBus] = json }
    }

    /** Délai de prévenance des alertes de passage, en minutes (5 par défaut). */
    val delaiAlerteBus: StateFlow<Int> = preference { it[cleDelaiAlerte] ?: 5 }

    suspend fun enregistrerDelaiAlerteBus(minutes: Int) {
        preferencesCesson.edit { it[cleDelaiAlerte] = minutes }
    }

    /** Guide de démarrage : montré au premier lancement, puis accessible depuis le menu. */
    val guideDemarrageVu: StateFlow<Boolean> = preference { it[guideVu] ?: false }

    suspend fun marquerGuideVu() {
        preferencesCesson.edit { it[guideVu] = true }
    }

    /** Équipements retirés de la carte « Mes équipements » (identifiants « equipement:… »). */
    val equipementsMasques: StateFlow<Set<String>> = preference { it[cleEquipementsMasques] ?: emptySet() }

    suspend fun enregistrerEquipementsMasques(ids: Set<String>) {
        preferencesCesson.edit { it[cleEquipementsMasques] = ids }
    }

    /** Code du carburant affiché sur la carte Carburants (gazole, e10…), null tant qu'aucun n'est choisi. */
    val carburantSuivi: StateFlow<String?> = preference { it[carburant] }

    suspend fun enregistrerCarburant(code: String) {
        preferencesCesson.edit { it[carburant] = code }
    }

    /** Nom STAR de l'arrêt de la carte « Mon trajet réseau Star », null tant qu'aucun n'est choisi. */
    val arretSuivi: StateFlow<String?> = preference { it[arret] }

    suspend fun enregistrerArret(nom: String) {
        preferencesCesson.edit { it[arret] = nom }
    }

    /** Nom STAR de la destination de « Mon trajet réseau Star » (tout le réseau, départs du retour), null sans. */
    val destinationSuivie: StateFlow<String?> = preference { it[cleDestination] }

    suspend fun enregistrerDestination(nom: String?) {
        preferencesCesson.edit { if (nom == null) it.remove(cleDestination) else it[cleDestination] = nom }
    }

    /** Code UIC de la gare de destination de « Mon trajet en train » (départs du retour), null sans. */
    val gareDestination: StateFlow<String?> = preference { it[cleGareDestination] }

    suspend fun enregistrerGareDestination(uic: String?) {
        preferencesCesson.edit { if (uic == null) it.remove(cleGareDestination) else it[cleGareDestination] = uic }
    }

    /** Ligne affichée en premier sur la carte « Mon trajet réseau Star » (nom court : « C2 », « 64 »), null sans préférence. */
    val lignePreferee: StateFlow<String?> = preference { it[cleLignePreferee] }

    suspend fun enregistrerLignePreferee(ligne: String?) {
        preferencesCesson.edit { if (ligne == null) it.remove(cleLignePreferee) else it[cleLignePreferee] = ligne }
    }

    /** Rappel de collecte la veille au soir : désactivé tant que l'utilisateur ne l'a pas demandé. */
    val rappelCollecteActif: StateFlow<Boolean> = preference { it[rappelCollecte] ?: false }

    suspend fun activerRappelCollecte(actif: Boolean) {
        preferencesCesson.edit { it[rappelCollecte] = actif }
    }

    /** Date (AAAA-MM-JJ) du dernier rappel envoyé : jamais deux rappels le même soir. */
    val dernierRappelCollecte: StateFlow<String?> = preference { it[dernierRappel] }

    suspend fun noterRappelCollecte(jour: String) {
        preferencesCesson.edit { it[dernierRappel] = jour }
    }

    /** Météo du matin : désactivée tant que l'utilisateur ne l'a pas demandée. */
    val meteoMatinActive: StateFlow<Boolean> = preference { it[cleMeteoMatin] ?: false }

    suspend fun activerMeteoMatin(actif: Boolean) {
        preferencesCesson.edit { it[cleMeteoMatin] = actif }
    }

    /** Heure de la météo du matin, en minutes après minuit (7 h par défaut). */
    val heureMeteoMatin: StateFlow<Int> = preference { it[cleHeureMeteoMatin] ?: HEURE_METEO_MATIN_DEFAUT }

    suspend fun enregistrerHeureMeteoMatin(minutes: Int) {
        preferencesCesson.edit { it[cleHeureMeteoMatin] = minutes }
    }

    /** Date (AAAA-MM-JJ) de la dernière météo du matin envoyée : une seule par jour. */
    val derniereMeteoMatin: StateFlow<String?> = preference { it[cleDerniereMeteoMatin] }

    suspend fun noterMeteoMatin(jour: String) {
        preferencesCesson.edit { it[cleDerniereMeteoMatin] = jour }
    }

    /** Alerte pollens : désactivée tant que l'utilisateur ne l'a pas demandée. */
    val alertePollensActive: StateFlow<Boolean> = preference { it[cleAlertePollens] ?: false }

    suspend fun activerAlertePollens(actif: Boolean) {
        preferencesCesson.edit { it[cleAlertePollens] = actif }
    }

    /** Niveau de l'indice pollen à partir duquel prévenir (3 modéré, 4 élevé, 5 très élevé). */
    val seuilPollens: StateFlow<Int> = preference { it[cleSeuilPollens] ?: SEUIL_POLLENS_DEFAUT }

    suspend fun enregistrerSeuilPollens(seuil: Int) {
        preferencesCesson.edit { it[cleSeuilPollens] = seuil }
    }

    /** Alerte épisodes de pollution : désactivée tant que l'utilisateur ne l'a pas demandée. */
    val alerteEpisodesActive: StateFlow<Boolean> = preference { it[cleAlerteEpisodes] ?: false }

    suspend fun activerAlerteEpisodes(actif: Boolean) {
        preferencesCesson.edit { it[cleAlerteEpisodes] = actif }
    }

    /** Alertes air déjà envoyées (« pollens:2026-04-12 », « episode:2026-07-03:alerte ») : jamais deux fois la même. */
    val alertesAirEnvoyees: StateFlow<Set<String>> = preference { it[cleAlertesAirEnvoyees] ?: emptySet() }

    suspend fun enregistrerAlertesAirEnvoyees(cles: Set<String>) {
        preferencesCesson.edit { it[cleAlertesAirEnvoyees] = cles }
    }

    /** Alerte vigilance météo : désactivée tant que l'utilisateur ne l'a pas demandée. */
    val alerteVigilanceActive: StateFlow<Boolean> = preference { it[cleAlerteVigilance] ?: false }

    suspend fun activerAlerteVigilance(actif: Boolean) {
        preferencesCesson.edit { it[cleAlerteVigilance] = actif }
    }

    /** Couleur à partir de laquelle prévenir : « JAUNE » (par défaut), « ORANGE » ou « ROUGE ». */
    val seuilVigilance: StateFlow<String> = preference { it[cleSeuilVigilance] ?: SEUIL_VIGILANCE_DEFAUT }

    suspend fun enregistrerSeuilVigilance(seuil: String) {
        preferencesCesson.edit { it[cleSeuilVigilance] = seuil }
    }

    /** Alerte qualité de l'air (indice ATMO) : désactivée tant que l'utilisateur ne l'a pas demandée. */
    val alerteQualiteAirActive: StateFlow<Boolean> = preference { it[cleAlerteQualiteAir] ?: false }

    suspend fun activerAlerteQualiteAir(actif: Boolean) {
        preferencesCesson.edit { it[cleAlerteQualiteAir] = actif }
    }

    /** Indice ATMO à partir duquel prévenir (3 dégradé, 4 mauvais, 5 très mauvais). */
    val seuilQualiteAir: StateFlow<Int> = preference { it[cleSeuilQualiteAir] ?: SEUIL_QUALITE_AIR_DEFAUT }

    suspend fun enregistrerSeuilQualiteAir(seuil: Int) {
        preferencesCesson.edit { it[cleSeuilQualiteAir] = seuil }
    }

    /**
     * Maladies virales suivies en notification (« grippe », « covid ») : aucune tant que l'utilisateur n'en a pas
     * choisi. Le seuil est un nom de NiveauEpidemie (module environnement) : « TRES_ELEVE » par défaut.
     */
    val alertesMaladiesVirales: StateFlow<Set<String>> = preference { it[cleMaladiesVirales] ?: emptySet() }

    suspend fun suivreMaladieVirale(id: String, suivie: Boolean) {
        preferencesCesson.edit {
            val actuelles = it[cleMaladiesVirales] ?: emptySet()
            it[cleMaladiesVirales] = if (suivie) actuelles + id else actuelles - id
        }
    }

    val seuilMaladiesVirales: StateFlow<String> = preference { it[cleSeuilMaladiesVirales] ?: SEUIL_MALADIES_VIRALES_DEFAUT }

    suspend fun enregistrerSeuilMaladiesVirales(seuil: String) {
        preferencesCesson.edit { it[cleSeuilMaladiesVirales] = seuil }
    }

    /** État des alertes maladies virales (« envoye:grippe:2026-S49 », « au-dessus:grippe ») : une par semaine au plus. */
    val etatMaladiesVirales: StateFlow<Set<String>> = preference { it[cleEtatMaladiesVirales] ?: emptySet() }

    suspend fun enregistrerEtatMaladiesVirales(etat: Set<String>) {
        preferencesCesson.edit { it[cleEtatMaladiesVirales] = etat }
    }

    /** Trains favoris (liste JSON de TrainFavori, module transport) : prévenir d'un retard ou d'une suppression. */
    val trainsFavoris: StateFlow<String?> = preference { it[cleTrainsFavoris] }

    suspend fun enregistrerTrainsFavoris(json: String) {
        preferencesCesson.edit { it[cleTrainsFavoris] = json }
    }

    /** Perturbations SNCF à annoncer : « bretagne », « paris » ; aucune tant que rien n'est demandé. */
    val zonesPerturbationsTrains: StateFlow<Set<String>> = preference { it[cleZonesPerturbationsTrains] ?: emptySet() }

    suspend fun suivrePerturbationsTrains(zones: Set<String>, suivies: Boolean) {
        preferencesCesson.edit {
            val actuelles = it[cleZonesPerturbationsTrains] ?: emptySet()
            it[cleZonesPerturbationsTrains] = if (suivies) actuelles + zones else actuelles - zones
        }
    }

    /** Épisodes de perturbation déjà annoncés (« 2026-12-31|bretagne ») : jamais deux fois le même. */
    val perturbationsTrainsEnvoyees: StateFlow<Set<String>> = preference { it[clePerturbationsTrainsEnvoyees] ?: emptySet() }

    suspend fun enregistrerPerturbationsTrainsEnvoyees(episodes: Set<String>) {
        preferencesCesson.edit { it[clePerturbationsTrainsEnvoyees] = episodes }
    }

    /** Alertes de train déjà envoyées (« 2026-11-19|07:08|rennes|retard:8 ») : jamais deux fois la même. */
    val alertesTrainsEnvoyees: StateFlow<Set<String>> = preference { it[cleAlertesTrainsEnvoyees] ?: emptySet() }

    suspend fun enregistrerAlertesTrainsEnvoyees(cles: Set<String>) {
        preferencesCesson.edit { it[cleAlertesTrainsEnvoyees] = cles }
    }

    /**
     * Notifications des favoris, un seul réglage depuis la 0.8.6 : spectacles (veille, annulation), matchs de handball
     * (veille) et séances de cinéma (le jour même). Actives par défaut ; les éteindre garde les étoiles. Il reprend
     * l'ancien réglage des spectacles, puis celui des matchs, s'ils avaient été changés.
     */
    val rappelsFavorisActifs: StateFlow<Boolean> = preference {
        it[cleRappelsFavorisActifs] ?: it[cleRappelsSpectaclesActifs] ?: it[cleRappelsMatchsActifs] ?: true
    }

    suspend fun activerRappelsFavoris(actif: Boolean) {
        preferencesCesson.edit { it[cleRappelsFavorisActifs] = actif }
    }

    /** Spectacles, matchs (« handball:… », « football:… »), séances de cinéma (« cinema:… ») et animations (« mediatheque:… ») en favori. */
    val spectaclesFavoris: StateFlow<Set<String>> = preference { it[cleSpectaclesFavoris] ?: emptySet() }

    suspend fun basculerSpectacleFavori(id: String) {
        preferencesCesson.edit {
            val actuels = it[cleSpectaclesFavoris] ?: emptySet()
            it[cleSpectaclesFavoris] = if (id in actuels) actuels - id else actuels + id
        }
    }

    suspend fun enregistrerSpectaclesFavoris(ids: Set<String>) {
        preferencesCesson.edit { it[cleSpectaclesFavoris] = ids }
    }

    /** Rappels de spectacle déjà envoyés (« openagenda:70693599|veille|2026-11-19 », « …|Annulé ») : jamais deux fois. */
    val rappelsSpectaclesEnvoyes: StateFlow<Set<String>> = preference { it[cleRappelsSpectaclesEnvoyes] ?: emptySet() }

    /** Modes de déplacement choisis dans le guide (« voiture », « star », « train ») : vide tant que rien n'est choisi. */
    val deplacements: StateFlow<Set<String>> = preference { it[cleDeplacements] ?: emptySet() }

    suspend fun enregistrerDeplacements(modes: Set<String>) {
        preferencesCesson.edit { it[cleDeplacements] = modes }
    }

    /** Motorisation de la voiture : « thermique », « hybride » ou « electrique » ; null si non précisée. */
    val motorisation: StateFlow<String?> = preference { it[cleMotorisation] }

    suspend fun enregistrerMotorisation(m: String) {
        preferencesCesson.edit { it[cleMotorisation] = m }
    }

    /**
     * Coordonnées du signalant, retenues seulement si la personne le demande : elles pré-remplissent le formulaire de
     * la ville et ne partent que vers lui, à l'envoi d'un signalement.
     */
    val coordonneesSignalement: StateFlow<CoordonneesSignalement?> = preference { p ->
        val courriel = p[cleSignalementCourriel] ?: return@preference null
        CoordonneesSignalement(p[cleSignalementPrenom].orEmpty(), p[cleSignalementNom].orEmpty(), courriel,
            p[cleSignalementTelephone].orEmpty())
    }

    /** Retient les coordonnées, ou les efface avec null. */
    suspend fun enregistrerCoordonneesSignalement(c: CoordonneesSignalement?) {
        preferencesCesson.edit {
            if (c == null) {
                it.remove(cleSignalementPrenom); it.remove(cleSignalementNom)
                it.remove(cleSignalementCourriel); it.remove(cleSignalementTelephone)
            } else {
                it[cleSignalementPrenom] = c.prenom; it[cleSignalementNom] = c.nom
                it[cleSignalementCourriel] = c.courriel; it[cleSignalementTelephone] = c.telephone
            }
        }
    }

    suspend fun enregistrerRappelsSpectaclesEnvoyes(cles: Set<String>) {
        preferencesCesson.edit { it[cleRappelsSpectaclesEnvoyes] = cles }
    }

}

/** Par défaut, on prévient à partir d'un indice pollen « élevé ». */
const val SEUIL_POLLENS_DEFAUT = 4

/** Par défaut, on prévient dès un indice ATMO « dégradé ». */
const val SEUIL_QUALITE_AIR_DEFAUT = 3
const val SEUIL_MALADIES_VIRALES_DEFAUT = "TRES_ELEVE"

/** Par défaut, on prévient dès la vigilance météo jaune. */
const val SEUIL_VIGILANCE_DEFAUT = "JAUNE"

/**
 * Ordre effectif des tuiles : l'ordre enregistré d'abord (sans les tuiles qui n'existent plus),
 * puis les tuiles apparues depuis, dans leur ordre par défaut. Une nouvelle tuile ajoutée par une
 * mise à jour apparaît donc sans effacer les choix de l'utilisateur.
 */
fun ordonnerTuiles(parDefaut: List<String>, enregistre: List<String>): List<String> {
    val connues = parDefaut.toSet()
    val retenues = enregistre.filter { it in connues }.distinct()
    return retenues + parDefaut.filter { it !in retenues }
}

/** Déplace une tuile d'un cran (-1 vers le haut, +1 vers le bas) ; sans effet aux extrémités. */
fun deplacer(ordre: List<String>, id: String, sens: Int): List<String> {
    val i = ordre.indexOf(id)
    val j = i + sens
    if (i < 0 || j !in ordre.indices) return ordre
    return ordre.toMutableList().apply { add(j, removeAt(i)) }
}


// --- Déplacements (guide de démarrage) -------------------------------------------------------------

const val MODE_VOITURE = "voiture"
const val MODE_STAR = "star"
const val MODE_TRAIN = "train"
const val MODE_VELO = "velo"
const val MOTORISATION_THERMIQUE = "thermique"
const val MOTORISATION_HYBRIDE = "hybride"
const val MOTORISATION_ELECTRIQUE = "electrique"

/** Cartes de transport, par identifiant de tuile, et ce qui les rend utiles. */
val TUILES_TRANSPORT = setOf("arrets", "mon_arret", "arrets_proches", "parc_relais", "trains", "circulation", "travaux", "velo", "carburants", "bornes")

/**
 * Cartes de transport utiles selon les déplacements : bus et métro → ViaSilva, mon arrêt et les arrêts à proximité ; train → la halte ;
 * vélo → parkings, gonflage et travaux ; voiture → circulation, travaux, parc relais, et carburants (thermique, hybride) ou bornes (électrique, hybride).
 */
fun tuilesUtiles(modes: Set<String>, motorisation: String?): Set<String> = buildSet {
    if (MODE_STAR in modes) addAll(listOf("arrets", "mon_arret", "arrets_proches"))
    if (MODE_TRAIN in modes) add("trains")
    if (MODE_VELO in modes) addAll(listOf("velo", "travaux"))
    if (MODE_VOITURE in modes) {
        addAll(listOf("circulation", "travaux", "parc_relais"))
        if (motorisation != MOTORISATION_ELECTRIQUE) add("carburants")
        if (motorisation == MOTORISATION_ELECTRIQUE || motorisation == MOTORISATION_HYBRIDE) add("bornes")
    }
}

/**
 * Onglet réglé d'après les déplacements : les cartes de transport utiles d'abord, dans leur ordre ; à l'accueil
 * ([masquerInutiles]), les cartes de transport inutiles sont masquées, les autres cartes ne changent pas.
 */
fun configSelonDeplacements(
    tuiles: List<String>,
    actuelle: ConfigAccueil,
    utiles: Set<String>,
    masquerInutiles: Boolean,
): ConfigAccueil {
    val ordre = ordonnerTuiles(tuiles, actuelle.ordre)
    val transport = ordre.filter { it in TUILES_TRANSPORT }
    val premiere = ordre.indexOfFirst { it in TUILES_TRANSPORT }.coerceAtLeast(0)
    val reste = ordre.filter { it !in TUILES_TRANSPORT }
    val transportOrdonne = transport.filter { it in utiles } + transport.filter { it !in utiles }
    val nouvelOrdre = reste.take(premiere) + transportOrdonne + reste.drop(premiere)
    val masquees = if (!masquerInutiles) actuelle.masquees - utiles
    else actuelle.masquees - utiles + transport.filter { it !in utiles }
    return ConfigAccueil(nouvelOrdre, masquees)
}

/**
 * Une préférence : sa valeur se lit à tout moment (défaut tant que le disque n'est pas lu), et la collecter attend la
 * vraie valeur. `first()` donne donc toujours la valeur enregistrée, comme avant.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class Preference<T>(private val source: StateFlow<Preferences?>, private val lire: (Preferences) -> T) : StateFlow<T> {
    override val value: T get() = lire(source.value ?: emptyPreferences())
    override val replayCache: List<T> get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        source.filterNotNull().map(lire).distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}
