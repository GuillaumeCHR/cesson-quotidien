# Cesson'App

Cesson'App (« Cesson au quotidien ») : app Android libre et non officielle (Yogi Studio) qui regroupe l'information
pratique de Cesson-Sévigné à partir de données publiques. Aucun compte, aucune publicité, aucune donnée collectée
(sur iPhone, un numéro anonyme sert aux alertes : voir « App iOS »).

- **Android** (8.0 et plus) : sur [Google Play](https://play.google.com/store/apps/details?id=com.yogistudio.cesson), ou
  l'APK de la [dernière version](https://github.com/GuillaumeCHR/cesson-quotidien/releases/latest) (1.4.0, 31 décembre 2026).
- **iPhone et ordinateur** : [version web](https://guillaumechr.github.io/cesson-quotidien/), installable, avec les
  mêmes onglets, sans les notifications ni le widget.
- Architecture : voir « Cesson au quotidien — Document d'architecture.md ».

<p>
<img src="docs/captures/1-aujourdhui.png" width="15%" alt="Aujourd'hui : météo, éphéméride, trajet en train">
<img src="docs/captures/2-se-deplacer.png" width="15%" alt="Se déplacer : métro et bus ViaSilva, mon trajet réseau Star">
<img src="docs/captures/3-sortir.png" width="15%" alt="Sortir : saison culturelle et cinéma Le Sévigné">
<img src="docs/captures/4-ecoles.png" width="15%" alt="Écoles : menus de la cantine, vacances scolaires">
<img src="docs/captures/5-environnement.png" width="15%" alt="Environnement : qualité de l'air, pollens">
<img src="docs/captures/6-pratique.png" width="15%" alt="Pratique : démarches, pharmacies">
</p>

Cesson'App est gratuite et le restera. Si elle vous rend service, vous pouvez aider à payer les frais :

<a href="https://ko-fi.com/yogistudioapps"><img src="docs/bouton-cafe-fr.png" width="212" alt="Offrir un café sur Ko-fi"></a>

## Les six onglets

Chaque onglet est une pile de cartes, dans l'ordre par défaut ci-dessous. En haut de chaque onglet : passer les cartes
en compact ou en détaillé, ouvrir la **carte de Cesson** (équipements, défibrillateurs, carburants, bornes de
recharge, parkings vélos, gonflage, pistes cyclables…) et **personnaliser** l'onglet (ordonner, masquer ; un appui
long sur une carte la masque aussi).

- **Aujourd'hui** : météo à Cesson avec la vigilance Météo-France, éphéméride (fête du jour, soleil, lune), mon trajet
  réseau Star, mon trajet en train, circulation, qualité de l'air, food trucks (du plus proche au plus loin, prochain
  passage, avec l'accord de HelloTrucks), actualités de la ville. Des bandeaux s'ajoutent en tête en cas de vigilance
  météo, de vigilance crues sur la Vilaine ou d'épisode de pollution.
- **Se déplacer** : métro et bus au pôle ViaSilva, places libres au parc relais ViaSilva, mon trajet en train (halte
  de Cesson, aller et retour), mon trajet réseau Star (aller et retour, cloche pour être prévenu avant le passage),
  arrêts à proximité (sur tout le réseau STAR, départs en temps réel et itinéraire à pied),
  circulation (plan de Rennes et de sa couronne, rocade est, axes de Cesson), travaux et rues fermées, à vélo
  (parkings et stations de gonflage, du plus proche au plus loin), prix des carburants, bornes de recharge.
- **Sortir** : saison culturelle du Carré Sévigné et du Pont des Arts (vignettes, « Complet », billetterie, étoile),
  agenda de la ville, animations de la médiathèque (réservation sur Billetweb), handball à la Glaz Arena et football
  au stade Roger Belliard (matchs à domicile, billetterie), cinéma Le Sévigné (séances par jour, VO ou VF, réservation, fiche de chaque film : affiche,
  réalisation, durée, résumé), balades à pied et à vélo (onze circuits : distance, durée, tracé sur la carte, export
  GPX), mes équipements (ouverts ou fermés aujourd'hui).
- **Écoles** : menus de la cantine (et du centre de loisirs pendant les vacances), vacances scolaires, infos familles,
  portail familles, sorties au Pont des Arts (spectacles, expositions et ateliers proposés aux classes, de la
  maternelle au lycée).
- **Environnement et santé** : qualité de l'air, indice pollen, épisodes de pollution, maladies virales (grippe et
  Covid-19, Santé publique France), pharmacies (ouvertes et de garde), urgences, défibrillateurs, la Vilaine et les crues
  (Vigicrues), usage de l'eau (restrictions sécheresse), eau du robinet (contrôle sanitaire de l'ARS, réseaux nord et sud).
