from datetime import date, datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.eau_potable import URL_JEU, CollecteurEauPotable, DonneesEauPotable, _valeur
from cesson.commun.collecteur import ErreurSource, nouveau_client
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Extrait réel de l'archive dis-2026-dept.zip du 1er décembre 2026 : réseaux de Cesson (et de Rennes dans la table des
# communes), prélèvements du réseau Nord et 40 derniers du réseau Sud, résultats des paramètres retenus.
ZIP = (Path(__file__).parent / "fixtures" / "eau_potable" / "dis-2026-dept.zip").read_bytes()
URL_ZIP = "https://static.data.gouv.fr/resources/eau/dis-2026-dept.zip"
JEU = {"resources": [{"title": "dis-2026-dept.zip", "url": URL_ZIP}, {"title": "dis-2026.zip", "url": "https://x/autre.zip"}]}
MAINTENANT = datetime(2026, 12, 5, 19, 0, tzinfo=timezone.utc)


def par_plages(requete: httpx.Request) -> httpx.Response:
    """Serveur qui respecte l'en-tête Range, comme le CDN de data.gouv.fr."""
    debut, fin = (int(x) for x in requete.headers["Range"].removeprefix("bytes=").split("-"))
    fin = min(fin, len(ZIP) - 1)
    return httpx.Response(206, content=ZIP[debut:fin + 1], headers={"Content-Range": f"bytes {debut}-{fin}/{len(ZIP)}"})


def collecter(tmp_path, reponse_zip=par_plages):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_JEU).mock(return_value=httpx.Response(200, json=JEU))
        mock.get(URL_ZIP).mock(side_effect=reponse_zip)
        with nouveau_client() as client:
            r = CollecteurEauPotable(annee=2026).executer(publieur, sante, client, MAINTENANT)
    return r, publieur


def test_deux_secteurs_et_leurs_mesures(tmp_path):
    r, publieur = collecter(tmp_path)
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesEauPotable].model_validate_json(publieur.chemin("eau_potable").read_text()).donnees
    assert [s.quartier for s in d.secteurs] == ["Nord", "Sud"]
    nord, sud = d.secteurs
    assert nord.reseau == "035003656" and "PLESSIS BEUCHER" in nord.nom_reseau
    assert nord.dernier_prelevement == date(2026, 10, 27) and nord.conforme
    assert nord.conclusion.startswith("Eau d'alimentation conforme")
    # Un prélèvement non conforme au nord, le 24 mars 2026.
    assert nord.non_conformes_12_mois == 1 and nord.prelevements_12_mois >= 20
    mesures = {m.code: m for m in nord.mesures}
    assert set(mesures) == {"nitrates", "durete", "chlore", "pesticides", "pfas", "chlorates"}
    assert mesures["nitrates"].valeur == "27,0 mg/L" and mesures["nitrates"].limite == "50 mg/L"
    assert mesures["pfas"].limite == "0,1 µg/L" and mesures["pfas"].date == date(2026, 9, 23)
    assert mesures["durete"].limite is None and mesures["durete"].nombre == 15.5
    assert sud.dernier_prelevement == date(2026, 10, 29) and sud.conforme and sud.non_conformes_12_mois == 0
    # Réseau de Rennes : le prélèvement retenu est celui fait à Cesson, avec sa conclusion sur les chlorates.
    assert sud.lieu_prelevement is None and "chlorate" in sud.conclusion
    assert {m.code: m for m in sud.mesures}["chlorates"].valeur == "259 µg/L"


def test_valeurs_publiees():
    assert _valeur("<SEUIL", "µg/L") == "non détecté"
    assert _valeur("<0,20", "NFU") == "moins de 0,20 NFU"
    assert _valeur("18,6", "mg/L") == "18,6 mg/L"


def test_serveur_sans_lecture_partielle(tmp_path):
    r, _ = collecter(tmp_path, reponse_zip=lambda req: httpx.Response(200, content=ZIP))
    assert r.etat == Etat.ERREUR and "lecture partielle" in r.erreur


def test_sans_archive_de_l_annee(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_JEU).mock(return_value=httpx.Response(200, json={"resources": []}))
        with nouveau_client() as client:
            r = CollecteurEauPotable(annee=2026).executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.ERREUR and "dis-AAAA-dept.zip" in r.erreur


def test_validation():
    with pytest.raises(ErreurSource):
        CollecteurEauPotable().valider({"communes": [], "prelevements": [], "resultats": []})
