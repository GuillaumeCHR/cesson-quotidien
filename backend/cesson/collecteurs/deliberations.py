"""Délibérations du conseil municipal de Cesson-Sévigné (Mégalis Bretagne, via data.gouv.fr).

Mégalis Bretagne publie chaque nuit, au format SCDL, les délibérations que ses adhérents télétransmettent : un
fichier CSV par année dans le jeu data.gouv.fr 60645c94e2bfd21cdc16c0be (Licence Ouverte 2.0). On les lit par l'API
tabulaire de data.gouv.fr, sans clé :

1. les métadonnées du jeu donnent la ressource de l'année (« deliberation-2026.csv ») : l'identifiant change chaque
   année, il n'est pas écrit en dur ;
2. l'API tabulaire, filtrée sur le SIRET de la commune (COLL_SIRET commence par le SIREN 213500515), page par page.
   Moins de trois séances dans l'année (janvier, février) : on lit aussi l'année précédente.

Colonnes lues : DELIB_ID (numéro), DELIB_DATE, DELIB_OBJET, DELIB_MATIERE_NOM, DELIB_URL (le PDF officiel). Les
colonnes de vote existent mais sont vides pour Cesson.

On ne garde que les trois dernières séances, et seulement l'objet et le lien du PDF : le contenu des PDF n'est jamais
copié. Les objets arrivent en majuscules, souvent sans accents ni apostrophes (« PROTOCOLE DACCORD »), et tronqués :
on les remet en casse normale avec un petit dictionnaire de corrections, au mieux.

Vie privée : certains objets nomment des particuliers (« CESSION DE LA PARCELLE YD 382 AU PROFIT DE MADAME X… »,
« PROTOCOLE DACCORD TRANSACTIONNEL AVEC LES EPOUX Y »). Leur nom est remplacé ici, sur le serveur, par « un
particulier » ou « des particuliers » : il n'atteint ni le JSON publié ni les téléphones. Les personnes morales
(sociétés, SCI, associations, GAEC…) ne sont pas masquées.
"""

from __future__ import annotations

import re
from datetime import date, datetime, timedelta
from typing import Any
from zoneinfo import ZoneInfo

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation, obtenir

from ..commun.modele import Modele

JEU = "60645c94e2bfd21cdc16c0be"
URL_JEU_API = f"https://www.data.gouv.fr/api/1/datasets/{JEU}/"
URL_JEU = "https://www.data.gouv.fr/datasets/deliberations-des-organismes-adherents-de-megalis-bretagne"
URL_TABULAIRE = "https://tabular-api.data.gouv.fr/api/resources/{}/data/"
SIREN = "213500515"
TAILLE_PAGE = 200
PAGES_MAX = 20  # 4 000 lignes : bien plus que les ~150 délibérations annuelles de Cesson
SEANCES = 3
PARIS = ZoneInfo("Europe/Paris")


class Deliberation(Modele):
    numero: str  # « 2026113CM »
    objet: str  # en casse normale, particuliers masqués
    matiere: str | None = None  # « Finances locales/Divers »
    url_pdf: str | None = None


class Seance(Modele):
    date: date
    deliberations: list[Deliberation]  # par numéro


class DonneesDeliberations(Modele):
    seances: list[Seance]  # les trois dernières, de la plus récente à la plus ancienne
    url_jeu: str


# --- Particuliers ------------------------------------------------------------------------------

# Civilités qui annoncent une personne physique. « M. » seulement suivi d'un nom (pas « 3 M. »).
_CIVILITE = r"(?:MADAME|MONSIEUR|MADEMOISELLE|MESDAMES|MESSIEURS|MME|MMES|MLLE|MR|MM\.|M\.|EPOUX|ÉPOUX|CONSORTS)"
# Le nom s'arrête à la ponctuation ou à un mot qui reprend la description (on masque large plutôt que trop court).
_FIN_NOM = r"(?=\s*(?:[,;:()\-–]|\b(?:POUR|CONCERNANT|RELATIF|RELATIVE|SIS|SISE|SITUE|SITUEE|PARCELLES?|LOTS?|RUE|" \
           r"AVENUE|BOULEVARD|CHEMIN|LIEU-DIT|CADASTREE?S?|EN VUE|DANS LE CADRE)\b|\d|$))"
