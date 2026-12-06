from datetime import datetime, timezone
from pathlib import Path

import httpx
import pytest
import respx

from cesson.collecteurs.mediatheque import (URL_LISTE, _description, CollecteurMediatheque, DonneesMediatheque, lire_liste,
                                            lire_seances)
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Liste des animations et page de chacune, enregistrées le 6 déc. 2026.
FIXTURES = Path(__file__).parent / "fixtures" / "mediatheque"
LISTE = (FIXTURES / "liste.html").read_text()
PAGES = {f.stem.removeprefix("evenement-"): f.read_text() for f in FIXTURES.glob("evenement-*.html")}
MAINTENANT = datetime(2026, 12, 6, 19, 0, tzinfo=timezone.utc)


def brut(vignettes=None):
    return {"liste": lire_liste(LISTE), "pages": dict(PAGES), "vignettes": vignettes or {}}


def donnees(maintenant=MAINTENANT) -> DonneesMediatheque:
    c = CollecteurMediatheque()
    c.valider(brut())
    return c.convertir(brut(), maintenant)


def test_liste_des_animations():
    liste = lire_liste(LISTE)
    assert [a["id"] for a in liste] == ["1448321", "1510515", "1448370", "1501229", "1448459"]
    assert liste[0]["lien"] == "https://www.billetweb.fr/atelier-decriture211"  # sans les paramètres d'affichage
    assert liste[0]["image"] == "https://www.billetweb.fr/files/event/150/1448321.jpg"
    assert liste[2]["mots_cles"] == ["lecture", "atelier artistique"]  # « médiathèque, bibliothèque » retirés


def test_seances_en_heure_universelle():
    d = donnees()
    ecriture = d.animations[0]
    assert ecriture.titre == "Atelier d'écriture créative"
    # 17h30 UTC = 18h30 à Paris en hiver ; 16h30 UTC = 18h30 aussi en avril (heure d'été).
    assert ecriture.seances[0].debut.isoformat() == "2026-12-08T17:30:00+00:00"
    assert ecriture.seances[0].fin.isoformat() == "2026-12-08T19:30:00+00:00"
    assert len(ecriture.seances) == 6  # six au plus
    assert ecriture.description == "Partez en écriture... Chaque mois, Aurélie vous propose un voyage immobile. À partir de 15 ans."


def test_ordre_par_prochaine_seance_et_fin_absente():
    d = donnees()
    assert [a.titre for a in d.animations] == [
        "Atelier d'écriture créative", "Atelier numérique : arnaques en ligne, les repérer, s'en protéger",
        "Vacances animées", "Atelier créatif de Noël", "Graines d'histoires"]
    assert d.animations[3].seances[0].fin is None  # Billetweb donne la même heure de début et de fin
    long = _description("mot " * 200)  # une longue description est coupée à un mot entier
    assert len(long) <= 301 and long.endswith("mot…")


def test_seance_passee_retiree():
    d = donnees(datetime(2026, 12, 9, 12, 0, tzinfo=timezone.utc))
    ecriture = next(a for a in d.animations if a.id == "1448321")
    assert ecriture.seances[0].debut.date().isoformat() == "2027-01-05"
    assert d.animations[0].id == "1510515"


def test_animation_sans_seance_a_venir_absente():
    d = donnees(datetime(2026, 12, 24, 12, 0, tzinfo=timezone.utc))
    assert "1501229" not in [a.id for a in d.animations]  # atelier de Noël, une seule séance le 23


def test_page_qui_a_change_refusee():
    with pytest.raises(ErreurValidation):
        lire_liste("<html><body>Nos prochaines animations</body></html>")
    b = brut()
    b["pages"]["1448321"] = "<html></html>"
    with pytest.raises(ErreurValidation):
        CollecteurMediatheque().valider(b)


def test_liste_vide_acceptee():
    assert lire_liste('<div id="multi_event_list"></div>') == []
    assert lire_seances("<html></html>") == []


def test_collecte_avec_vignettes(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    jpeg = b"\xff\xd8\xff\xe0" + b"0" * 100
    with respx.mock() as mock:
        mock.get(URL_LISTE).mock(return_value=httpx.Response(200, text=LISTE))
        for ident, page in PAGES.items():
            item = next(a for a in lire_liste(LISTE) if a["id"] == ident)
            mock.get(item["lien"]).mock(return_value=httpx.Response(200, text=page))
            mock.get(item["image"]).mock(return_value=httpx.Response(200, content=jpeg))
        c = CollecteurMediatheque()
        c.pause = 0
        with httpx.Client() as client:
            r = c.executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK
    f = FichierModule[DonneesMediatheque].model_validate_json(publieur.chemin("mediatheque").read_text())
    assert f.donnees.animations[0].vignette == "animations/1448321.jpg"
    assert (tmp_path / "public" / "animations" / "1448321.jpg").read_bytes() == jpeg
