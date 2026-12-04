"""Travaux et fermetures de rues à Cesson-Sévigné, dans les 30 prochains jours.

Source : « Travaux de voirie impactant la circulation automobile sur Rennes Métropole pour les 30 prochains jours »
(data.rennesmetropole.fr, mis à jour chaque soir par les services de la voirie, le même contenu que
travaux.rennesmetropole.fr). Un enregistrement par mesure (circulation interdite, stationnement interdit, voie
rétrécie…) : les mesures d'un même chantier (même lieu, même nature, mêmes dates) sont réunies en un seul chantier,
avec la gêne la plus forte annoncée par la Métropole.
"""

from __future__ import annotations

import re
from datetime import date, datetime, timedelta
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation
from ..commun.horaires import PARIS
from ..commun.modele import Modele
from ..commun.rennes_metropole import obtenir_rennes

URL = "https://data.rennesmetropole.fr/api/explore/v2.1/catalog/datasets/travaux_30_jours/exports/json"
CHAMPS = "id_evt,commune,localisation,date_deb,date_fin,type,libelle,niv_perturbation,date_maj,geo_point_2d"
INSEE = "35051"

# Gêne annoncée par la Métropole, de la plus faible à la plus forte.
GENES = ["nulle", "limitee", "difficile", "a_eviter"]
NIVEAUX = {"Impact nul": "nulle", "Impact limité": "limitee", "Travaux de nuit": "limitee",
           "Circulation difficile": "difficile", "Secteur à éviter": "a_eviter"}

# Mesures, de la plus contraignante à la moins contraignante. Les mesures internes au service (« MESURE DVPNO… »,
# « Mesure libre circulation ») ne disent rien à l'automobiliste : elles ne sont pas reprises.
MESURES = [
    ("Circulation interdite", "Circulation interdite"),
    ("Fermeture sens", "Fermée dans un sens"),
    ("Mise en impasse", "Mise en impasse"),
    ("Sens interdit", "Sens unique"),
    ("Circulation alternée", "Circulation alternée"),
    ("Neutralisation de voie", "Voie neutralisée"),
    ("Rétrécissement", "Voie rétrécie"),
    ("Interdiction de tourner", "Interdiction de tourner"),
    ("Interdiction de stationnement", "Stationnement interdit"),
]
FERMETURES = {"Circulation interdite", "Fermée dans un sens", "Mise en impasse"}


class Chantier(Modele):
    id: int
    lieu: str  # « Rue du Taillis », « Rue de Rennes, Allée Lancelot du Lac… »
    nature: str | None = None  # « Travaux sur réseaux ou ouvrages électriques »
    mesures: list[str]  # de la plus contraignante à la moins contraignante
    fermeture: bool  # circulation interdite (au moins en partie) avec une gêne annoncée : la rue est barrée
    gene: str  # nulle, limitee, difficile, a_eviter
    nuit: bool = False
    debut: date
    fin: date  # inclus
    lat: float | None = None
    lon: float | None = None


class DonneesTravaux(Modele):
    chantiers: list[Chantier]  # en cours d'abord (gêne décroissante), puis à venir (par date de début)


def mesure(type_: str | None) -> str | None:
    for debut, libelle in MESURES:
        if (type_ or "").startswith(debut):
            return libelle
    return None


def nature(libelle: str | None) -> str | None:
    """« de renouvellement du réseau de gaz » → « Travaux de renouvellement du réseau de gaz »."""
    t = re.sub(r"\s+", " ", libelle or "").strip()
    # Les entreprises intervenantes alourdissent la ligne sans renseigner le passant.
    t = re.sub(r",? (?:pour le compte de|par les entreprises?) .*$", "", t, flags=re.I).strip(" ,")
    t = t.replace("réseaux ou ouvrages", "réseaux")
    if not t:
        return None
    if re.match(r"(de|du|des|sur|pour)\b|d'|la réalisation", t, flags=re.I):
        return "Travaux " + t[0].lower() + t[1:]
    return t[0].upper() + t[1:]


def lieu(localisation: str | None) -> str:
    t = re.sub(r"\s+", " ", localisation or "").strip()
    return re.sub(r"\s*,\s*", ", ", t) or "Lieu non précisé"


def jour(valeur: str) -> date:
    # La Métropole publie des dates (« 2026-12-09T00:00:00+00:00 ») : le jour annoncé est celui de la chaîne.
    return date.fromisoformat(valeur[:10])


class CollecteurTravaux(Collecteur[DonneesTravaux]):
    module = "travaux"
    source = "Rennes Métropole, travaux de voirie (30 jours)"
    licence = "Licence ODbL"
    url_source = "https://travaux.rennesmetropole.fr/"
    fraicheur = timedelta(hours=18)  # publiés chaque soir, collectés trois fois par jour
    modele_donnees = DonneesTravaux

    def telecharger(self, client: httpx.Client) -> Any:
        r = obtenir_rennes(client, URL, params={"select": CHAMPS})
        try:
            return r.json()
        except ValueError as e:
            raise ErreurValidation(f"réponse non JSON : {e}") from e

    def valider(self, brut: Any) -> None:
        if not isinstance(brut, list):
            raise ErreurValidation("liste d'enregistrements attendue")
        # Toute la métropole compte des centaines de mesures : une liste vide est une panne, pas une trêve.
        if len(brut) < 20:
            raise ErreurValidation(f"seulement {len(brut)} mesures dans la métropole")
        if any(not isinstance(r, dict) or "date_deb" not in r or "date_fin" not in r for r in brut):
            raise ErreurValidation("mesure sans dates")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesTravaux:
        aujourd_hui = maintenant.astimezone(PARIS).date()
        groupes: dict[tuple, list[dict]] = {}
        for r in brut:
            if INSEE not in (r.get("commune") or "") or not r.get("date_deb") or not r.get("date_fin"):
                continue
            if jour(r["date_fin"]) < aujourd_hui:
                continue
            cle = (lieu(r.get("localisation")), nature(r.get("libelle")), r["date_deb"][:10], r["date_fin"][:10])
            groupes.setdefault(cle, []).append(r)

        chantiers = []
        for (le_lieu, la_nature, _, _), mesures in groupes.items():
            noms = {m for m in (mesure(r.get("type")) for r in mesures) if m}
            if not noms:
                continue
            ordre = [libelle for _, libelle in MESURES if libelle in noms]
            gene = max((NIVEAUX.get(r.get("niv_perturbation") or "", "nulle") for r in mesures), key=GENES.index)
            point = next((r["geo_point_2d"] for r in mesures if r.get("geo_point_2d")), None) or {}
            chantiers.append(Chantier(
                id=min(int(r["id_evt"]) for r in mesures),
                lieu=le_lieu,
                nature=la_nature,
                mesures=ordre,
                # Une fermeture « sans impact » (voie de bus, bretelle de chantier) ne barre pas la rue aux habitants.
                fermeture=any(m in FERMETURES for m in ordre) and gene != "nulle",
                gene=gene,
                nuit=any(r.get("niv_perturbation") == "Travaux de nuit" for r in mesures),
                debut=jour(mesures[0]["date_deb"]),
                fin=jour(mesures[0]["date_fin"]),
                lat=round(point["lat"], 5) if "lat" in point else None,
                lon=round(point["lon"], 5) if "lon" in point else None,
            ))

        def tri(c: Chantier):
            en_cours = c.debut <= aujourd_hui
            return (not en_cours, -GENES.index(c.gene) if en_cours else 0, -c.fermeture, c.debut, c.fin, c.lieu)

        return DonneesTravaux(chantiers=sorted(chantiers, key=tri))