_PARTICULIERS = re.compile(
    r"(?P<prep>\b(?:AU PROFIT DE|AU BENEFICE DE|AU BÉNÉFICE DE|AVEC|DE|DES|PAR|A|À|ET)\s+)?"
    r"(?:\b(?:LES|LE|LA)\s+)?"
    rf"(?<![A-ZÀ-ÖØ-Þ])(?P<civ>{_CIVILITE}(?:\s+ET\s+{_CIVILITE})?)\s+(?P<nom>[A-ZÀ-ÖØ-Þ][^,;:()]*?){_FIN_NOM}")
_PLURIEL = {"MESDAMES", "MESSIEURS", "MMES", "MM.", "EPOUX", "ÉPOUX", "CONSORTS"}


def masquer_particuliers(objet: str) -> str:
    """Remplace « AU PROFIT DE MADAME X Y » par « AU PROFIT D'UN PARTICULIER », « AVEC LES EPOUX Z » par
    « AVEC DES PARTICULIERS ». Travaille sur l'objet en majuscules, avant la mise en casse normale."""
    def remplacer(m: re.Match) -> str:
        civ = m.group("civ").split()
        # Plusieurs personnes : civilité au pluriel, « MONSIEUR ET MADAME », ou « MADAME X ET MONSIEUR Y ».
        pluriel = len(civ) > 1 or civ[0] in _PLURIEL or re.search(r"\bET\b", m.group("nom")) is not None
        prep = (m.group("prep") or "").strip()
        base = prep[:-2].strip() if prep == "DE" or prep.endswith(" DE") else None
        if pluriel:
            if base is not None:
                return f"{base} DES PARTICULIERS".strip()
            return f"{'' if prep == 'DES' else prep} DES PARTICULIERS".strip()
        if base is not None:
            return f"{base} D'UN PARTICULIER".strip()
        return f"{prep} UN PARTICULIER".strip()
    return re.sub(r"\s{2,}", " ", _PARTICULIERS.sub(remplacer, objet.upper())).strip()


# --- Casse normale -----------------------------------------------------------------------------

# Sigles gardés en majuscules.
SIGLES = {"CCAS", "SCI", "ZAC", "PLU", "PLUI", "PLUIH", "SIVU", "SPL", "SEM", "GAEC", "SAS", "SARL", "SA", "EPCI",
          "CLECT", "RIFSEEP", "ALSH", "CDG", "RH", "TTC", "HT", "DSP", "EHPAD", "CAF", "CNAS", "ONF", "SNCF", "STAR",
          "PPRI", "RD", "ZA", "ZI", "SDIS", "PEDT", "TVA", "DGF", "DETR", "DSIL", "FCTVA", "ADS", "ERP", "RGPD",
          "OGEC", "IRVE", "PADD", "OAP", "PLH", "PCAET", "MJC", "ESAT", "SDE", "SDE35", "BTS", "CM", "ENEDIS", "GRDF",
          "SPA", "UNICEF", "CNFPT", "AFPA", "CAUE", "ADEME", "INSEE", "TEPOS", "SAEM", "SPLA", "CDC", "BPI", "PUP",
          "TA", "EPF", "EPFB", "FIPHFP", "ATSEM", "UEJ", "CTG", "CEJ", "BAFA", "LGV", "TER", "RNCP", "RIPAM", "RPE"}
