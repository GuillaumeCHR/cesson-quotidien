from datetime import date, datetime, timezone
from pathlib import Path

import pytest

from cesson.collecteurs.football import CollecteurFootball, lire_billetterie, lire_dernier
from cesson.commun.collecteur import ErreurValidation

# Accueil et billetterie du site du club, enregistrés le 26 déc. 2026 (blocs des matchs seulement).
DOSSIER = Path(__file__).parent / "fixtures" / "football"
ACCUEIL = (DOSSIER / "accueil.html").read_text()
BILLETTERIE = (DOSSIER / "billetterie.html").read_text()
MAINTENANT = datetime(2026, 12, 26, 10, 0, tzinfo=timezone.utc)


def donnees(accueil=ACCUEIL, billetterie=BILLETTERIE, maintenant=MAINTENANT):
    brut = {"accueil": accueil, "billetterie": billetterie}
    c = CollecteurFootball()
    c.valider(brut)
    return c.convertir(brut, maintenant)


def test_tous_les_matchs_a_domicile_malgre_les_lettres_cyrilliques():
    ms = lire_billetterie(BILLETTERIE)
    assert [m["tour"] for m in ms] == ["1re journée"] + [f"{n}e journée" for n in (3, 5, 6, 8, 10, 12, 14, 16, 19, 21, 23, 25)]


def test_matchs_restants_avec_l_annee_deduite():
    d = donnees()
    assert d.saison == "2026-2027"
    assert [(m.adversaire, m.debut.strftime("%d/%m/%Y %H:%M")) for m in d.a_venir] == [
        ("Saint-Brieuc Ginglin", "23/01/2027 18:00"), ("Lannion", "13/02/2027 18:00"), ("Vitré", "06/03/2027 18:00"),
        ("AF Virois", "03/04/2027 18:00"), ("Saint-Pierre de Milizac", "17/04/2027 18:00"),
        ("TA Rennes", "01/05/2027 18:00"), ("Saint-Lô", "15/05/2027 18:00")]
    premier = d.a_venir[0]
    assert premier.id == "national-2-12e-journee-saint-brieuc-ginglin" and premier.competition == "National 2"
    assert premier.debut.isoformat() == "2027-01-23T18:00:00+01:00"
    assert premier.billetterie == "https://www.helloasso.com/associations/olympique-club-cessonnais-football"


def test_seul_le_prochain_match_a_domicile_est_reservable():
    assert [bool(m.billetterie) for m in donnees().a_venir] == [True] + [False] * 6
    # Une fois joué, c'est le suivant qui passe en vente.
    apres = donnees(maintenant=datetime(2027, 1, 24, 8, 0, tzinfo=timezone.utc)).a_venir
    assert apres[0].adversaire == "Lannion" and [bool(m.billetterie) for m in apres] == [True] + [False] * 5


def test_dernier_match():
    der = donnees().dernier
    assert (der.adversaire, der.domicile, der.score_cesson, der.score_adversaire) == ("Rennes B", True, 1, 2)
    assert der.date == date(2026, 12, 12) and der.tour == "10e journée"


def test_dernier_match_a_l_exterieur_le_score_est_remis_dans_l_ordre():
    titres = '<div class="team-title">{}</div>'
    a = ACCUEIL.replace(titres.format("OC CESSON"), "@").replace(titres.format("STADE RENNAIS FC"), titres.format("OC CESSON"))
    der = lire_dernier(a.replace("@", titres.format("STADE RENNAIS FC")))
    assert (der.domicile, der.score_cesson, der.score_adversaire) == (False, 2, 1)


def test_match_deplace_l_accueil_l_emporte_et_l_identifiant_reste():
    d = donnees(accueil=ACCUEIL.replace("SAMEDI 23 JANVIER 2027 • 18H00", "DIMANCHE 31 JANVIER 2027 • 15H00"))
    assert len(d.a_venir) == 7
    assert d.a_venir[0].id == "national-2-12e-journee-saint-brieuc-ginglin"
    assert d.a_venir[0].debut.isoformat() == "2027-01-31T15:00:00+01:00"


def test_match_de_coupe_annonce_sur_l_accueil_seulement():
    a = ACCUEIL.replace("NATIONAL 2 (J12)", "COUPE DE FRANCE (7ÈME TOUR)").replace("SAMEDI 23 JANVIER", "SAMEDI 30 JANVIER")
    m = donnees(accueil=a).a_venir[1]
    assert m.competition == "Coupe de France" and m.tour == "7e tour" and m.debut.day == 30


def test_match_commence_reste_a_venir_trois_heures():
    assert donnees(maintenant=datetime(2027, 1, 23, 19, 0, tzinfo=timezone.utc)).a_venir[0].debut.day == 23
    assert donnees(maintenant=datetime(2027, 1, 23, 21, 0, tzinfo=timezone.utc)).a_venir[0].adversaire == "Lannion"


def test_billetterie_d_une_autre_saison_refusee():
    a = ACCUEIL.replace("SAMEDI 23 JANVIER 2027", "SAMEDI 28 AOÛT 2027")
    with pytest.raises(ErreurValidation, match="autre saison"):
        donnees(accueil=a)


def test_pages_sans_match_refusees():
    with pytest.raises(ErreurValidation):
        donnees(billetterie="<html></html>")
    with pytest.raises(ErreurValidation):
        donnees(accueil="<html></html>")
