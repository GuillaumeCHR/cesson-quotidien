"""Export SNCF incomplet (changement de service du 14/12/2026) : revérification horaire et jours protégés."""

import io
import json
import zipfile
from datetime import date, timedelta

import httpx
import respx

from cesson.collecteurs.gtfs_sncf import combler
from cesson.collecteurs.trains import FICHIER_HORAIRES, URL_GTFS, URL_RT, CollecteurTrains, DonneesTrains
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

from test_trains import GTFS, MAINTENANT

LUNDI = "20261116"  # le jour de MAINTENANT


def sans_jour(zip_gtfs: bytes, jour: str) -> bytes:
    """Le même export, sans aucun train le [jour] : comme celui publié au matin du 14/12/2026."""
    entree, sortie = zipfile.ZipFile(io.BytesIO(zip_gtfs)), io.BytesIO()
    with zipfile.ZipFile(sortie, "w") as z:
        for nom in entree.namelist():
            contenu = entree.read(nom)
            if nom == "calendar_dates.txt":
                contenu = b"".join(l for l in contenu.splitlines(keepends=True) if f",{jour},".encode() not in l)
            z.writestr(nom, contenu)
    return sortie.getvalue()


def publie(publieur: Publieur) -> DonneesTrains:
    return FichierModule[DonneesTrains].model_validate_json(publieur.chemin("trains").read_text()).donnees


def test_combler_reprend_les_jours_vides():
    anciens = [{"id": "a", "dates": ["20261116", "20261117"]}, {"id": "b", "dates": ["20261116"]},
               {"id": "c", "dates": ["20261201"]}]  # hors des 7 jours protégés
    neufs = [{"id": "a", "dates": ["20261117"]}]
    assert combler(neufs, anciens, date(2026, 11, 16), lambda x: x["id"]) == ["20261116"]
    assert neufs == [{"id": "a", "dates": ["20261116", "20261117"]}, {"id": "b", "dates": ["20261116"]}]


def test_combler_ne_touche_pas_un_export_complet():
    anciens = [{"id": "a", "dates": ["20261116"]}]
    neufs = [{"id": "z", "dates": ["20261116"]}]  # train remplacé, mais le jour a encore des trains
    assert combler(neufs, anciens, date(2026, 11, 16), lambda x: x["id"]) == []
    assert neufs == [{"id": "z", "dates": ["20261116"]}]


def collecter(tmp_path, reponses, instants, alertes=None):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    if alertes is not None:
        sante.alerter = alertes.append
    with respx.mock() as mock:
        gtfs = mock.get(URL_GTFS).mock(side_effect=reponses)
        mock.get(URL_RT).mock(return_value=httpx.Response(503))
        with httpx.Client() as client:
            for t in instants:
                r = CollecteurTrains().executer(publieur, sante, client, t)
                assert r.etat == Etat.OK, r.erreur
    return publieur, gtfs


def test_export_incomplet_ne_vide_pas_la_journee(tmp_path, monkeypatch):
    monkeypatch.setattr("cesson.commun.collecteur.time.sleep", lambda s: None)
    alertes = []
    publieur, gtfs = collecter(
        tmp_path,
        [httpx.Response(200, content=GTFS, headers={"etag": '"a"'}),
         httpx.Response(200, content=sans_jour(GTFS, LUNDI), headers={"etag": '"b"'})],
        [MAINTENANT, MAINTENANT + timedelta(hours=1)], alertes)
    assert gtfs.call_count == 2
    d = publie(publieur)
    assert any(x.heure_theorique.date() == MAINTENANT.date() for x in d.departs)
    assert any("16/11" in a for a in alertes)
    etat = json.loads((tmp_path / "etat" / FICHIER_HORAIRES).read_text())
    assert etat["jours_combles"] == [LUNDI] and etat["gtfs_etag"] == '"b"'


def test_export_corrige_pris_dans_l_heure(tmp_path, monkeypatch):
    """Sans extraction précédente, l'export troué est pris tel quel ; sa correction l'est à la vérification suivante."""
    monkeypatch.setattr("cesson.commun.collecteur.time.sleep", lambda s: None)
    publieur, gtfs = collecter(
        tmp_path,
        [httpx.Response(200, content=sans_jour(GTFS, LUNDI), headers={"etag": '"a"'}),
         httpx.Response(200, content=GTFS, headers={"etag": '"b"'})],
        [MAINTENANT, MAINTENANT + timedelta(minutes=30)])
    assert gtfs.call_count == 1  # pas de nouvelle vérification avant une heure
    assert not any(x.heure_theorique.date() == MAINTENANT.date() for x in publie(publieur).departs)
    publieur, gtfs = collecter(tmp_path, [httpx.Response(200, content=GTFS, headers={"etag": '"b"'})],
                               [MAINTENANT + timedelta(hours=1)])
    assert gtfs.call_count == 1
    assert gtfs.calls[0].request.headers["if-none-match"] == '"a"'
    assert any(x.heure_theorique.date() == MAINTENANT.date() for x in publie(publieur).departs)


def test_export_inchange_coute_une_reponse_304(tmp_path, monkeypatch):
    monkeypatch.setattr("cesson.commun.collecteur.time.sleep", lambda s: None)
    publieur, gtfs = collecter(
        tmp_path,
        [httpx.Response(200, content=GTFS, headers={"etag": '"a"', "last-modified": "Mon, 16 Nov 2026 03:00:00 GMT"}),
         httpx.Response(304)],
        [MAINTENANT, MAINTENANT + timedelta(hours=1)])
    assert gtfs.call_count == 2
    req = gtfs.calls[1].request
    assert req.headers["if-none-match"] == '"a"' and req.headers["if-modified-since"].startswith("Mon, 16 Nov")
    etat = json.loads((tmp_path / "etat" / FICHIER_HORAIRES).read_text())
    assert etat["verifie_le"] == (MAINTENANT + timedelta(hours=1)).isoformat()
    assert etat["genere_le"] == MAINTENANT.isoformat()
    assert publie(publieur).departs
