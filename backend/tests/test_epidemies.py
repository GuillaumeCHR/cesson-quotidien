import json
from datetime import date, datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.epidemies import (BASE, JEU_COVID, JEU_EAUX_USEES, JEU_GRIPPE, CollecteurEpidemies,
                                          DonneesEpidemies, Niveau, Point, debut_saison, lire_points, niveau,
                                          percentile, synthese, tendance)
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule, Tendance
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Séries réelles d'Odissé, enregistrées le 13 déc. 2026 (urgences jusqu'à 2026-S49, eaux usées jusqu'à S46).
FIXTURES = Path(__file__).parent / "fixtures" / "epidemies"
BRUT = {k: json.loads((FIXTURES / f"{k}.json").read_text()) for k in ("grippe", "covid", "eaux_usees")}
MAINTENANT = datetime(2026, 12, 13, 8, 0, tzinfo=timezone.utc)


def donnees() -> DonneesEpidemies:
    c = CollecteurEpidemies()
    c.valider(BRUT)
    return c.convertir(BRUT, MAINTENANT)


# --- Tendance -----------------------------------------------------------------------------------

def test_tendance_lissee_sur_deux_semaines():
    assert tendance([100, 100, 120, 130]) == (Tendance.HAUSSE, 0.25)
    assert tendance([100, 100, 80, 70])[0] == Tendance.BAISSE
    assert tendance([100, 100, 105, 104])[0] == Tendance.STABLE


def test_tendance_au_seuil_de_dix_pour_cent():
    assert tendance([100, 100, 110, 110])[0] == Tendance.STABLE  # +10 % tout juste : pas encore une hausse
    assert tendance([100, 100, 111, 111])[0] == Tendance.HAUSSE
    assert tendance([100, 100, 90, 90])[0] == Tendance.STABLE
    assert tendance([100, 100, 89, 89])[0] == Tendance.BAISSE
    assert tendance([100, 100, 120, 120], seuil=0.25)[0] == Tendance.STABLE  # seuil réglable


def test_une_semaine_isolee_ne_fait_pas_une_tendance():
    # Une semaine en hausse puis une en baisse : lissé, c'est stable.
    assert tendance([100, 100, 140, 65])[0] == Tendance.STABLE


def test_tendance_inconnue_ou_depuis_zero():
    assert tendance([1, 2, 3]) == (Tendance.INCONNUE, None)
    assert tendance([0, 0, 0, 5]) == (Tendance.HAUSSE, None)
    assert tendance([0, 0, 0, 0]) == (Tendance.STABLE, None)


# --- Niveau -------------------------------------------------------------------------------------

def test_percentile_par_interpolation():
    v = list(range(1, 101))  # 1 à 100
    assert percentile(v, 50) == 50.5
    assert percentile(v, 90) == pytest.approx(90.1)
    assert percentile([7], 75) == 7
    with pytest.raises(ValueError):
        percentile([], 50)


def test_niveaux_par_percentiles():
    historique = [float(i) for i in range(1, 101)]  # P50 = 50,5 ; P75 = 75,25 ; P90 = 90,1
    assert niveau(10, historique)[0] == Niveau.FAIBLE
    assert niveau(50.5, historique)[0] == Niveau.FAIBLE  # à P50 tout juste : encore faible
    assert niveau(60, historique)[0] == Niveau.MODERE
    assert niveau(80, historique)[0] == Niveau.ELEVE
    assert niveau(95, historique) == (Niveau.TRES_ELEVE, [50.5, 75.25, 90.1])


def test_niveau_inconnu_sans_historique_suffisant():
    assert niveau(500, [1.0] * 25) == (Niveau.INCONNU, [])


def test_debut_de_saison():
    assert debut_saison(date(2026, 11, 30)) == date(2026, 9, 1)
    assert debut_saison(date(2027, 1, 18)) == date(2026, 9, 1)
    assert debut_saison(date(2026, 8, 31)) == date(2025, 9, 1)


def test_historique_sans_la_saison_en_cours():
    # Une saison en cours très haute ne doit pas relever ses propres seuils.
    passe = [Point(semaine=f"2025-S{i:02d}", debut=date(2025, 1, 6) + (date(2025, 1, 13) - date(2025, 1, 6)) * i,
                   valeur=10.0) for i in range(30)]
    courant = [Point(semaine=f"2026-S{40 + i}", debut=date(2026, 9, 28 + 0) + (date(2026, 10, 5) - date(2026, 9, 28)) * i,
                     valeur=1000.0) for i in range(5)]
    ind = synthese(passe + courant, id="x", maladie="X", titre="t", explication="e", zone="z", unite="u",
                   pour_cent_mille=True, url_source="https://x", notifiable=True)
    assert ind.niveau == Niveau.TRES_ELEVE and ind.seuils == [10.0, 10.0, 10.0]
    assert len(ind.saison) == 5


