"""Balades à pied et à vélo, à Cesson-Sévigné et tout près.

La liste est choisie à la main (`saisie/balades.yaml`) : nom, départ, distance annoncée, page officielle. Les tracés
viennent d'OpenStreetMap (relations « route », ODbL), en une requête Overpass ; ceux des petits parcours de la Ville, absents
d'OpenStreetMap, de `saisie/balades_traces.json` (reportés sur ses chemins d'après les plans de la Ville). Un tracé trop différent de la distance
annoncée (relation cassée, coupée ou redessinée) fait échouer la collecte : la version précédente reste en ligne et le
tableau de santé le signale.

La durée est celle de la Ville, sinon calculée sans pause : 4 km/h à pied, 12 km/h à vélo.
"""

from __future__ import annotations

import json
import math
from datetime import date, datetime, timedelta
from enum import StrEnum
from pathlib import Path
from typing import Any

import httpx
import yaml

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.modele import Coord, Lieu, Modele
from .pharmacies import DELAI_OVERPASS, OVERPASS

SAISIE = Path(__file__).resolve().parents[2] / "saisie" / "balades.yaml"
CHAMPS = {"id", "nom", "mode", "commune", "longueur_km", "duree_min", "depart", "osm", "description", "balisage", "lien"}
ECART_MAX = 0.15  # entre la longueur du tracé et la distance annoncée
ECART_POINT_M = 4  # simplification du tracé : moins que la largeur d'un chemin et la précision d'un GPS

Point = tuple[float, float]  # (latitude, longitude)


class Mode(StrEnum):
    PIED = "pied"
    VELO = "velo"


VITESSE_KMH = {Mode.PIED: 4, Mode.VELO: 12}


class Balade(Modele):
    id: str
    nom: str
    mode: Mode
    commune: str | None = None  # absente : Cesson-Sévigné
    longueur_km: float
    duree_min: int  # sans pause, à 5 minutes près
    depart: Lieu
    description: str | None = None
    balisage: str | None = None  # « Jaune »
    lien: str | None = None  # page ou dépliant officiel
    traces: list[list[Point]] = []  # vide : seuls le départ et la distance sont connus
    trace_maj: date | None = None  # dernière modification dans OpenStreetMap


class DonneesBalades(Modele):
    balades: list[Balade]


def metres(a: Point, b: Point) -> float:
    return math.hypot((b[1] - a[1]) * 111_320 * math.cos(math.radians(a[0])), (b[0] - a[0]) * 110_540)


def longueur_km(traces: list[list[Point]]) -> float:
    return sum(metres(a, b) for t in traces for a, b in zip(t, t[1:])) / 1000


def chainer(troncons: list[list[Point]]) -> list[list[Point]]:
    """Met bout à bout, dans l'ordre, les tronçons qui se touchent (retournés au besoin) : un tracé se suit, un tas de rues non."""
    chaines: list[list[Point]] = []
    for t in troncons:
        c = chaines[-1] if chaines else None
        if c is None:
            chaines.append(list(t))
        elif t[0] == c[-1]:
            c += t[1:]
        elif t[-1] == c[-1]:
            c += t[-2::-1]
        elif len(chaines) and t[0] == c[0]:  # premier tronçon dessiné à l'envers
            c.reverse()
            c += t[1:]
        elif t[-1] == c[0]:
            c.reverse()
            c += t[-2::-1]
        else:
            chaines.append(list(t))
    return chaines


def simplifier(trace: list[Point], ecart: float = ECART_POINT_M) -> list[Point]:
    """Douglas-Peucker : retire les points à moins de [ecart] mètres de la ligne simplifiée."""
    if len(trace) < 3:
        return trace
    garder = {0, len(trace) - 1}
    pile = [(0, len(trace) - 1)]
    while pile:
        i, j = pile.pop()
        a, b = trace[i], trace[j]
        kx = 111_320 * math.cos(math.radians(a[0]))
        bx, by = (b[1] - a[1]) * kx, (b[0] - a[0]) * 110_540
        n2 = bx * bx + by * by
        pire, ou = 0.0, None
        for m in range(i + 1, j):
            px, py = (trace[m][1] - a[1]) * kx, (trace[m][0] - a[0]) * 110_540
            t = max(0.0, min(1.0, (px * bx + py * by) / n2)) if n2 else 0.0
            d = math.hypot(px - t * bx, py - t * by)
            if d > pire:
                pire, ou = d, m
        if ou is not None and pire > ecart:
            garder.add(ou)
            pile += [(i, ou), (ou, j)]
    return [trace[i] for i in sorted(garder)]


