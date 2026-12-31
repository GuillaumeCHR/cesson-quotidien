# Fiche App Store — français

Diffusion en France, en français. Reprend la fiche Play (`docs/store/fiche-fr-FR.md`) : modifier les deux ensemble.
Apple refuse qu'une fiche cite une autre plateforme. Les textes ci-dessous sont à coller dans App Store Connect.

## Nom (30 max)

Cesson'App

## Sous-titre (30 max)

Cesson-Sévigné au quotidien

## Texte promotionnel (170 max, modifiable sans nouvelle version)

Météo, vigilance, bus et métro en temps réel, cinéma, agenda, cantine, collecte : l'information pratique de Cesson-Sévigné, avec la source et la date de chaque donnée.

## Mots-clés (100 octets max, accents comptés double, sans espace après la virgule)

bus,métro,STAR,Rennes,cinéma,agenda,cantine,météo,vigilance,déchets,sorties,piscine,pharmacie

## Description (4 000 max)

Application non officielle, publiée par Yogi Studio, développeur indépendant. Elle ne représente aucune entité publique : ni la Ville de Cesson-Sévigné, ni Rennes Métropole, ni l'État, et ne remplace ni leurs canaux officiels, ni Vigicrues, ni FR-Alert. Chaque information renvoie à sa source, listée en bas.

L'information pratique de Cesson-Sévigné, tirée de sources publiques datées.

AUJOURD'HUI
• Météo de la commune, vigilance météo et crues ; un bandeau dès la vigilance jaune.
• Éphéméride : fête du jour, soleil et lune.
• Food trucks du jour, les plus proches d'abord.
• Actualités de la ville.

SE DÉPLACER
• Métro et bus en temps réel : arrêt habituel, arrêts proches, alerte de passage.
• Trains à Halte-Cesson, circulation, travaux et rues fermées.
• Places libres au parc relais ; parkings à vélos, gonflage et pistes cyclables.
• Prix des carburants datés, bornes de recharge.

SORTIR
• Saison culturelle, agenda de la ville, médiathèque, handball et football, cinéma Le Sévigné et films.
• Balades tracées, à pied et à vélo.
• Horaires des équipements (piscine, golf…).

ÉCOLES
• Menus de la cantine, vacances scolaires, sorties scolaires, actualités du portail familles.

ENVIRONNEMENT ET SANTÉ
• Niveau de la Vilaine à Pont Briand ; eau du robinet et restrictions d'eau.
• Qualité de l'air, pollens et épisodes de pollution, avec des alertes réglables.
• Maladies virales : grippe et Covid-19, alerte facultative.
• Pharmacie de garde, urgences ; défibrillateurs les plus proches.

PRATIQUE
• Collecte des déchets, avec un rappel la veille ; déchetteries proches.
• Accessibilité des lieux publics, démarches, élections, délibérations du conseil municipal.
• Signalement d'un problème à la ville, annuaire des associations.

À VOTRE FAÇON
• Widget ; choix et ordre des cartes ; carte de Cesson filtrable.

VIE PRIVÉE
• Aucun compte, aucune publicité, aucun suivi. La position reste sur l'iPhone.
• Si vous activez une alerte ou le widget, notre serveur garde un numéro anonyme donné par Apple, pour réveiller l'app quand une information change. Il ne sait ni qui vous êtes, ni quelles alertes vous suivez.
• Un signalement part de l'iPhone directement vers la ville.
• Logiciel libre (GNU GPL v3).

