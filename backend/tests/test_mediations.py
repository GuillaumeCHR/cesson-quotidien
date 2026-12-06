from datetime import datetime, timezone

import pytest
import yaml

from cesson.collecteurs.mediations import SAISIE, CollecteurMediations
from cesson.commun.collecteur import ErreurValidation

MAINTENANT = datetime(2026, 12, 6, 19, 0, tzinfo=timezone.utc)


def brut():
    return yaml.safe_load(SAISIE.read_text(encoding="utf-8"))


def donnees(maintenant=MAINTENANT):
    c = CollecteurMediations()
    b = c.telecharger(None)
    c.valider(b)
    return c.convertir(b, maintenant)


def test_saisie_valide_et_guides():
    d = donnees()
    assert d.annee == "2026-2027"
    assert [g.niveau for g in d.guides] == ["maternelle", "elementaire", "college", "lycee"]


def test_rendez_vous_termines_retires_et_tri():
    d = donnees()
    ids = [r.id for r in d.rendez_vous]
    assert "viva" not in ids and "apres-midi-d-un-foehn" not in ids  # octobre, 3-4 décembre
    assert ids[0] == "expo-clementine-carsberg"  # en cours jusqu'au 17 décembre
    assert ids[-1] == "jacominus-gainsborough"  # sans date : en dernier
    debuts = [r.du for r in d.rendez_vous if not r.sans_date]
    assert debuts == sorted(debuts)


def test_dates_au_bon_jour_de_semaine():
    d = donnees(datetime(2026, 9, 1, tzinfo=timezone.utc))
    jours = {r.id: r for r in d.rendez_vous}
    assert jours["basarkus"].du.weekday() == 3  # « jeudi 4 février »
    assert jours["la-lampe"].du.weekday() == 1  # « mardi 1er juin »
    assert all(s.weekday() == 3 for s in jours["accueil-julie-c-fortier"].seances)  # les jeudis


def test_saisie_incoherente_refusee():
    b = brut()
    b["mediations"]["rendez_vous"][0]["niveaux"] = ["cm2"]
    with pytest.raises(ErreurValidation):
        CollecteurMediations().valider(b)
    b = brut()
    r = b["mediations"]["rendez_vous"][1]
    r["seances"] = [r["au"].replace(year=r["au"].year + 1)]
    with pytest.raises(ErreurValidation):
        CollecteurMediations().valider(b)
    b = brut()
    b["mediations"]["rendez_vous"][0]["lieux"] = "faute de frappe"
    with pytest.raises(ErreurValidation):
        CollecteurMediations().valider(b)
