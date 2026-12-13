"""Maladies virales de l'hiver (nom affiché dans l'app ; « épidémies » reste le nom du module) : grippe et Covid-19 autour de Cesson (Santé publique France, portail Odissé).

Trois séries hebdomadaires, lues sur l'API Opendatasoft d'Odissé (sans clé, Licence Ouverte 2.0) :

- Grippe : part des passages aux urgences pour grippe ou syndrome grippal en Ille-et-Vilaine, tous âges
  (réseau OSCOUR®), pour 100 000 passages. Jeu `grippe-passages-aux-urgences-et-actes-sos-medecins-departement`.
- Covid-19 : même indicateur pour le Covid-19, en Ille-et-Vilaine. Jeu
  `covid-19-passages-aux-urgences-et-actes-sos-medecins-departement`.
- Covid-19 dans les eaux usées de Rennes (SUM'eau) : ratio entre la concentration de SARS-CoV-2 et celle de l'azote
  ammoniacal, lissé par Santé publique France ; sans unité parlante, environ quatre semaines de retard. Jeu
  `sum-eau-indicateurs`, colonne `rennes`. Affiché en complément du Covid-19, sans notification.

Pour chaque série, on publie une synthèse plutôt que les données brutes :

- valeur clé : la dernière semaine publiée ;
- tendance (en hausse, stable, en baisse) : moyenne des deux dernières semaines comparée aux deux précédentes.
  Une semaine contre la précédente « saute » trop hors épidémie (petits effectifs) : on lisse sur deux semaines.
  Écart de plus de SEUIL_TENDANCE (10 %) dans un sens ou dans l'autre, sinon stable ;
- niveau (faible, modéré, élevé, très élevé) : la valeur de la dernière semaine comparée aux percentiles P50, P75 et
  P90 de toutes les semaines des saisons précédentes de la même série (interpolation linéaire, comme
  `statistics.quantiles(method="inclusive")`). Sous P50 : faible ; de P50 à P75 : modéré ; de P75 à P90 : élevé ;
  au-delà de P90 : très élevé. Chaque série est comparée à son propre passé, jamais à une autre maladie ;
- la saison en cours (depuis le 1er septembre) pour la courbe, et la même semaine de la saison précédente.

Données hebdomadaires mises à jour le mercredi : une collecte par jour suffit.
"""

from __future__ import annotations

from datetime import date, datetime, timedelta
from enum import StrEnum
from typing import Any
from zoneinfo import ZoneInfo

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation, obtenir
from ..commun.modele import Modele, Tendance

BASE = "https://odisse.santepubliquefrance.fr/api/explore/v2.1/catalog/datasets"
PAGE_JEU = "https://odisse.santepubliquefrance.fr/explore/dataset/{}/information/"
JEU_GRIPPE = "grippe-passages-aux-urgences-et-actes-sos-medecins-departement"
JEU_COVID = "covid-19-passages-aux-urgences-et-actes-sos-medecins-departement"
JEU_EAUX_USEES = "sum-eau-indicateurs"
DEPARTEMENT = "35"
STATION = "rennes"
PARIS = ZoneInfo("Europe/Paris")

SEUIL_TENDANCE = 0.10  # ±10 % entre les deux dernières semaines et les deux précédentes
PERCENTILES = (50, 75, 90)  # bornes des niveaux modéré, élevé et très élevé
HISTORIQUE_MIN = 26  # semaines passées nécessaires pour parler de niveau (une demi-année)
DEBUT_SAISON = (9, 1)  # 1er septembre : début de la saison des virus de l'hiver


class Niveau(StrEnum):
    FAIBLE = "faible"
    MODERE = "modere"
    ELEVE = "eleve"
    TRES_ELEVE = "tres_eleve"
    INCONNU = "inconnu"  # historique trop court


class Point(Modele):
    semaine: str  # « 2026-S49 »
    debut: date  # lundi de la semaine
    valeur: float


class Indicateur(Modele):
    id: str  # « grippe », « covid », « covid_eaux_usees »
    maladie: str  # « Grippe », « Covid-19 »
    titre: str  # ce que mesure la série, en une ligne
    explication: str  # une phrase pour la vue détaillée
    zone: str  # « Ille-et-Vilaine », « Rennes »
    unite: str
    pour_cent_mille: bool  # valeur exprimée pour 100 000 passages : l'app peut l'écrire en pourcentage
    url_source: str  # page du jeu sur Odissé
    semaine: str
    debut_semaine: date
    valeur: float
    tendance: Tendance
    variation: float | None = None  # écart relatif lissé, 0.25 = +25 %
    niveau: Niveau
    seuils: list[float] = []  # P50, P75, P90 de l'historique
    meme_semaine_saison_precedente: float | None = None
    saison: list[Point]  # depuis le 1er septembre, par semaine croissante
    notifiable: bool  # les alertes portent sur les urgences, pas sur les eaux usées


