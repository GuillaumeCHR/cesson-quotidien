import json
from datetime import date, datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.deliberations import (URL_JEU_API, URL_TABULAIRE, CollecteurDeliberations,
                                              DonneesDeliberations, casse_normale, masquer_particuliers,
                                              objet_affiche, ressources_par_annee)
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Métadonnées du jeu et délibérations 2026 de Cesson-Sévigné, enregistrées le 13 déc. 2026.
FIXTURES = Path(__file__).parent / "fixtures" / "deliberations"
JEU = json.loads((FIXTURES / "jeu.json").read_text())
PAGE_2026 = json.loads((FIXTURES / "2026.json").read_text())
MAINTENANT = datetime(2026, 12, 13, 8, 0, tzinfo=timezone.utc)
R2026, R2025 = "5e30e87e-a812-4814-a7e2-52ab1290b988", "6ecf0df9-3d4f-456a-80cc-1ab998fc97fb"


# --- Particuliers -------------------------------------------------------------------------------

@pytest.mark.parametrize("objet, attendu", [
    ("CESSION DE LA PARCELLE YD 382 AU PROFIT DE MADAME GAPIHAN ELODIE",
     "CESSION DE LA PARCELLE YD 382 AU PROFIT D'UN PARTICULIER"),
    ("PROTOCOLE DACCORD TRANSACTIONNEL AVEC LES EPOUX SOMSON", "PROTOCOLE DACCORD TRANSACTIONNEL AVEC DES PARTICULIERS"),
    ("ACQUISITION DE LA PARCELLE AB 12 APPARTENANT A MONSIEUR DURAND PIERRE", "ACQUISITION DE LA PARCELLE AB 12 APPARTENANT A UN PARTICULIER"),
    ("INDEMNISATION DE MONSIEUR ET MADAME LE GALL", "INDEMNISATION DES PARTICULIERS"),
    ("CONVENTION AVEC MME MARTIN POUR LOCCUPATION DU DOMAINE", "CONVENTION AVEC UN PARTICULIER POUR LOCCUPATION DU DOMAINE"),
    ("BAIL CONSENTI A M. LEROY JEAN, RUE DE PARIS", "BAIL CONSENTI A UN PARTICULIER, RUE DE PARIS"),
    ("ACCORD AVEC MLLE DUPONT", "ACCORD AVEC UN PARTICULIER"),
    ("SUCCESSION : ACCORD AVEC LES CONSORTS DUBOIS", "SUCCESSION : ACCORD AVEC DES PARTICULIERS"),
    ("CESSION AU PROFIT DE MADAME DUPONT ET MONSIEUR MARTIN", "CESSION AU PROFIT DES PARTICULIERS"),
])
def test_noms_de_particuliers_masques(objet, attendu):
    assert masquer_particuliers(objet) == attendu


@pytest.mark.parametrize("objet", [
    "CESSION AU PROFIT DE LA SCI CESSON LHAND : PARCELLES BE 610, BE 635 ET BE 637",
    "CONVENTION DE PARTENARIAT ENTRE LA VILLE DE CESSON SEVIGNE ET LA SOCIETE AIRFIT POUR LENTRETIEN",
    "SUBVENTION A LASSOCIATION BAGAD",
    "BAIL RURAL AVEC LE GAEC DES TROIS CHENES",
    "PROGRAMME DUPONT DE RENOVATION",  # « MME » au milieu d'un mot n'est pas une civilité
    "VERSEMENT DUNE SUBVENTION AU CESSON RENNES METROPOLE HANDBALL",
])
def test_personnes_morales_et_faux_positifs_intacts(objet):
    assert masquer_particuliers(objet) == objet


def test_aucun_nom_dans_les_donnees_publiees():
    d = CollecteurDeliberations().convertir({"ressources": {2026: R2026}, "lignes": PAGE_2026["data"]}, MAINTENANT)
    tous = " ".join(x.objet for s in d.seances for x in s.deliberations)
    for nom in ("GAPIHAN", "Gapihan", "SOMSON", "Somson"):
        assert nom not in tous


# --- Casse normale ------------------------------------------------------------------------------

def test_casse_normale_accents_apostrophes_sigles():
    assert casse_normale("MODIFICATION DE LA SUBVENTION DE FONCTIONNEMENT  ATTRIBUEE AU CCAS DE LA VILLE DE CESSON SEVIGNE") == \
        "Modification de la subvention de fonctionnement attribuée au CCAS de la ville de Cesson-Sévigné"
    assert casse_normale("PROTOCOLE DACCORD TRANSACTIONNEL") == "Protocole d'accord transactionnel"
    assert casse_normale("CLÔTURE DU BUDGET ANNEXE PRODUCTION DENERGIES RENOUVELABLES") == \
        "Clôture du budget annexe production d'énergies renouvelables"
    assert casse_normale("CESSION : PARCELLES BE 610, BE 635 ET BE 637") == "Cession : parcelles BE 610, BE 635 et BE 637"
    assert casse_normale("LANCEMENT DE LA CONSULTATION") == "Lancement de la consultation"  # pas « l'ancement »
    assert casse_normale("BUDGET PRIMITIF DE 2026") == "Budget primitif de 2026"


