import json
from datetime import date, datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.travaux import URL, CollecteurTravaux, DonneesTravaux, lieu, mesure, nature
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Instantané réel de Rennes Métropole, 4 décembre 2026 (298 mesures dans la métropole, 18 à Cesson).
FIXTURE = json.loads((Path(__file__).parent / "fixtures" / "travaux_rennes_metropole.json").read_text())
MAINTENANT = datetime(2026, 12, 4, 11, 0, tzinfo=timezone.utc)


def test_instantane_reel():
    d = CollecteurTravaux().convertir(FIXTURE, MAINTENANT)
    assert len(d.chantiers) == 11  # 18 mesures, réunies par chantier
    premier = d.chantiers[0]
    assert premier.lieu == "40 Rue de Rennes, Rond-point, Rue du Taillis"
    assert premier.gene == "a_eviter" and premier.fermeture
    assert premier.mesures == ["Circulation interdite", "Voie rétrécie"]
    assert premier.nature == "Travaux sur réseaux électriques"
    # En cours d'abord, puis à venir par date de début.
    a_venir = [c for c in d.chantiers if c.debut > date(2026, 12, 4)]
    assert [c.debut for c in a_venir] == sorted(c.debut for c in a_venir)
    assert d.chantiers[-len(a_venir):] == a_venir
    assert all(c.lat and c.lon for c in d.chantiers)
    # Avenue Général Leclerc : circulation interdite mais « Impact nul » (site propre du bus) : pas une rue barrée.
    leclerc = next(c for c in d.chantiers if c.lieu.startswith("Avenue Général Leclerc"))
    assert leclerc.mesures == ["Circulation interdite"] and not leclerc.fermeture


def test_chantier_termine_retire():
    d = CollecteurTravaux().convertir(FIXTURE, datetime(2026, 12, 19, 11, 0, tzinfo=timezone.utc))
    assert all(c.fin >= date(2026, 12, 19) for c in d.chantiers)
    assert not any(c.lieu == "Rue Sophie Germain" for c in d.chantiers)  # fini le 18


def test_dernier_jour_inclus():
    d = CollecteurTravaux().convertir(FIXTURE, datetime(2026, 12, 9, 20, 0, tzinfo=timezone.utc))
    assert any(c.lieu == "Avenue de la Touraudais" for c in d.chantiers)  # le 9 décembre seulement


def test_libelles():
    assert nature("de renouvellement du réseau de gaz") == "Travaux de renouvellement du réseau de gaz"
    assert nature("d'élagage d'arbres") == "Travaux d'élagage d'arbres"
    assert nature("trambus") == "Trambus"
    assert nature("de réaménagement de voirie par les entreprise EUROVIA et HELIOS") == "Travaux de réaménagement de voirie"
    assert nature(None) is None
    assert mesure("Rétrécissement temporaire de largeur de voie - PLATEFORMES") == "Voie rétrécie"
    assert mesure("MESURE DVPNO - MJC + OR") is None
    assert lieu("Rue de Rennes,Allée Lancelot du Lac") == "Rue de Rennes, Allée Lancelot du Lac"


def test_validation():
    with pytest.raises(ErreurValidation):
        CollecteurTravaux().valider([])
    with pytest.raises(ErreurValidation):
        CollecteurTravaux().valider({"error": "quota"})


def test_publication(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL).mock(return_value=httpx.Response(200, json=FIXTURE))
        with httpx.Client() as client:
            r = CollecteurTravaux().executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK, r.erreur
    f = FichierModule[DonneesTravaux].model_validate_json(publieur.chemin("travaux").read_text())
    assert f.donnees.chantiers
