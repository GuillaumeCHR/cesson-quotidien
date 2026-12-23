import copy
import json
from datetime import date, datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx
import yaml

from cesson.collecteurs.balades import SAISIE, CollecteurBalades, chainer, longueur_km, metres, simplifier
from cesson.collecteurs.pharmacies import OVERPASS
from cesson.commun.collecteur import ErreurSource, ErreurValidation

# Relations d'OpenStreetMap relevées le 18 déc. 2026 (© les contributeurs d'OpenStreetMap, ODbL).
OSM = json.loads((Path(__file__).parent / "fixtures" / "balades_osm.json").read_text())
MAINTENANT = datetime(2026, 12, 18, 18, 0, tzinfo=timezone.utc)


@pytest.fixture
def brut():
    return copy.deepcopy({"saisie": yaml.safe_load(SAISIE.read_text(encoding="utf-8")), "osm": OSM,
                          "traces": json.loads(SAISIE.with_name("balades_traces.json").read_text())})


def donnees(brut):
    c = CollecteurBalades()
    c.valider(brut)
    return c.convertir(brut, MAINTENANT)


def test_balades_de_la_saisie(brut):
    d = {b.id: b for b in donnees(brut).balades}
    assert len(d) == 11 and [b.id for b in d.values() if b.mode == "velo"] == ["cote-jardin", "vilaine-amont"]
    pj = d["parcs-et-jardins"]
    assert (pj.longueur_km, pj.duree_min, pj.trace_maj) == (12, 150, date(2026, 12, 17))
    assert d["cote-jardin"].duree_min == 160
    assert all(b.traces and b.trace_maj for b in d.values())
    # Les petits parcours partent bien de là où le dit la Ville.
    for b in d.values():
        depart = (b.depart.coord.lat, b.depart.coord.lon)
        assert min(metres(depart, p) for t in b.traces for p in t) < 250, b.id
    assert {b.commune for b in d.values()} == {None, "Noyal-sur-Vilaine", "Acigné"}


def test_traces_continus_et_simplifies(brut):
    for b in donnees(brut).balades:
        if b.traces:
            assert len(b.traces) <= 8, b.id
            assert abs(longueur_km(b.traces) - b.longueur_km) < 0.1 * b.longueur_km, b.id
            # Dans le fond de carte servi par le Pi.
            assert all(48.05 < lat < 48.30 and -1.68 < lon < -1.50 for t in b.traces for lat, lon in t), b.id
    assert len(json.dumps([b.model_dump(mode="json") for b in donnees(brut).balades])) < 60_000


def test_chainer():
    a, b, c, d = (48.0, -1.6), (48.1, -1.6), (48.2, -1.6), (48.3, -1.6)
    assert chainer([[a, b], [b, c]]) == [[a, b, c]]
    assert chainer([[b, a], [b, c], [d, c]]) == [[a, b, c, d]]
    assert chainer([[a, b], [c, d]]) == [[a, b], [c, d]]


def test_simplifier_garde_les_angles():
    droite = [(48.12 + i * 1e-4, -1.6) for i in range(10)]
    assert simplifier(droite) == [droite[0], droite[-1]]
    angle = [(48.12, -1.6), (48.121, -1.6), (48.121, -1.599)]
    assert simplifier(angle) == angle
    boucle = [(48.12, -1.6), (48.121, -1.6), (48.121, -1.599), (48.12, -1.6)]
    assert simplifier(boucle) == boucle


def test_balade_sans_trace(brut):
    del brut["traces"]["reage"]
    b = next(b for b in donnees(brut).balades if b.id == "reage")
    assert b.traces == [] and b.trace_maj is None


def test_trace_casse_refuse(brut):
    brut["osm"]["elements"][0]["members"] = brut["osm"]["elements"][0]["members"][:20]
    with pytest.raises(ErreurValidation, match="parcs-et-jardins : tracé de"):
        donnees(brut)


def test_relation_disparue(brut):
    brut["osm"]["elements"].pop()
    with pytest.raises(ErreurValidation, match="cote-jardin : relation 8360421 absente"):
        donnees(brut)


@respx.mock
def test_miroir_si_le_serveur_principal_est_sature(monkeypatch):
    monkeypatch.setattr("cesson.commun.collecteur.time.sleep", lambda _: None)
    respx.get(OVERPASS[0]).mock(return_value=httpx.Response(504))
    route = respx.get(OVERPASS[1]).mock(return_value=httpx.Response(200, json=OSM))
    with httpx.Client() as client:
        assert len(CollecteurBalades().telecharger(client)["osm"]["elements"]) == 4
        assert "relation(id:2165023,17399353,11031255,8360421)" in route.calls[0].request.url.params["data"]
        respx.get(OVERPASS[1]).mock(return_value=httpx.Response(200, text="<html>"))
        with pytest.raises(ErreurSource):
            CollecteurBalades().telecharger(client)