def test_objet_affiche_masque_puis_met_en_casse():
    assert objet_affiche("CESSION DE LA PARCELLE YD 382 AU PROFIT DE MADAME GAPIHAN ELODIE") == \
        "Cession de la parcelle YD 382 au profit d'un particulier"


# --- Ressources et séances ----------------------------------------------------------------------

def test_ressource_de_l_annee_lue_dans_le_jeu():
    r = ressources_par_annee(JEU)
    assert r[2026] == R2026 and r[2025] == R2025 and 2021 in r
    assert ressources_par_annee({"resources": [{"id": "x", "title": "Description officielle du SCDL"}]}) == {}


def test_trois_dernieres_seances():
    d = CollecteurDeliberations().convertir({"ressources": {2026: R2026}, "lignes": PAGE_2026["data"]}, MAINTENANT)
    assert [s.date for s in d.seances] == [date(2026, 11, 20), date(2026, 10, 7), date(2026, 7, 1)]
    nov = d.seances[0]
    assert len(nov.deliberations) == 11 and nov.deliberations[-1].numero == "2026113CM"
    assert nov.deliberations[-1].objet == "Clôture du budget annexe production d'énergies renouvelables"
    assert nov.deliberations[-1].url_pdf.startswith("https://data.megalis.bretagne.bzh/OpenData/213500515/")
    assert nov.deliberations[-1].matiere == "Finances locales/Divers"


def _ligne(jour: str, numero: str) -> dict:
    return {"DELIB_ID": numero, "DELIB_DATE": jour, "DELIB_OBJET": "BUDGET", "DELIB_MATIERE_NOM": None,
            "DELIB_URL": "https://data.megalis.bretagne.bzh/x.pdf", "COLL_SIRET": "21350051500019"}


def test_janvier_complete_avec_l_annee_precedente():
    jeu = {"resources": [{"id": "r27", "title": "deliberation-2027.csv"}, {"id": "r26", "title": "deliberation-2026.csv"}]}
    p27 = {"data": [_ligne("2027-01-20", "2027001CM")], "links": {"next": None}, "meta": {}}
    p26 = {"data": [_ligne("2026-12-10", "2026120CM"), _ligne("2026-11-20", "2026113CM")], "links": {"next": None}, "meta": {}}
    with respx.mock() as mock:
        mock.get(URL_JEU_API).mock(return_value=httpx.Response(200, json=jeu))
        mock.get(URL_TABULAIRE.format("r27")).mock(return_value=httpx.Response(200, json=p27))
        mock.get(URL_TABULAIRE.format("r26")).mock(return_value=httpx.Response(200, json=p26))
        with httpx.Client() as client:
            c = CollecteurDeliberations(datetime(2027, 1, 25, tzinfo=timezone.utc))
            brut = c.telecharger(client)
    d = c.convertir(brut, MAINTENANT)
    assert [s.date.isoformat() for s in d.seances] == ["2027-01-20", "2026-12-10", "2026-11-20"]


def test_pages_suivies():
    suivante = URL_TABULAIRE.format("r") + "?page=2"
    with respx.mock() as mock:
        mock.get(URL_JEU_API).mock(return_value=httpx.Response(200, json={"resources": [{"id": "r", "title": "deliberation-2026.csv"}]}))
        route = mock.get(url__startswith=URL_TABULAIRE.format("r")).mock(side_effect=[
            httpx.Response(200, json={"data": [_ligne("2026-11-20", "1")], "links": {"next": suivante}}),
            httpx.Response(200, json={"data": [_ligne("2026-10-07", "2"), _ligne("2026-07-01", "3")], "links": {"next": None}}),
        ])
        with httpx.Client() as client:
            brut = CollecteurDeliberations(MAINTENANT).telecharger(client)
    assert route.call_count == 2 and len(brut["lignes"]) == 3
    assert "COLL_SIRET__contains=213500515" in str(route.calls[0].request.url)


def test_format_qui_a_change_refuse():
    with pytest.raises(ErreurValidation):
        CollecteurDeliberations().valider({"ressources": {}, "lignes": []})
    with pytest.raises(ErreurValidation):
        CollecteurDeliberations().valider({"ressources": {2026: "r"}, "lignes": [{"DATE": "2026-01-01"}]})


def test_collecte_complete(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_JEU_API).mock(return_value=httpx.Response(200, json=JEU))
        mock.get(url__startswith=URL_TABULAIRE.format(R2026)).mock(return_value=httpx.Response(200, json=PAGE_2026))
        with httpx.Client() as client:
            r = CollecteurDeliberations(MAINTENANT).executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK
    f = FichierModule[DonneesDeliberations].model_validate_json(publieur.chemin("deliberations").read_text())
    assert f.meta.licence == "Licence Ouverte 2.0" and len(f.donnees.seances) == 3
