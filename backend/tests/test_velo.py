import copy
import json
from datetime import datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.velo import BASE, CollecteurVelo, precision, simplifier
from cesson.commun.collecteur import ErreurValidation

# Réponses réelles de data.rennesmetropole.fr, 15 déc. 2026 (champs utiles ; tracés réduits à leurs extrémités).
BRUT = json.loads((Path(__file__).parent / "fixtures" / "velo_rennes_metropole.json").read_text())
MAINTENANT = datetime(2026, 12, 15, 20, 0, tzinfo=timezone.utc)


def donnees(brut=BRUT):
    c = CollecteurVelo()
    c.valider(brut)
    return c.convertir(brut, MAINTENANT)


def test_parkings():
    d = donnees().parkings
    assert len(d) == 122 and sum(p.places for p in d) == 1510
    assert d[0].lieu.nom == "Cesson ViaSilva" and d[0].type == "securise" and d[0].acces == "Abonnement Korrigo"
    assert [p.type for p in d[1:5]] == ["abrite", "abrite", "box", "box"]
    assert all(p.type == "arceaux" and p.acces is None for p in d[5:])
    assert not any(p.lieu.nom == "JTY" for p in d)
    assert "Le Tertre" in {p.lieu.adresse[0].upper() + p.lieu.adresse[1:] for p in d if p.lieu.adresse}


def test_gonflages_jusqu_a_beaulieu():
    g = donnees().gonflages
    assert [x.lieu.nom for x in g] == ["Gare de Cesson", "Place ViaSilva", "Avenue des Buttes de Coësmes", "Campus de Beaulieu"]
    assert [x.reparation for x in g] == [False, False, False, True]


def test_pistes():
    p = donnees().pistes
    assert {x.type for x in p} == {"piste", "partagee", "chaussee"}
    lat, lon = p[0].trace[0]
    assert 48 < lat < 48.2 and -1.7 < lon < -1.5  # latitude d'abord, à l'inverse du GeoJSON


def test_simplifier():
    droite = [(48.1, -1.6), (48.1, -1.59), (48.1, -1.58)]
    assert simplifier(droite) == [(48.1, -1.6), (48.1, -1.58)]
    coude = [(48.1, -1.6), (48.1, -1.59), (48.11, -1.59)]
    assert simplifier(coude) == coude
    assert simplifier(coude[:2]) == coude[:2]


def test_precision():
    assert precision("n°43; support 1 place") == "N°43"
    assert precision("proche de l'église") == "Proche de l'église"
    assert precision("C.C Monniais") is None and precision("support 1 place") is None and precision(None) is None


def test_types_renommes_refuses():
    brut = copy.deepcopy(BRUT)
    for p in brut["parkings"]:
        p["type"] = "Autre"
    with pytest.raises(ErreurValidation):
        donnees(brut)


def test_liste_tronquee_refusee():
    with pytest.raises(ErreurValidation):
        CollecteurVelo().valider({**BRUT, "pistes": BRUT["pistes"][:20]})


@respx.mock
def test_trois_appels(monkeypatch):
    monkeypatch.setattr("cesson.commun.rennes_metropole.entetes_rennes", dict)
    route = respx.get(url__startswith=BASE).mock(return_value=httpx.Response(200, json=[]))
    with httpx.Client() as client:
        brut = CollecteurVelo().telecharger(client)
    assert set(brut) == {"parkings", "gonflages", "pistes"} and route.call_count == 3
    pistes = [c.request.url.params["where"] for c in route.calls if "amenagement_cyclable" in str(c.request.url)]
    assert pistes == ["in_bbox(geo_shape,48.05,-1.68,48.3,-1.5)"]  # toute l'emprise de la carte, pas la seule commune