class DonneesEpidemies(Modele):
    indicateurs: list[Indicateur]


# --- Calculs (purs, testés) --------------------------------------------------------------------

def tendance(valeurs: list[float], seuil: float = SEUIL_TENDANCE) -> tuple[Tendance, float | None]:
    """Moyenne des deux dernières valeurs contre les deux précédentes. Moins de quatre valeurs : inconnue."""
    if len(valeurs) < 4:
        return Tendance.INCONNUE, None
    recent = (valeurs[-1] + valeurs[-2]) / 2
    avant = (valeurs[-3] + valeurs[-4]) / 2
    if avant <= 0:
        return (Tendance.HAUSSE, None) if recent > 0 else (Tendance.STABLE, None)
    ecart = round(recent / avant - 1, 6)  # 110 / 100 - 1 vaut 0,1000000000000001 en flottant
    if ecart > seuil:
        return Tendance.HAUSSE, ecart
    if ecart < -seuil:
        return Tendance.BAISSE, ecart
    return Tendance.STABLE, ecart


def percentile(valeurs: list[float], p: float) -> float:
    """Percentile par interpolation linéaire entre les valeurs triées (P0 = minimum, P100 = maximum)."""
    if not valeurs:
        raise ValueError("percentile d'une liste vide")
    v = sorted(valeurs)
    rang = (len(v) - 1) * p / 100
    bas = int(rang)
    haut = min(bas + 1, len(v) - 1)
    return v[bas] + (v[haut] - v[bas]) * (rang - bas)


def niveau(valeur: float, historique: list[float]) -> tuple[Niveau, list[float]]:
    """Classe [valeur] par rapport aux percentiles P50, P75, P90 de [historique]."""
    if len(historique) < HISTORIQUE_MIN:
        return Niveau.INCONNU, []
    p50, p75, p90 = (percentile(historique, p) for p in PERCENTILES)
    if valeur > p90:
        n = Niveau.TRES_ELEVE
    elif valeur > p75:
        n = Niveau.ELEVE
    elif valeur > p50:
        n = Niveau.MODERE
    else:
        n = Niveau.FAIBLE
    return n, [round(p50, 2), round(p75, 2), round(p90, 2)]


def debut_saison(jour: date) -> date:
    """1er septembre de la saison qui contient [jour] (le 15 janvier 2027 est dans la saison 2026-2027)."""
    annee = jour.year if (jour.month, jour.day) >= DEBUT_SAISON else jour.year - 1
    return date(annee, *DEBUT_SAISON)


def lire_points(lignes: list[dict[str, Any]], champ: str) -> list[Point]:
    """Lignes Odissé -> points triés, sans les semaines vides ni les doublons."""
    points: dict[str, Point] = {}
    for l in lignes:
        v = l.get(champ)
        if v is None or not l.get("semaine") or not l.get("date_complet"):
            continue
        points[l["semaine"]] = Point(semaine=l["semaine"], debut=date.fromisoformat(l["date_complet"]),
                                     valeur=round(float(v), 2))
    return sorted(points.values(), key=lambda p: p.debut)


def synthese(points: list[Point], historique_depuis: date | None = None, **description: Any) -> Indicateur:
    """[historique_depuis] : début de l'historique servant aux niveaux (les seuils), s'il ne faut pas tout prendre."""
    dernier = points[-1]
    saison = debut_saison(dernier.debut)
    passe = [p.valeur for p in points if p.debut < saison and (historique_depuis is None or p.debut >= historique_depuis)]
    t, variation = tendance([p.valeur for p in points])
    n, seuils = niveau(dernier.valeur, passe)
    # Même semaine de la saison précédente : le point le plus proche d'un an plus tôt (à trois jours près).
    il_y_a_un_an = dernier.debut - timedelta(weeks=52)
    precedente = next((p.valeur for p in points if abs((p.debut - il_y_a_un_an).days) <= 3), None)
    return Indicateur(
        semaine=dernier.semaine, debut_semaine=dernier.debut, valeur=dernier.valeur, tendance=t,
        variation=round(variation, 3) if variation is not None else None, niveau=n, seuils=seuils,
        meme_semaine_saison_precedente=precedente, saison=[p for p in points if p.debut >= saison], **description)


# --- Collecteur ---------------------------------------------------------------------------------

