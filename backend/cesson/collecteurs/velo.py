"""À vélo à Cesson-Sévigné : parkings vélos, stations de gonflage et aménagements cyclables (Rennes Métropole).

Trois jeux de données de data.rennesmetropole.fr, tenus par la Métropole, sous ODbL. Données qui bougent peu : une
collecte par semaine, trois appels. Les stations de gonflage sont prises jusqu'à 3 km du centre, car les plus proches
de l'ouest de la commune sont sur le campus de Beaulieu, à Rennes. Les pistes couvrent toute l'emprise de la carte
(ui/Carte.kt), Cesson et ses voisines jusqu'au bord, pour suivre un trajet au-delà de la commune.
"""

from __future__ import annotations

import math
import re
from datetime import datetime, timedelta
from enum import StrEnum
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation
from ..commun.modele import Coord, Lieu, Modele
from ..commun.rennes_metropole import obtenir_rennes

BASE = "https://data.rennesmetropole.fr/api/explore/v2.1/catalog/datasets"
PARKINGS = "parkings_velos_sur_rennes_metropole"
GONFLAGE = "stations-reparation-velo"
PISTES = "amenagement_cyclable"
INSEE = "35051"
CENTRE = Coord(lat=48.1213, lon=-1.6036)
RAYON_GONFLAGE_M = 3000
# Emprise de la carte de l'app (ui/Carte.kt, backend/deploy/raspberry/tuiles.py) : les pistes y sont prises en entier.
OUEST, EST, SUD, NORD = -1.68, -1.50, 48.05, 48.30
# Tolérance de simplification des tracés, en degrés (environ 2 m) : invisible sur la carte, fichier bien plus léger.
TOLERANCE = 0.00002
# Le jeu de données ne nomme pas les stations de gonflage : lieu relevé sur la carte, par identifiant.
NOMS_GONFLAGE = {3: "Gare de Cesson", 13: "Avenue des Buttes de Coësmes", 38: "Campus de Beaulieu", 39: "Place ViaSilva"}


class TypeParking(StrEnum):
    ARCEAUX = "arceaux"
    ABRITE = "abrite"
    BOX = "box"
    SECURISE = "securise"


class TypePiste(StrEnum):
    PISTE = "piste"  # séparée des voitures et des piétons
    PARTAGEE = "partagee"  # avec les piétons : voie verte, trottoir mixte
    CHAUSSEE = "chaussee"  # avec la circulation : bande, couloir de bus, route partagée


TYPES_PARKING = {"Non abrité": TypeParking.ARCEAUX, "Abrité": TypeParking.ABRITE, "Box individuel": TypeParking.BOX,
                 "Collectif sécurisé": TypeParking.SECURISE}
TYPES_PISTE = {"Piste bidirectionnelle": TypePiste.PISTE, "Piste unidirectionnelle": TypePiste.PISTE,
               "Voie verte": TypePiste.PARTAGEE, "Mixte piétons-cycles": TypePiste.PARTAGEE,
               "Bande cyclable": TypePiste.CHAUSSEE, "Mixte bus-vélo": TypePiste.CHAUSSEE,
               "Route partagée": TypePiste.CHAUSSEE}
# Les parkings couverts ou fermés d'abord : c'est l'ordre de la carte tant que la position n'est pas connue.
ORDRE = [TypeParking.SECURISE, TypeParking.ABRITE, TypeParking.BOX, TypeParking.ARCEAUX]


class ParkingVelo(Modele):
    lieu: Lieu
    type: TypeParking
    places: int
    acces: str | None = None  # « Abonnement Korrigo » ; absent si l'accès est libre


class StationGonflage(Modele):
    lieu: Lieu
    reparation: bool  # outils à disposition, en plus du gonflage


class Piste(Modele):
    type: TypePiste
    trace: list[tuple[float, float]]  # (latitude, longitude)


class DonneesVelo(Modele):
    parkings: list[ParkingVelo]
    gonflages: list[StationGonflage]
    pistes: list[Piste]


def distance_m(a: Coord, b: Coord) -> float:
    return math.hypot((b.lon - a.lon) * 111_320 * math.cos(math.radians(a.lat)), (b.lat - a.lat) * 110_540)


def precision(commentaire: str | None) -> str | None:
    """Repère utile au cycliste (« Mairie annexe n°1 ») ; les abréviations internes (« C.C ») sont écartées."""
    t = re.sub(r";?\s*support \d+ place\w*", "", commentaire or "").strip()
    if len(t) < 3 or re.search(r"\bC\.[CS]\b", t):
        return None
    return t[0].upper() + t[1:]