def test_historique_limite_pour_les_seuils():
    # Une vague ancienne (avant 2023) ne doit plus relever les seuils quand l'historique commence en 2023.
    semaine = date(2022, 1, 10) - date(2022, 1, 3)
    vague = [Point(semaine=f"2022-S{i:02d}", debut=date(2022, 1, 3) + semaine * i, valeur=5000.0) for i in range(20)]
    calme = [Point(semaine=f"2023-S{i:02d}", debut=date(2023, 1, 2) + semaine * i, valeur=100.0) for i in range(40)]
    courant = [Point(semaine=f"2026-S{40 + i}", debut=date(2026, 9, 28) + semaine * i, valeur=300.0) for i in range(5)]
    description = dict(id="x", maladie="X", titre="t", explication="e", zone="z", unite="u", pour_cent_mille=True,
                       url_source="https://x", notifiable=True)
    assert synthese(vague + calme + courant, **description).niveau == Niveau.MODERE  # la vague tire les seuils vers le haut
    limite = synthese(vague + calme + courant, historique_depuis=date(2023, 1, 1), **description)
    assert limite.niveau == Niveau.TRES_ELEVE and limite.seuils == [100.0, 100.0, 100.0]


# --- Données réelles ----------------------------------------------------------------------------

def test_lecture_des_series():
    grippe = lire_points(BRUT["grippe"], "taux_passages_grippe_sau")
    assert grippe[0].semaine == "2021-S01" and grippe[-1].semaine == "2026-S49"
    assert grippe[-1].valeur == 574.61 and grippe[-1].debut == date(2026, 11, 30)
    assert lire_points([{"semaine": "2026-S01", "date_complet": "2026-01-05", "x": None}], "x") == []


def test_synthese_du_13_decembre():
    grippe, covid, eaux = donnees().indicateurs
    assert (grippe.id, grippe.semaine, grippe.zone) == ("grippe", "2026-S49", "Ille-et-Vilaine")
    assert grippe.tendance == Tendance.HAUSSE and grippe.niveau == Niveau.ELEVE
    assert grippe.meme_semaine_saison_precedente == 811.83  # 2025-S49
    assert grippe.saison[0].debut >= date(2026, 9, 1) and grippe.saison[-1].semaine == "2026-S49"
    # Seuils du Covid-19 sur l'historique depuis 2023 (sans les vagues de 2021-2022) : 0,59 % est « élevé ».
    assert covid.tendance == Tendance.STABLE and covid.niveau == Niveau.ELEVE
    assert covid.seuils == [149.41, 375.38, 647.42]
    assert eaux.niveau == Niveau.TRES_ELEVE
    assert eaux.semaine == "2026-S46" and not eaux.notifiable and grippe.notifiable


def test_source_qui_a_change_refusee():
    b = dict(BRUT, grippe=BRUT["grippe"][:10])
    with pytest.raises(ErreurValidation):
        CollecteurEpidemies().valider(b)
    vide = [{"semaine": l["semaine"], "date_complet": l["date_complet"]} for l in BRUT["covid"]]
    with pytest.raises(ErreurValidation):
        CollecteurEpidemies().valider(dict(BRUT, covid=vide))


def test_collecte_complete(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(f"{BASE}/{JEU_GRIPPE}/exports/json").mock(return_value=httpx.Response(200, json=BRUT["grippe"]))
        mock.get(f"{BASE}/{JEU_COVID}/exports/json").mock(return_value=httpx.Response(200, json=BRUT["covid"]))
        mock.get(f"{BASE}/{JEU_EAUX_USEES}/exports/json").mock(return_value=httpx.Response(200, json=BRUT["eaux_usees"]))
        with httpx.Client() as client:
            r = CollecteurEpidemies().executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK
    f = FichierModule[DonneesEpidemies].model_validate_json(publieur.chemin("epidemies").read_text())
    assert f.meta.licence == "Licence Ouverte 2.0" and len(f.donnees.indicateurs) == 3