def _export(client: httpx.Client, jeu: str, select: str, where: str | None) -> list[dict[str, Any]]:
    params = {"select": select, "order_by": "semaine"}
    if where:
        params["where"] = where
    r = obtenir(client, f"{BASE}/{jeu}/exports/json", params=params)
    try:
        lignes = r.json()
    except ValueError as e:
        raise ErreurValidation(f"{jeu} : réponse non JSON : {e}") from e
    if not isinstance(lignes, list):
        raise ErreurValidation(f"{jeu} : liste attendue")
    return lignes


URGENCES = f'dep="{DEPARTEMENT}" and sursaud_cl_age_gene="Tous âges"'

# Covid-19 : niveaux calculés sur l'historique depuis 2023 seulement. Les vagues de la pandémie (2021-2022) placeraient
# les seuils si haut que le niveau « très élevé » ne serait presque jamais atteint (décision du 13/12/2026).
HISTORIQUE_COVID = date(2023, 1, 1)


class CollecteurEpidemies(Collecteur[DonneesEpidemies]):
    module = "epidemies"
    source = "Santé publique France (Odissé) : OSCOUR® et SUM'eau"
    licence = "Licence Ouverte 2.0"
    url_source = "https://odisse.santepubliquefrance.fr/"
    fraicheur = timedelta(days=1)
    modele_donnees = DonneesEpidemies

    def telecharger(self, client: httpx.Client) -> dict[str, list[dict[str, Any]]]:
        return {
            "grippe": _export(client, JEU_GRIPPE, "semaine,date_complet,taux_passages_grippe_sau", URGENCES),
            "covid": _export(client, JEU_COVID, "semaine,date_complet,taux_passages_covid_sau", URGENCES),
            "eaux_usees": _export(client, JEU_EAUX_USEES, f"semaine,date_complet,{STATION}", None),
        }

    def valider(self, brut: dict[str, list[dict[str, Any]]]) -> None:
        for cle, champ in (("grippe", "taux_passages_grippe_sau"), ("covid", "taux_passages_covid_sau"),
                           ("eaux_usees", STATION)):
            lignes = brut.get(cle) or []
            if len(lignes) < HISTORIQUE_MIN:
                raise ErreurValidation(f"{cle} : {len(lignes)} semaines seulement, la source a-t-elle changé ?")
            if not any(l.get(champ) is not None for l in lignes[-8:]):
                raise ErreurValidation(f"{cle} : champ {champ} vide sur les dernières semaines")

    def convertir(self, brut: dict[str, list[dict[str, Any]]], maintenant: datetime) -> DonneesEpidemies:
        urgences = "pour 100 000 passages aux urgences"
        return DonneesEpidemies(indicateurs=[
            synthese(lire_points(brut["grippe"], "taux_passages_grippe_sau"),
                     id="grippe", maladie="Grippe", titre="Passages aux urgences pour grippe",
                     explication="Part des passages aux urgences d'Ille-et-Vilaine dus à la grippe ou à un syndrome "
                                 "grippal, tous âges (réseau OSCOUR®). Elle monte nettement pendant les vagues de grippe de l'hiver.",
                     zone="Ille-et-Vilaine", unite=urgences, pour_cent_mille=True,
                     url_source=PAGE_JEU.format(JEU_GRIPPE), notifiable=True),
            synthese(lire_points(brut["covid"], "taux_passages_covid_sau"), historique_depuis=HISTORIQUE_COVID,
                     id="covid", maladie="Covid-19", titre="Passages aux urgences pour Covid-19",
                     explication="Part des passages aux urgences d'Ille-et-Vilaine dus au Covid-19, tous âges "
                                 "(réseau OSCOUR®).",
                     zone="Ille-et-Vilaine", unite=urgences, pour_cent_mille=True,
                     url_source=PAGE_JEU.format(JEU_COVID), notifiable=True),
            synthese(lire_points(brut["eaux_usees"], STATION), historique_depuis=HISTORIQUE_COVID,
                     id="covid_eaux_usees", maladie="Covid-19", titre="Virus du Covid-19 dans les eaux usées",
                     explication="Quantité de virus du Covid-19 mesurée à la station d'épuration de Rennes, rapportée "
                                 "à l'azote des eaux usées et lissée (SUM'eau). Elle suit la circulation du virus, "
                                 "malades sans symptômes compris, avec environ quatre semaines de décalage.",
                     zone="Rennes", unite="indicateur SUM'eau (sans unité)", pour_cent_mille=False,
                     url_source=PAGE_JEU.format(JEU_EAUX_USEES), notifiable=False),
        ])
