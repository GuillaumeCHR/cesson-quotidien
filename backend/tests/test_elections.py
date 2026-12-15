from datetime import date, datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit

import pytest

from cesson.collecteurs.elections import CollecteurElections, lire_prochain
from cesson.commun.collecteur import ErreurValidation

# Fiches réelles de Service-Public.fr du 5 déc. 2026 : F1939 (dates des prochaines élections) et F34240 (inscription
# pour la présidentielle de 2027).
DOSSIER = Path(__file__).parent / "fixtures" / "elections"
BRUT = {"calendrier": (DOSSIER / "F1939.xml").read_text(), "inscription": (DOSSIER / "F34240.xml").read_text()}
MAINTENANT = datetime(2026, 12, 5, 20, 0, tzinfo=timezone.utc)


def donnees(brut=BRUT, maintenant=MAINTENANT):
    c = CollecteurElections()
    c.valider(brut)
    return c.convertir(brut, maintenant)


def test_lire_prochain():
    assert lire_prochain("18 avril et 2 mai 2027") == ([date(2027, 4, 18), date(2027, 5, 2)], 4, 2027)
    assert lire_prochain("le 1 er mars et le 8 mars 2026") == ([date(2026, 3, 1), date(2026, 3, 8)], 3, 2026)
    assert lire_prochain("Mars 2028") == ([], 3, 2028)
    assert lire_prochain("2029") == ([], None, 2029)
    with pytest.raises(ErreurValidation):
        lire_prochain("à préciser")


def test_calendrier_de_la_metropole():
    d = donnees()
    noms = [e.nom for e in d.elections]
    assert noms[0] == "Élection présidentielle"
    p = d.elections[0]
    assert p.tours == [date(2027, 4, 18), date(2027, 5, 2)] and p.precedent == "Avril 2022"  # pas le samedi d'outre-mer
    regionales = next(e for e in d.elections if e.nom == "Élections régionales")
    assert regionales.tours == [] and (regionales.mois, regionales.annee) == (3, 2028)
    assert noms[-1] == "Élections municipales" and d.elections[-1].annee == 2032


def test_inscription_pour_la_presidentielle():
    i = donnees().inscription
    assert i.date_limite == date(2027, 3, 12) and i.date_cas_particuliers == date(2027, 4, 8)
    assert i.lien == "https://www.service-public.gouv.fr/particuliers/vosdroits/F34240"
    assert "présidentielle de 2027" in i.titre


def test_liens_des_teleservices():
    liens = donnees().liens
    assert urlsplit(liens.situation)[:2] == ("https", "situation.elections.interieur.gouv.fr")
    assert urlsplit(liens.inscription)[:2] == ("https", "inscription.elections.interieur.gouv.fr")
    assert "maprocuration" in liens.procuration


def test_apres_la_presidentielle():
    # Le 3 mai 2027, si la fiche n'a pas encore changé : la présidentielle passée disparaît, et l'inscription avec elle.
    d = donnees(maintenant=datetime(2027, 5, 3, 8, 0, tzinfo=timezone.utc))
    assert d.elections[0].nom.startswith("Élections départementales") and d.inscription is None


def test_sans_fiche_d_inscription():
    assert donnees({"calendrier": BRUT["calendrier"], "inscription": None}).inscription is None


def test_tableau_absent_refuse():
    with pytest.raises(ErreurValidation):
        CollecteurElections().valider({"calendrier": "<Publication><Texte/></Publication>", "inscription": None})