- **Pratique** : démarches (carte d'identité et passeport, urbanisme, police municipale), élections (dates, inscription
  sur les listes, procuration), délibérations du conseil municipal, signaler un problème à la ville (photo et position, envoi direct au formulaire de la
  ville), ma collecte de déchets, déchetteries (Cesson, Thorigné-Fouillard et la Plaine de Baud, et ce que chacune
  accepte), accessibilité des lieux (Acceslibre), annuaire des associations.

## Le menu ⋮

- **Réglages** : affichage (thème), animation d'ouverture, cartes compactes ou détaillées, mes équipements,
  notifications, mon carburant, mon trajet en train, mon trajet réseau Star (arrêt, ligne préférée, destination).
- **Vos idées / signaler une erreur**, **Guide de démarrage**, **Sources et licences**, **À propos**.

## Notifications et widget

Toutes calculées sur le téléphone, sans compte, et chacune facultative (sur iPhone, voir « App iOS ») :

- **Météo du matin** : températures, pluie, vent et ce qu'il faut prévoir, à l'heure choisie.
- **Sortir la poubelle** : la veille de la collecte.
- **Vigilance météo** : en Ille-et-Vilaine, aujourd'hui ou demain, dès la couleur choisie (jaune par défaut).
- **Mes trains** : retard de 5 min ou plus, suppression, et changement d'horaire de la grille SNCF (le favori suit le
  train déplacé).
- **Mes favoris** : spectacles, matchs de handball ou de football et séances de cinéma mis en favori, rappelés à l'avance.
- **Qualité de l'air**, **pollens** et **épisodes de pollution**, avec un seuil réglable ; **maladies virales**.
- **Passage du bus** : la cloche d'un départ de « Mon trajet réseau Star » prévient quelques minutes avant.

Le **widget** tient sur une ligne : météo du jour et vent, vigilances (un pictogramme par phénomène, à sa couleur) et autres
alertes dont la notification est activée, lever et coucher du soleil. Deux alertes au plus, les plus importantes d'abord ;
au-delà, il invite à ouvrir l'app. Transparence et couleur du texte se choisissent dans Réglages → Widget. En grand
format (4 × 2), il garde cette ligne en tête et ajoute des tuiles : chaque alerte avec son niveau, puis bus, train et collecte.

Sur une tablette, un pliable ouvert ou un téléphone couché, les cartes passent sur deux ou trois colonnes ; sur un
grand écran ou un écran bas, les onglets se placent sur le côté (`MiseEnPage.kt`). Le site passe à deux colonnes dès 720 px.

## Guide de démarrage

Au premier lancement (et depuis le menu) : vos déplacements (voiture, bus et métro, vélo, train) règlent l'accueil et
l'onglet Se déplacer ; cartes compactes ou détaillées ; cartes de l'accueil, météo du matin et rappel de collecte ; vos
sorties (cartes de Sortir, vos équipements, vos spectacles réservés) ; votre environnement et votre santé (cartes et
alertes). Tout se change
ensuite dans Réglages ou avec le bouton de réglage de chaque onglet.

## Nouveautés de la 1.4.0

- **Arrêts à proximité** : une nouvelle carte dans Se déplacer. Où que vous soyez sur le réseau STAR, les arrêts les plus
  proches, leurs prochains départs et l'itinéraire à pied. La position reste sur le téléphone.
- **Vigilance météo** : une couleur et une phrase par jour, quand aujourd'hui et demain diffèrent.
- **Bus et métro** : destinations affichées en entier.
- **Météo du matin** : un seul vêtement conseillé, selon le ressenti, la pluie et le vent.
- **Cinéma** : avant-premières signalées.
- **Signaler un problème** : photo redressée, plus légère, et sans les données cachées de l'appareil (lieu, date).

