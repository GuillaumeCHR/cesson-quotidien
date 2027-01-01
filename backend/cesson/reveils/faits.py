"""Quand réveiller les iPhone : les « faits » qui peuvent déclencher une alerte, lus dans les fichiers publiés.

Un fait est une courte chaîne (« vigilance|2026-12-24|1|orange »). On réveille quand un fait nouveau apparaît, jamais
quand il disparaît. Les seuils retenus sont les plus bas que l'app propose : c'est elle qui applique ceux de chacun.
"""

from __future__ import annotations

import json
import logging
from datetime import date, datetime, time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

from pydantic import BaseModel

log = logging.getLogger(__name__)
PARIS = ZoneInfo("Europe/Paris")

SEUIL_AIR = 3  # indice ATMO « dégradé », pollens « modéré »
CODE_AIR_MAX = 6  # au-delà : indice indisponible ou événement
RETARD_MIN = 5

# iOS limite les réveils silencieux à quelques-uns par heure : ceux de trop seraient perdus.
ECART = timedelta(minutes=15)
OUVERTURE, FERMETURE = time(5, 0), time(22, 45)
# Prévisions fraîches pour la « Météo du matin » : avant la première heure proposée (6 h), et la veille au soir.
REGULIERS = (time(5, 35), time(21, 5))
RETARD_REGULIER = timedelta(hours=1)


class Memoire(BaseModel):
    """Ce que les iPhone savent déjà."""
    faits: list[str] = []
    dernier_envoi: datetime | None = None


def _module(public: Path, nom: str) -> dict:
    try:
        return json.loads((public / f"{nom}.json").read_text(encoding="utf-8"))["donnees"]
    except (OSError, ValueError, KeyError):
        return {}  # module absent ou illisible : rien à signaler de ce côté


def _vigilance(d: dict, jour: date) -> set[str]:
    return {f"vigilance|{datetime.fromisoformat(j['debut']).astimezone(PARIS).date()}|{p['id']}|{p['couleur']}"
            for j in d.get("jours", []) for p in j["phenomenes"]
            if datetime.fromisoformat(j["fin"]).astimezone(PARIS).date() >= jour}


def _indices(nom: str, d: dict, jour: date) -> set[str]:
    return {f"{nom}|{j['date']}|{j['code']}{'|alerte' if j.get('alerte') else ''}"
            for j in d.get("jours", [])
            if date.fromisoformat(j["date"]) >= jour and (SEUIL_AIR <= j["code"] <= CODE_AIR_MAX or j.get("alerte"))}


def _episodes(d: dict, jour: date) -> set[str]:
    return {f"episode|{j['date']}|{j['etat']}" for j in d.get("jours", [])
            if date.fromisoformat(j["date"]) >= jour and j["etat"] != "aucun"}


def _epidemies(d: dict) -> set[str]:
    return {f"epidemie|{i['id']}|{i['niveau']}" for i in d.get("indicateurs", []) if i["niveau"] in ("eleve", "tres_eleve")}


def _trains(d: dict) -> set[str]:
    faits = {f"grille|{c['a_partir_du']}|{c['direction']}|{c['avant']}|{c.get('apres')}" for c in d.get("changements", [])}
    faits |= {f"perturbation|{p['episode']}" for p in d.get("perturbations", []) if p.get("episode")}
    for t in d.get("departs", []):
        base = f"train|{t['heure_theorique']}|{t['direction']}"
        if t["statut"] == "supprime":
            faits.add(f"{base}|supprime")
        elif (t.get("retard_min") or 0) >= RETARD_MIN:
            # L'app ne prévient de nouveau que si le retard grandit d'au moins 5 min : même pas ici.
            faits.add(f"{base}|{t['retard_min'] // RETARD_MIN * RETARD_MIN}")
    return faits


def _spectacles(d: dict) -> set[str]:
    return {f"spectacle|{e['id']}|{e['statut']}" for e in d.get("evenements", []) if e.get("statut")}


def faits(public: Path, maintenant: datetime) -> set[str]:
    jour = maintenant.astimezone(PARIS).date()
    lecteurs = {
        "vigilance_meteo": lambda d: _vigilance(d, jour),
        "qualite_air": lambda d: _indices("air", d, jour),
        "pollens": lambda d: _indices("pollens", d, jour),
        "episodes_pollution": lambda d: _episodes(d, jour),
        "epidemies": _epidemies,
        "trains": _trains,
        "agenda": _spectacles,
    }
    tous: set[str] = set()
    for nom, lire in lecteurs.items():
        try:
            tous |= lire(_module(public, nom))
        except (KeyError, TypeError, ValueError) as e:
            log.warning("réveils : %s illisible (%r)", nom, e)  # un module abîmé ne prive pas des autres alertes
    return tous


def faut_reveiller(actuels: set[str], memoire: Memoire, maintenant: datetime) -> bool:
    ici = maintenant.astimezone(PARIS)
    if not OUVERTURE <= ici.time() <= FERMETURE:
        return False  # rien la nuit : le fait nouveau attend le matin
    dernier = memoire.dernier_envoi
    if dernier is not None and maintenant - dernier < ECART:
        return False
    if actuels - set(memoire.faits):
        return True
    for heure in REGULIERS:
        prevu = datetime.combine(ici.date(), heure, PARIS)
        if prevu <= ici < prevu + RETARD_REGULIER and (dernier is None or dernier < prevu):
            return True
    return False