# Mots dont Mégalis a perdu l'accent ou l'apostrophe, et noms propres : corrections les plus courantes.
CORRECTIONS = {
    "cesson": "Cesson", "sevigne": "Sévigné", "cesson sevigne": "Cesson-Sévigné", "rennes": "Rennes",
    "bretagne": "Bretagne", "metropole": "Métropole", "viasilva": "ViaSilva", "ille": "Ille", "vilaine": "Vilaine",
    "deliberation": "délibération", "deliberations": "délibérations", "electricite": "électricité",
    "energie": "énergie", "energies": "énergies", "equipement": "équipement", "equipements": "équipements",
    "ecole": "école", "ecoles": "écoles", "elementaire": "élémentaire", "evaluation": "évaluation",
    "exercice": "exercice", "creation": "création", "cree": "créé", "creee": "créée", "decision": "décision",
    "modifiee": "modifiée", "attribuee": "attribuée", "attribuees": "attribuées", "renouvelables": "renouvelables",
    "cloture": "clôture", "reseau": "réseau", "reseaux": "réseaux", "securite": "sécurité", "societe": "société",
    "redevance": "redevance", "regie": "régie", "reglement": "règlement", "interieur": "intérieur",
    "proces": "procès", "proces-verbal": "procès-verbal", "periode": "période", "periscolaire": "périscolaire",
    "categorie": "catégorie", "general": "général", "generale": "générale", "generaux": "généraux",
    "communaute": "communauté", "eau": "eau", "annee": "année", "annees": "années", "bilan": "bilan",
    "credits": "crédits", "credit": "crédit", "depenses": "dépenses", "depense": "dépense", "recettes": "recettes",
    "deces": "décès", "elus": "élus", "elu": "élu", "election": "élection", "electoral": "électoral",
    "delegation": "délégation", "delegue": "délégué", "deleguee": "déléguée", "designation": "désignation",
    "deplacement": "déplacement", "deplacements": "déplacements", "agreement": "agrément", "agrement": "agrément",
    "amenagement": "aménagement", "amenagements": "aménagements", "acces": "accès", "adhesion": "adhésion",
    "remuneration": "rémunération", "reseaux": "réseaux", "complementaire": "complémentaire", "sante": "santé",
    "solidarite": "solidarité", "activite": "activité", "activites": "activités", "propriete": "propriété",
    "realisation": "réalisation", "operation": "opération", "operations": "opérations", "prevention": "prévention",
    "tresorerie": "trésorerie", "comptabilite": "comptabilité", "municipalite": "municipalité",
    "evenement": "événement", "evenements": "événements", "theatre": "théâtre", "mediatheque": "médiathèque",
    "aupres": "auprès", "renovation": "rénovation", "transferees": "transférées", "transferee": "transférée",
    "transfere": "transféré", "transferes": "transférés", "precedente": "précédente", "prealable": "préalable",
    "reglementation": "réglementation", "rehabilitation": "réhabilitation", "requalification": "requalification",
    "derogation": "dérogation", "regularisation": "régularisation", "categories": "catégories",
    "a": "à", "maitrise": "maîtrise", "feries": "fériés", "sejours": "séjours", "schema": "schéma",
    "departemental": "départemental", "departementale": "départementale", "procedure": "procédure",
    "mediation": "médiation", "representants": "représentants", "representant": "représentant",
    "rentree": "rentrée", "revision": "révision", "creances": "créances", "eteintes": "éteintes",
    "developpement": "développement", "emphyteotique": "emphytéotique", "eduquer": "éduquer", "traite": "traité",
    "accessibilite": "accessibilité", "unite": "unité", "indemnite": "indemnité", "eglise": "église",
    "evenement": "événement", "etude": "étude", "etudes": "études", "economie": "économie", "interet": "intérêt",
    "entree": "entrée", "etablissement": "établissement", "execution": "exécution", "exoneration": "exonération",
    "ete": "été", "hotel": "hôtel", "allocations": "allocations", "enfance": "enfance", "reunion": "réunion",
    "regional": "régional", "regionale": "régionale", "reserve": "réserve", "repartition": "répartition",
    "resiliation": "résiliation", "retrocession": "rétrocession", "desaffectation": "désaffectation",
    "declassement": "déclassement", "denomination": "dénomination", "dotation": "dotation", "detr": "DETR",
    "elementaires": "élémentaires", "maternelles": "maternelles", "periscolaires": "périscolaires",
    "bourgchevreuil": "Bourgchevreuil", "monniais": "Monniais", "rigourdiere": "Rigourdière", "silva": "Silva",
    "notre-dame": "Notre-Dame", "sevigne": "Sévigné", "hublais": "Hublais", "touche": "touche",
    "carre": "Carré", "pierrins": "Pierrins", "dezerseul": "Dézerseul", "champagne": "Champagne",
}
# Élisions perdues : « DACCORD », « LENTRETIEN ». Seulement devant les mots listés, pour ne pas abîmer « LANCEMENT ».
_ELISIONS = re.compile(
    r"\b([DL])(ACCORD|ACCUEIL|ACCESSIBILITE|ACCOMPAGNEMENT|ACQUISITION|ACTE|ACTION|ACTIVITE|ACTIVITES|ADAPTATION|"
    r"ADHESION|ADMINISTRATION|AGENT|AGENTS|AGGLOMERATION|AIDE|AIRE|AIRES|ALLOCATIONS|AMENAGEMENT|ANIMATION|ANNEE|"
    r"ANNEXE|APPORT|ARCHITECTURE|ARTICLE|ASSOCIATION|ASSURANCE|ATTRIBUTION|AUTORISATION|AVENANT|EAU|ECOLE|"
    r"ECONOMIE|EGLISE|ELECTRICITE|EMPLOI|ENERGIE|ENERGIES|ENFANCE|ENFANT|ENFANTS|ENSEIGNEMENT|ENSEMBLE|"
    r"ENTREE|ENTREPRISE|ENTREPRISES|ENTRETIEN|ENVIRONNEMENT|EPCI|EQUIPEMENT|ESPACE|ESPACES|ETABLISSEMENT|ETAT|"
    r"ETE|ETUDE|ETUDES|EVALUATION|EVENEMENT|EXECUTION|EXERCICE|EXONERATION|EXPLOITATION|EXTENSION|HABITAT|HEURE|"
    r"HEURES|HIVER|HONNEUR|HOTEL|ILLE|IMMEUBLE|IMPLANTATION|INDEMNITE|INFORMATION|INSERTION|INSTALLATION|"
    r"INTERET|INVESTISSEMENT|INVESTISSEMENTS|OBJECTIFS|OBJET|OCCUPATION|OFFRE|OPERATION|OPPOSITION|ORDRE|"
    r"ORGANISATION|ORIENTATION|OUVERTURE|OUVERTURES|OUVRAGE|OUVRAGES|UN|UNE|UNITE|URBANISME|USAGE|UTILISATION)\b")