## Nouveautés de la 1.3.0

- **Football** : une nouvelle carte dans Sortir, avec les matchs à domicile de l'OC Cesson (National 2) au stade Roger
  Belliard, le dernier résultat et la billetterie du prochain match. Une étoile, et vous êtes prévenu la veille à 18h et
  1 h avant.
- **Code commun avec l'iPhone** : les écrans et les alertes sont désormais les mêmes sur Android et iPhone.

## Nouveautés de la 1.2.1

- **Widget sur une ligne** : le niveau d'une alerte (« Niveau très élevé », « Vigilance orange »…) n'est plus coupé. Il
  passe à la ligne si besoin, et s'affiche aussi quand il y a deux alertes, si la hauteur le permet.
- **Widget en grand format** : les textes longs des tuiles passent à la ligne au lieu d'être coupés.

## Nouveautés de la 1.2.0

- **Widget** : sur une ligne (4 × 1), avec la météo du jour, les vigilances et vos alertes, le lever et le coucher du
  soleil ; en grand format, des tuiles pour chaque alerte, le bus, le train et la collecte. Transparence réglable.
- **Déchetteries** : Thorigné-Fouillard et la Plaine de Baud rejoignent Cesson, avec leurs horaires et ce que chacune
  accepte ; elles se complètent (le verre à Thorigné et à la Plaine de Baud, les pneus et l'amiante seulement à Cesson).
- **Onglets réorganisés** : collecte des déchets, déchetteries et associations dans Pratique ; pharmacies, urgences et
  défibrillateurs dans Env. / Santé.
- **Rappel de collecte** mis en avant dans le guide de démarrage, avec la météo du matin.
- **Défilement** plus fluide : les cartes ne font plus sauter la liste en remontant.
- **Handball** : carte plus compacte, comme celle du cinéma ; **Agenda** : le mois s'affiche au-delà de la semaine ;
  **Équipements** : en compact, le nom en entier.
- **Pistes cyclables** sur toute la carte, au-delà de Cesson.

<details>
<summary>Versions 1.0 à 1.1.0</summary>

## Nouveautés de la 1.1.0

- **Balades** : onze circuits à pied et à vélo dans Sortir, avec la distance, la durée, le départ, le tracé sur la carte
  de Cesson et l'export GPX.
- **À vélo** : parkings, stations de gonflage et pistes cyclables dans Se déplacer ; le guide de démarrage propose aussi
  le vélo parmi vos déplacements.
- **Food trucks** : les camions absents ne s'affichent plus, la date du prochain passage est indiquée.
- **Travaux** : carte plus courte, qui commence par les secteurs à éviter.
- **Grands écrans** : cartes en colonnes sur tablette, téléphone pliable et écran couché.

## Nouveautés de la 1.0.8

- **Food trucks** : une nouvelle carte dans Aujourd'hui, avec les horaires habituels des camions à Cesson, du plus
  proche au plus loin, les jours suivants et le marché du samedi. Avec l'accord de HelloTrucks.
- **Localisation** : l'app ne plante plus en cherchant votre position sur Android 8 à 10.

## Nouveautés de la 1.0.7

- **Trains sur 24 heures** : le soir, la carte montre les trains du lendemain matin (« demain 06h43 »), comme le widget.
- **Retour** : chaque train indique la gare où l'on descend (« → Rennes ») et sa direction s'il va plus loin, quelle
  que soit la gare de départ.
- **Changements de grille SNCF** : la carte les annonce, « Mes trains » montre les horaires qui changent (« dès le
  14/12 ») et les trains favoris suivent leur nouvel horaire, même si le téléphone était éteint ce jour-là.
- **Sources et licences** : une ligne par jeu de données pour les maladies virales et les délibérations.

## Nouveautés de la 1.0.6

- **Onglet Environnement et santé** : carte « Maladies virales » (grippe et Covid-19 aux urgences d'Ille-et-Vilaine
  et dans les eaux usées de Rennes, Santé publique France), avec une alerte facultative par maladie.
- **Délibérations du conseil municipal** dans Pratique (Mégalis Bretagne).
- **Cartes détaillées plus courtes** : contenu résumé, « Tout voir » ouvre la carte entière en plein écran.
- **Favoris** : les animations de la médiathèque, avec un rappel 1 h avant.
- Pratique : fin du défilement sans fin vers le haut.

## Nouveautés de la 1.0.5

- **Correctif Android 10 et 11** : l'app plantait à l'ouverture de l'accueil (calcul de la durée du jour de
  l'éphéméride, avec une fonction absente avant Android 12).

## Nouveautés de la 1.0.4

- **Raccourcis vers les cartes** : toucher une puce en haut de l'écran amène la carte juste sous la barre de puces,
  titre visible, au lieu de s'arrêter au milieu de la carte.

## Nouveautés de la 1.0.3

- **Météo du matin** : bonnet et gants seulement sous 7° au thermomètre le matin. En vigilance orange ou rouge, le
  conseil Météo-France le plus utile (vent, pluie-inondation, orages, neige-verglas, grand froid), et plus de
  coupe-vent en vigilance vent orange.

## Nouveautés de la 1.0.2

- **Météo du matin**, « À prévoir » plus complet : bonnet et gants dès 8° de ressenti le matin, coupe-vent par vent
  fort (imperméable s'il pleut), vêtements légers et protection du soleil (chapeau, crème solaire, lunettes, eau) en
  cas de canicule, et les deux tenues quand le matin est frais et l'après-midi chaud.

## Nouveautés de la 1.0.1

- **Météo du matin** : une notification chaque jour (7 h par défaut, de 6 h à 8 h au choix) avec les températures du
  matin et de l'après-midi, la pluie heure par heure, le vent fort, ce qu'il faut prévoir (manteau, parapluie…) et la
  vigilance Météo-France du jour. Désactivée par défaut : Réglages → Notifications, ou le guide de démarrage.

## Version 1.0

Première version publique, proposée sur Google Play après le test fermé. Elle reprend tout le contenu de la 0.8.16
(infos du portail familles, carte de Cesson étendue au nord) : accueil personnalisable, Se déplacer (bus STAR,
trains, circulation, travaux), Sortir (cinéma, agenda, médiathèque, handball, football), Écoles, Environnement et Pratique.

</details>

Toutes les versions : [notes de version](https://github.com/GuillaumeCHR/cesson-quotidien/releases).

## Backend (collecteurs Python → fichiers JSON statiques)

    cd backend
    python3 -m venv .venv && .venv/bin/pip install -e '.[dev]'
    .venv/bin/pytest                                  # tests
    .venv/bin/python -m cesson collecter vilaine      # publie public/vilaine.json + manifest.json
    .venv/bin/python -m cesson sante                  # tableau de santé des sources
    .venv/bin/python -m cesson schemas                # régénère schemas/*.json (contrat avec l'app)

Planification et service : `backend/deploy/crontab`, `backend/deploy/nginx.conf`.

### Hébergement sur un Raspberry Pi 4 (coût nul)

1. Raspberry Pi Imager : *Raspberry Pi OS Lite (64-bit)*, version Trixie ; nom d'hôte `cesson-pi`,
   ta clé SSH. Ethernet de préférence.
2. Depuis le PC : `backend/deploy/raspberry/envoyer.sh` (même commande pour chaque mise à jour).
   Le script installe le backend, nginx en local, le cron, et publie par Tailscale Funnel
   (compte Tailscale gratuit, lien de connexion affiché au premier lancement).
3. Il affiche l'adresse publique (`https://cesson-pi.….ts.net/`, à passer en `-Pcesson.donneesUrl`)
   et le sujet ntfy à suivre pour les alertes.
4. Ensuite, le Pi se met à jour seul depuis GitHub, toutes les heures, une fois les tests du commit réussis.

Identifiants des API à compte, saisis à la main dans `/srv/cesson/secrets/` (root:cesson, 640), jamais dans le dépôt :
`atmo.env` (Atmo Data), `meteofrance.env` (vigilance), `acceslibre.env`, `hellotrucks.env` (« cle_api=… », food trucks), `star.env`, `rennes.env` (« cle_api=… », compte data.rennesmetropole.fr :
circulation et déchèterie, sinon quota anonyme de l'adresse IP) et `tmdb.env` (« jeton=… », jeton
d'accès en lecture TMDB, pour les fiches des films). Sans l'un d'eux, seul le module concerné reste vide ou incomplet.
Les affiches des films et les vignettes des spectacles sont téléchargées par le Pi : les téléphones ne contactent
ni TMDB ni OpenAgenda.

## App Android

    cd android
    ./gradlew testDebugUnitTest assembleDebug

L'app lit les données à l'adresse `cesson.donneesUrl` de `android/gradle.properties` (le Pi). Sans elle, la version
debug lit `http://127.0.0.1:8000/` ; pour tester ainsi sur un téléphone branché en USB :

    python3 -m http.server -b 127.0.0.1 -d backend/public 8000
    adb reverse tcp:8000 tcp:8000

Release : `./gradlew :app:assembleRelease :app:bundleRelease`. L'adresse des données et le contact sont dans
`android/gradle.properties` ; la clé d'envoi Play Store est lue dans `~/.config/cessonapp/upload-key.properties`
(jamais dans le dépôt ; sans elle, la release n'est pas signée).

## App iOS

Même code que l'app Android (Kotlin Multiplatform, écrans en Compose) : `android/shared` et les modules qu'il assemble. Le
dossier `iosApp/` contient le projet Xcode (généré par XcodeGen), l'entrée Swift et le widget (SwiftUI). Sans Mac, GitHub
Actions construit l'app : `ios.yml` la compile et prend des captures dans un iPhone simulé ; `testflight.yml` l'envoie à
TestFlight à chaque étiquette `ios-*`. Sous Linux, `./gradlew :shared:compileKotlinIosArm64` vérifie le Kotlin.

iOS ne laisse pas une app se réveiller à heure fixe :

- collecte, météo du matin et favoris sont des notifications programmées d'avance, refaites à chaque passage de l'app ;
- pour les autres alertes, le Pi envoie un **réveil silencieux**, le même à tous les iPhone, quand une information change
  (`backend/cesson/reveils`). L'app relit alors les données et décide seule. Le Pi ne garde que le jeton anonyme d'Apple,
  effacé quand les alertes sont coupées ou après 90 jours sans nouvelles. iOS limite ces réveils à quelques-uns par
  heure, et n'en transmet aucun à une app fermée de force : une alerte peut donc arriver en retard.

Clé APNs, à poser sur le Pi dans `/srv/cesson/secrets/` (root:cesson, 640) : le fichier `.p8` et `apns.env` (`equipe=…`,
`cle_id=…`, `fichier=…`). Sans elle, les alertes sont vérifiées à l'ouverture de l'app et quand iOS le permet.
Pictogrammes du widget : `python3 iosApp/outils/pictos.py`. Fiche : `docs/app-store/`.

## Version web

Dossier `web/` : HTML, CSS et JavaScript sans framework ni compilation, publiés sur GitHub Pages à chaque envoi sur
`main`. Elle lit les mêmes JSON que l'app (le Pi les sert avec `Access-Control-Allow-Origin: *`). Changer `VERSION`
dans `web/sw.js` à chaque modification, pour que les navigateurs reprennent les nouveaux fichiers.

## Carte vectorielle de Cesson

La carte de Cesson-Sévigné animée au lancement, qui sert aussi de fond au plan de la circulation (app et version web),
vient d'OpenStreetMap (ODbL). Pour la régénérer :

    curl -s -A "CessonApp-carte/1.0" --data-urlencode data@tools/carte/requete.overpassql https://overpass-api.de/api/interpreter > osm.json
    python3 tools/carte/generer_carte.py osm.json android/core/src/main/java/com/yogistudio/cesson/core/carte/CarteCesson.kt web/carte-cesson.js

## Licence

Cesson'App est un logiciel libre, publié par Yogi Studio sous licence **GNU GPL v3** (voir `LICENSE`), comme
Molkky Board et VYLIA. Les données affichées restent sous la licence de leurs producteurs (ODbL, Licence
Ouverte…), citées dans l'app (écran Sources et licences) et dans le générique.

Fiches des films : [The Movie Database (TMDB)](https://www.themoviedb.org/) et Wikidata (CC0). This product uses the
TMDB API but is not endorsed or certified by TMDB. Vignettes des spectacles : OpenAgenda (Ville de Cesson-Sévigné),
avec le crédit de chaque photo.