def simplifier(trace: list[tuple[float, float]], tolerance: float = TOLERANCE) -> list[tuple[float, float]]:
    """Douglas-Peucker : retire les points intermédiaires à moins de [tolerance] de la ligne qui les entoure."""
    if len(trace) < 3:
        return trace
    (ya, xa), (yb, xb) = trace[0], trace[-1]
    dx, dy = xb - xa, yb - ya
    longueur = math.hypot(dx, dy)
    ecarts = [abs(dy * (x - xa) - dx * (y - ya)) / longueur if longueur else math.hypot(x - xa, y - ya) for y, x in trace[1:-1]]
    i = max(range(len(ecarts)), key=ecarts.__getitem__)
    if ecarts[i] <= tolerance:
        return [trace[0], trace[-1]]
    return simplifier(trace[:i + 2], tolerance)[:-1] + simplifier(trace[i + 1:], tolerance)


def _coord(brut: dict) -> Coord:
    p = brut["geo_point_2d"]
    return Coord(lat=round(p["lat"], 6), lon=round(p["lon"], 6))


class CollecteurVelo(Collecteur[DonneesVelo]):
    module = "velo"
    source = "Rennes Métropole (parkings vélos, gonflage, aménagements cyclables)"
    licence = "ODbL"
    url_source = "https://data.rennesmetropole.fr/explore/dataset/parkings_velos_sur_rennes_metropole/"
    fraicheur = timedelta(days=7)
    modele_donnees = DonneesVelo

    def telecharger(self, client: httpx.Client) -> Any:
        commune = {"where": f"code_insee={INSEE}"}
        emprise = {"where": f"in_bbox(geo_shape,{SUD},{OUEST},{NORD},{EST})"}
        brut = {}
        for nom, jeu, params in (("parkings", PARKINGS, commune), ("gonflages", GONFLAGE, None), ("pistes", PISTES, emprise)):
            try:
                brut[nom] = obtenir_rennes(client, f"{BASE}/{jeu}/exports/json", params=params).json()
            except ValueError as e:
                raise ErreurValidation(f"{jeu} : réponse non JSON : {e}") from e
        return brut

    def valider(self, brut: Any) -> None:
        for nom, minimum in (("parkings", 60), ("gonflages", 10), ("pistes", 110)):
            lignes = brut.get(nom) if isinstance(brut, dict) else None
            if not isinstance(lignes, list) or len(lignes) < minimum:
                raise ErreurValidation(f"{nom} : {len(lignes) if isinstance(lignes, list) else 'aucune'} ligne(s), au moins {minimum} attendues")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesVelo:
        parkings = []
        for p in brut["parkings"]:
            type_, places = TYPES_PARKING.get(p.get("type")), p.get("nb_total_place") or 0
            if type_ is None or places < 1 or not p.get("geo_point_2d"):
                continue
            # « JTY » : code interne, pas un nom.
            nom = p.get("nom") if re.search(r"[a-zà-ÿ]{3}", p.get("nom") or "") else None
            voie = p.get("nom_voie")
            titre = nom or voie or "Parking vélos"
            acces = p.get("condition_acces")
            parkings.append(ParkingVelo(
                lieu=Lieu(id=f"parking-velo:{p['id_parc_velo']}", nom=titre[0].upper() + titre[1:], type="parking_velo",
                          coord=_coord(p), adresse=(voie if nom else precision(p.get("commentaire")))),
                type=type_, places=places, acces=None if acces in (None, "Accès libre") else acces))
        parkings.sort(key=lambda p: (ORDRE.index(p.type), -p.places, p.lieu.nom))

        gonflages = []
        for g in brut["gonflages"]:
            if g.get("etat") != "En service" or g.get("gonflage") != "Oui" or not g.get("geo_point_2d"):
                continue
            coord = _coord(g)
            distance = distance_m(CENTRE, coord)
            if distance <= RAYON_GONFLAGE_M:
                gonflages.append((distance, StationGonflage(
                    lieu=Lieu(id=f"gonflage-velo:{g['objectid']}", nom=NOMS_GONFLAGE.get(g["objectid"], "Station de gonflage"),
                              type="gonflage_velo", coord=coord),
                    reparation=g.get("reparation") == "Oui")))
        gonflages.sort(key=lambda x: x[0])

        pistes = []
        for a in brut["pistes"]:
            type_ = TYPES_PISTE.get(a.get("type_amenagement"))
            geometrie = (a.get("geo_shape") or {}).get("geometry") or {}
            lignes = {"MultiLineString": geometrie.get("coordinates"),
                      "LineString": [geometrie.get("coordinates")]}.get(geometrie.get("type"))
            if type_ is None or not lignes:
                continue
            for ligne in lignes:
                trace = simplifier([(round(c[1], 5), round(c[0], 5)) for c in ligne])  # au mètre près
                if len(trace) >= 2:
                    pistes.append(Piste(type=type_, trace=trace))

        # Un type renommé à la source viderait la carte sans bruit : on refuse une perte importante.
        for nom, gardes in (("parkings", len(parkings)), ("pistes", len(pistes))):
            if gardes < 0.8 * len(brut[nom]):
                raise ErreurValidation(f"{nom} : {gardes} ligne(s) exploitables sur {len(brut[nom])}")
        return DonneesVelo(parkings=parkings, gonflages=[g for _, g in gonflages], pistes=pistes)

    def valide_jusqu_a(self, donnees: DonneesVelo, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=21)