def traces_osm(relation: dict[str, Any]) -> list[list[Point]]:
    troncons = []
    for m in relation.get("members") or []:
        points = [(p["lat"], p["lon"]) for p in m.get("geometry") or [] if p]
        if m.get("type") == "way" and len(points) >= 2:
            troncons.append(points)
    return chainer(troncons)


def traces_de(b: dict[str, Any], relations: dict[int, dict[str, Any]], saisis: dict[str, list[Any]]) -> list[list[Point]]:
    if b.get("osm"):
        return traces_osm(relations[b["osm"]])
    return [[(lat, lon) for lat, lon in saisis[b["id"]]]] if b["id"] in saisis else []


class CollecteurBalades(Collecteur[DonneesBalades]):
    module = "balades"
    source = "OpenStreetMap (tracés) et Ville de Cesson-Sévigné (parcours)"
    licence = "ODbL"
    url_source = "https://www.openstreetmap.org/"
    fraicheur = timedelta(days=7)
    modele_donnees = DonneesBalades

    def __init__(self, chemin: Path = SAISIE) -> None:
        self.chemin = chemin

    def telecharger(self, client: httpx.Client) -> Any:
        try:
            saisie = yaml.safe_load(self.chemin.read_text(encoding="utf-8"))
            saisis = json.loads(self.chemin.with_name("balades_traces.json").read_text(encoding="utf-8"))
            ids = [str(int(b["osm"])) for b in saisie["balades"] if b.get("osm")]
        except (OSError, yaml.YAMLError, KeyError, TypeError, ValueError) as e:
            raise ErreurValidation(f"saisie des balades illisible : {e}") from e
        requete = f"[out:json][timeout:60];relation(id:{','.join(ids)});out meta geom;"
        erreurs = []
        for serveur in OVERPASS:
            try:
                osm = obtenir(client, serveur, params={"data": requete}, delai=DELAI_OVERPASS).json()
                return {"saisie": saisie, "traces": saisis, "osm": osm}
            except (ErreurSource, ValueError) as e:
                erreurs.append(f"{serveur} : {e}")
        raise ErreurSource(" ; ".join(erreurs))

    def valider(self, brut: Any) -> None:
        elements = brut["osm"].get("elements") if isinstance(brut["osm"], dict) else None
        if not isinstance(elements, list):
            raise ErreurValidation("champ « elements » absent")
        relations = {e.get("id"): e for e in elements if e.get("type") == "relation"}
        ids = set()
        for b in brut["saisie"]["balades"]:
            nom = b.get("id", "?")
            if inconnus := set(b) - CHAMPS:
                raise ErreurValidation(f"{nom} : champs inconnus {sorted(inconnus)}")
            if nom in ids:
                raise ErreurValidation(f"{nom} : identifiant en double")
            ids.add(nom)
            if not all(b.get(k) for k in ("id", "nom", "mode", "longueur_km", "depart")):
                raise ErreurValidation(f"{nom} : balade incomplète")
            if b.get("osm") and b["osm"] not in relations:
                raise ErreurValidation(f"{nom} : relation {b['osm']} absente d'OpenStreetMap")
            traces = traces_de(b, relations, brut["traces"])
            km = longueur_km(traces)
            if traces and abs(km - b["longueur_km"]) > ECART_MAX * b["longueur_km"]:
                raise ErreurValidation(f"{nom} : tracé de {km:.1f} km pour {b['longueur_km']} km annoncés")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesBalades:
        relations = {e["id"]: e for e in brut["osm"]["elements"] if e.get("type") == "relation"}
        balades = []
        for b in brut["saisie"]["balades"]:
            mode, d = Mode(b["mode"]), b["depart"]
            r = relations.get(b.get("osm"))
            traces = [[(round(lat, 5), round(lon, 5)) for lat, lon in simplifier(t)] for t in traces_de(b, relations, brut["traces"])]
            balades.append(Balade(
                **{k: b.get(k) for k in ("id", "nom", "commune", "longueur_km", "description", "balisage", "lien")},
                mode=mode, duree_min=b.get("duree_min") or max(5, 5 * round(60 * b["longueur_km"] / VITESSE_KMH[mode] / 5)),
                depart=Lieu(id=f"balade:{b['id']}", nom=d["nom"], type="depart_balade", coord=Coord(lat=d["lat"], lon=d["lon"])),
                traces=traces,
                trace_maj=date.fromisoformat(r["timestamp"][:10]) if r else brut["saisie"]["verifie_le"] if traces else None))
        return DonneesBalades(balades=balades)

    def valide_jusqu_a(self, donnees: DonneesBalades, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=60)  # un sentier ne bouge guère : utile même si Overpass tombe longtemps