def _corrige(mot: str) -> str:
    """Mot en minuscules, corrigé par le dictionnaire (sans tenir compte des accents déjà présents)."""
    bas = mot.lower()
    return CORRECTIONS.get(_sans_accents(bas), bas)


def _sans_accents(t: str) -> str:
    import unicodedata
    return "".join(c for c in unicodedata.normalize("NFD", t) if unicodedata.category(c) != "Mn")


def casse_normale(objet: str) -> str:
    """« MODIFICATION DE LA SUBVENTION ATTRIBUEE AU CCAS DE LA VILLE DE CESSON SEVIGNE » ->
    « Modification de la subvention attribuée au CCAS de la ville de Cesson-Sévigné »."""
    texte = _ELISIONS.sub(lambda m: f"{m.group(1)}'{m.group(2)}", re.sub(r"\s+", " ", objet.strip()))
    texte = re.sub(r"\bCESSON[ -]S[EÉ]VIGN[EÉ]\b", "CESSON-SEVIGNE", texte)
    texte = re.sub(r"\bVIA[ -]SILVA\b", "VIASILVA", texte)
    mots = []
    for i, mot in enumerate(re.split(r"(\s+)", texte)):
        if not mot.strip():
            mots.append(mot)
            continue
        mots.append(_mot(mot, mots))
    t = "".join(mots)
    # Références cadastrales : « parcelles be 610 et be 637 » -> « BE 610 et BE 637 ».
    t = _CADASTRE.sub(lambda m: m.group(1).upper() + " ", t)
    return t[:1].upper() + t[1:]


_CADASTRE = re.compile(r"\b(?!(?:de|du|la|le|et|au|en|un|ou|a|n|y)\b)([a-z]{1,2}) (?=\d)")


def _mot(mot: str, precedents: list[str]) -> str:
    # Ponctuation collée (« (CCAS) », « 2026, ») : on traite le cœur du mot.
    m = re.match(r"^([^\wÀ-ÿ']*)([\wÀ-ÿ'.-]+?)([^\wÀ-ÿ']*)$", mot)
    if not m:
        return mot.lower()
    avant, coeur, apres = m.groups()
    if coeur.upper() in SIGLES:
        return avant + coeur.upper() + apres
    if re.search(r"\d", coeur):  # code ou numéro : « SDE35 », « 2026-12 »
        return avant + coeur.upper() + apres
    if "'" in coeur:  # « D'ACCORD » -> « d'accord »
        tete, reste = coeur.split("'", 1)
        return avant + tete.lower() + "'" + _mot(reste, precedents) + apres
    if _sans_accents(coeur.lower()) in CORRECTIONS:
        return avant + _corrige(coeur) + apres
    if "-" in coeur:
        if _sans_accents(coeur.upper()) == "CESSON-SEVIGNE":
            return avant + "Cesson-Sévigné" + apres
        return avant + "-".join(_corrige(p) for p in coeur.split("-")) + apres
    return avant + _corrige(coeur) + apres


def objet_affiche(objet: str) -> str:
    return casse_normale(masquer_particuliers(objet))