Sources (détail et date de chaque donnée dans l'app) :
• Métro, bus, parc relais : STAR – https://data.explore.star.fr
• Trains (SNCF), bornes de recharge (IRVE) : https://transport.data.gouv.fr
• Circulation, vélo, déchetteries : https://data.rennesmetropole.fr
• Travaux : https://travaux.rennesmetropole.fr
• Niveau de la Vilaine : Hub'Eau – https://hubeau.eaufrance.fr
• Vigilance crues : https://www.vigicrues.gouv.fr
• Vigilance météo : https://vigilance.meteofrance.fr
• Météo : Open-Meteo – https://open-meteo.com
• Air, pollens : Air Breizh – https://www.airbreizh.asso.fr
• Restrictions d'eau : https://vigieau.gouv.fr
• Carburants : https://www.prix-carburants.gouv.fr
• Défibrillateurs (Géo'DAE), eau du robinet (ARS) : https://www.data.gouv.fr
• Accessibilité : https://acceslibre.beta.gouv.fr
• Maladies virales : Santé publique France – https://odisse.santepubliquefrance.fr
• Délibérations : Mégalis Bretagne – https://www.data.gouv.fr/datasets/deliberations-des-organismes-adherents-de-megalis-bretagne
• Pharmacie de garde : https://pharmacie-de-garde.ameli.fr
• Vacances scolaires : https://data.education.gouv.fr
• Élections : https://www.service-public.gouv.fr
• Collecte, actualités, équipements, démarches, saison : Ville – https://www.ville-cesson-sevigne.fr
• Cantine, familles : https://portail-familles.ville-cesson-sevigne.fr
• Agenda : https://openagenda.com
• Médiathèque : https://www.billetweb.fr
• Food trucks : HelloTrucks, avec son accord – https://hellotrucks.app
• Associations : https://cesson-sevigne.mademande.fr
• Handball : https://www.cesson-handball.com ; football : https://www.occessonfootball.com
• Cinéma : https://www.cinesevigne.fr ; films : https://www.themoviedb.org
• Carte, pharmacies, balades : https://www.openstreetmap.org

## Réglages de la fiche

- Identifiant : `com.yogistudio.cesson` ; langue principale : français ; prix : gratuit ; pays : France.
- Catégorie : Utilitaires ; secondaire : Style de vie.
- Assistance : https://guillaumechr.github.io/cesson-quotidien-site/
- Confidentialité : https://guillaumechr.github.io/cesson-quotidien-site/confidentialite.html (à jour pour
  l'iPhone, et pour les arrêts à proximité depuis le 31 décembre 2026).
- Droits : l'app affiche du contenu tiers, sous licence ouverte ou avec accord (écran Sources et licences).
- Chiffrement : HTTPS du système seulement, dispensé de déclaration (`ITSAppUsesNonExemptEncryption` vaut faux).
- Statut de commerçant (règlement européen DSA) et classification par âge : questionnaires à remplir par l'éditeur.

## Confidentialité de l'app (questionnaire)

- « Recueillez-vous des données ? » : **oui**, une seule, Identifiants → **Identifiant de l'appareil** ; usage :
  fonctionnement de l'app ; non liée à l'utilisateur ; pas de suivi. C'est le jeton de notification gardé par le Pi.
  Même déclaration dans `iosApp/iosApp/PrivacyInfo.xcprivacy`.
- Position : utilisée sur l'iPhone seulement, donc non recueillie au sens d'Apple.
- Signalement : formulaire facultatif, rempli et envoyé à la ville par l'utilisateur ; rien ne passe par notre serveur.

## Notes pour l'examen

Application indépendante d'information locale sur la commune de Cesson-Sévigné (France). Aucun compte n'est nécessaire.
Elle n'est pas publiée par une administration et le dit dans l'app et dans la description. Les données viennent de sources
publiques, citées dans chaque carte et dans le menu, « Sources et licences ».
Arrière-plan : « remote-notification » reçoit un réveil silencieux quand une donnée publique change (vigilance météo, trains…),
« fetch » actualise les données et le widget. La position sert à classer les lieux et les arrêts de bus du plus proche au plus loin, à la demande.
Merci de ne pas envoyer le formulaire « Signaler » : il parvient réellement aux services de la ville.

## Captures (6,9 pouces, 1320 × 2868)

Prises par la CI (`.github/workflows/ios.yml`) sur un iPhone 17 Pro Max simulé, puis légendées :

    gh run download NUMERO -n captures -D DOSSIER
    python3 docs/store/composer-captures.py DOSSIER --legendes docs/app-store/legendes.json --taille 1320x2868 --sortie docs/app-store/captures

App Store Connect peut demander une autre taille selon la zone de dépôt : 1206 × 2622 (6,1 et 6,3 pouces, demandée le
24 décembre 2026) ou 1284 × 2778 (6,5 pouces). Redimensionner alors ces images.

## Image d'en-tête (3840 × 1646, facultative, iOS 27 et plus)

`docs/app-store/entete-3840x1646.png`, dessinée par `python3 docs/app-store/composer-entete.py` (`--reperes` montre la zone
sûre d'Apple). À déposer avec la prochaine version : la 1.2.1 est partie en examen sans elle.