# --- Collecteur ---------------------------------------------------------------------------------

def ressources_par_annee(jeu: dict[str, Any]) -> dict[int, str]:
    """« deliberation-2026.csv » -> {2026: identifiant}."""
    res = {}
    for r in jeu.get("resources") or []:
        m = re.fullmatch(r"deliberation-(\d{4})\.csv", (r.get("title") or "").strip())
        if m and r.get("id"):
            res[int(m.group(1))] = r["id"]
    return res


def lire_lignes(client: httpx.Client, ressource: str) -> list[dict[str, Any]]:
    lignes: list[dict[str, Any]] = []
    url: str | None = URL_TABULAIRE.format(ressource)
    params: dict[str, Any] | None = {"COLL_SIRET__contains": SIREN, "page_size": TAILLE_PAGE}
    for _ in range(PAGES_MAX):
        if url is None:
            break
        r = obtenir(client, url, params=params)
        try:
            page = r.json()
        except ValueError as e:
            raise ErreurValidation(f"API tabulaire : réponse non JSON : {e}") from e
        if not isinstance(page, dict) or not isinstance(page.get("data"), list):
            raise ErreurValidation("API tabulaire : champ data absent")
        lignes += page["data"]
        url, params = (page.get("links") or {}).get("next"), None  # l'URL suivante porte déjà les filtres
    return lignes


def seances(lignes: list[dict[str, Any]]) -> list[date]:
    return sorted({date.fromisoformat(l["DELIB_DATE"][:10]) for l in lignes if l.get("DELIB_DATE")}, reverse=True)


class CollecteurDeliberations(Collecteur[DonneesDeliberations]):
    module = "deliberations"
    source = "Mégalis Bretagne, via data.gouv.fr"
    licence = "Licence Ouverte 2.0"
    url_source = URL_JEU
    fraicheur = timedelta(days=1)
    modele_donnees = DonneesDeliberations

    def __init__(self, maintenant: datetime | None = None):
        self._maintenant = maintenant

    def telecharger(self, client: httpx.Client) -> dict[str, Any]:
        r = obtenir(client, URL_JEU_API)
        try:
            jeu = r.json()
        except ValueError as e:
            raise ErreurValidation(f"jeu data.gouv.fr : réponse non JSON : {e}") from e
        par_annee = ressources_par_annee(jeu)
        annee = (self._maintenant or datetime.now(PARIS)).astimezone(PARIS).year
        lignes: list[dict[str, Any]] = []
        if annee in par_annee:
            lignes = lire_lignes(client, par_annee[annee])
        # Début d'année : trop peu de séances, on complète avec l'année précédente.
        if len(seances(lignes)) < SEANCES and annee - 1 in par_annee:
            lignes += lire_lignes(client, par_annee[annee - 1])
        return {"ressources": par_annee, "lignes": lignes}

    def valider(self, brut: dict[str, Any]) -> None:
        if not brut.get("ressources"):
            raise ErreurValidation("aucun fichier « deliberation-AAAA.csv » dans le jeu : a-t-il changé ?")
        lignes = brut.get("lignes") or []
        if not lignes:
            raise ErreurValidation("aucune délibération de Cesson-Sévigné : filtre ou format changé ?")
        manquants = {"DELIB_ID", "DELIB_DATE", "DELIB_OBJET"} - set(lignes[0])
        if manquants:
            raise ErreurValidation(f"colonnes absentes : {sorted(manquants)}")

    def convertir(self, brut: dict[str, Any], maintenant: datetime) -> DonneesDeliberations:
        dates = seances(brut["lignes"])[:SEANCES]
        res = []
        for jour in dates:
            vues: dict[str, Deliberation] = {}
            for l in brut["lignes"]:
                if not l.get("DELIB_DATE") or date.fromisoformat(l["DELIB_DATE"][:10]) != jour:
                    continue
                numero = str(l["DELIB_ID"]).strip()
                url = (l.get("DELIB_URL") or "").strip()
                vues[numero] = Deliberation(numero=numero, objet=objet_affiche(l.get("DELIB_OBJET") or ""),
                                            matiere=(l.get("DELIB_MATIERE_NOM") or "").strip() or None,
                                            url_pdf=url if url.startswith("https://") else None)
            res.append(Seance(date=jour, deliberations=sorted(vues.values(), key=lambda d: d.numero)))
        return DonneesDeliberations(seances=res, url_jeu=URL_JEU)
