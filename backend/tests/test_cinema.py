import re
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import httpx
import pytest
import respx
from PIL import Image

from cesson.collecteurs.cinema import (URL_FILMS_SITE, URL_PLAN_SITE, URL_SEANCES_SITE, URL_SITE, lire_site, reunir, CollecteurCinema, DonneesCinema, completer_par_le_journal, grille_du_mois,
                                      grilles_du_site, id_drive, programmes_du_site, lire_grille, lire_journal, nettoyer_titre, programmes_utiles,
                                      cle)
from cesson.collecteurs import cinema
from cesson.collecteurs.fiches_films import Fiche
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.horaires import PARIS
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Séances publiées par le site de la salle le 2 décembre 2026 (API de la plateforme), et son plan.
SEANCES_SITE = (Path(__file__).parent / "fixtures" / "cinema" / "seances_site_decembre_2026.json").read_text()
FILMS_SITE = (Path(__file__).parent / "fixtures" / "cinema" / "films_site_decembre_2026.json").read_text()
PLAN_SITE = (Path(__file__).parent / "fixtures" / "cinema" / "plan_site.xml").read_text()


def jpeg(largeur=300, hauteur=450):
    import io
    sortie = io.BytesIO()
    Image.new("RGB", (largeur, hauteur), "navy").save(sortie, "JPEG")
    return sortie.getvalue()


def site_des_seances(mock, disponible=True, affiches=False):
    """Le site de la salle simulé ; ses affiches ne sont demandées qu'avec `fiches_du_site`."""
    if disponible:
        mock.get(URL_SEANCES_SITE).mock(return_value=httpx.Response(200, text=SEANCES_SITE))
        mock.get(URL_FILMS_SITE).mock(return_value=httpx.Response(200, text=FILMS_SITE))
        mock.get(URL_PLAN_SITE).mock(return_value=httpx.Response(200, text=PLAN_SITE))
        if affiches:
            mock.get(url__startswith="https://all.web.img.acsta.net/").mock(return_value=httpx.Response(200, content=jpeg()))
    else:
        mock.get(URL_SEANCES_SITE).mock(return_value=httpx.Response(404))


# Grille réelle publiée par le cinéma Le Sévigné pour novembre 2026 (PDF tiré d'un tableur).
PDF = (Path(__file__).parent / "fixtures" / "cinema" / "grille_novembre_2026.pdf").read_bytes()
MAINTENANT = datetime(2026, 11, 15, 10, 0, tzinfo=timezone.utc)


def films():
    g = lire_grille(PDF, date(2026, 11, 15))
    return {nettoyer_titre(f["titre"])[0]: f for f in g["films"]}, g


def heures(f):
    return sorted(s.debut.strftime("%d/%m %Hh%M") for s in f["seances"])


def test_toutes_les_seances_au_bon_jour():
    f, _ = films()
    assert len(f) == 17
    assert heures(f["L’affaire Marie-Claire"]) == ["04/11 20h30", "06/11 20h30", "07/11 15h00", "08/11 17h30", "10/11 20h30"]
    assert heures(f["La gradiva"]) == ["12/11 20h30", "14/11 20h30", "15/11 20h30"]
    # Semaine à cheval sur deux mois : le « M 1 » est le 1er décembre.
    assert "01/12 20h30" in heures(f["Un bon petit soldat"])


def test_titres_sur_deux_lignes_et_etiquettes():
    f, _ = films()
    assert "Shaun le mouton : la bêêête d’Halloween" in f
    assert "La bataille de Gaulle – Partie 2 : J’écris ton nom" in f
    assert nettoyer_titre("L’affaire Marie-Claire Sortie Nationale") == ("L’affaire Marie-Claire", False, True)
    assert nettoyer_titre("Hope – VO") == ("Hope", True, False)


def test_tarif_particulier_et_note():
    f, g = films()
    moulin = {s.debut.strftime("%d/%m %Hh%M"): s for s in f["Moulin"]["seances"]}
    assert moulin["21/11 14h30"].tarif == "4,50 €" and moulin["20/11 20h30"].tarif is None
    assert f["Le monde à l’envers"]["seances"][0].tarif == "4,50 €"
    taxi = f["Taxi driver (1976)"]["seances"][0]
    assert taxi.note == "Présenté par Eddy Francheteau, programmateur du ciné-club"
    # L'annonce est dans la rangée du film du dimanche matin : elle devient sa note, au lieu d'une annonce sans titre.
    assert f["Le monde à l’envers"]["seances"][0].note == (
        "Cycle « Mon p’tit Ciné » en partenariat avec l’association « CinéMA 35 » : un dimanche matin "
        "par mois, rendez-vous ciné des tout-p’tits brétilliens")
    assert g["annonces"] == []
    assert g["tarifs"].startswith("tarifs : plein 8€")


SITE = (Path(__file__).parent / "fixtures" / "cinema" / "site_extrait.html").read_text()


def test_grille_du_mois_lue_sur_le_site():
    grilles = grilles_du_site(SITE)
    assert grilles == [(date(2026, 11, 1), "https://drive.google.com/file/d/1-g688Vqf7EgjO3ImJRD43F3Bb1mLaZU3/view?usp=sharing")]
    decembre = grilles + [(date(2026, 12, 1), "https://drive.google.com/file/d/DEC/view")]
    assert grille_du_mois(decembre, date(2026, 11, 28)).endswith("1-g688Vqf7EgjO3ImJRD43F3Bb1mLaZU3/view?usp=sharing")
    assert grille_du_mois(decembre, date(2026, 12, 1)) == "https://drive.google.com/file/d/DEC/view"
    assert grille_du_mois([], date(2026, 12, 1)) is None


def test_lien_drive():
    assert id_drive("https://drive.google.com/file/d/1-g688Vqf7EgjO3ImJRD43F3Bb1mLaZU3/view") == "1-g688Vqf7EgjO3ImJRD43F3Bb1mLaZU3"


def test_publication_seances_a_venir(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=SITE))
        mock.get("https://drive.google.com/uc").mock(return_value=httpx.Response(200, content=PDF))
        site_des_seances(mock, disponible=False)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK, r.erreur  # sans les séances du site : programme publié, sans liens
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    assert d.salle == "Cinéma Le Sévigné"
    # Seulement les films qui ont encore une séance, le premier étant celui de la séance la plus proche.
    assert "Karma" not in {x.titre for x in d.films}
    assert all(s.debut.date() >= date(2026, 11, 15) for x in d.films for s in x.seances)
    debuts = [x.seances[0].debut for x in d.films]
    assert debuts == sorted(debuts)


def test_fichier_qui_n_est_pas_un_pdf(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(503))
        mock.get("https://drive.google.com/uc").mock(return_value=httpx.Response(200, text="<html>Connexion requise</html>"))
        site_des_seances(mock, disponible=False)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.ERREUR


# Journal réel de décembre 2026 : une fiche par film, séances en toutes lettres, récapitulatif en dernière page.
JOURNAL = (Path(__file__).parent / "fixtures" / "cinema" / "journal_decembre_2026.pdf").read_bytes()


def films_du_journal():
    return {f["titre"]: f for f in lire_journal(JOURNAL, date(2026, 11, 29))["films"]}


def test_journal_toutes_les_seances():
    f = films_du_journal()
    assert len(f) == 24
    assert sum(len(x["seances"]) for x in f.values()) == 63
    assert heures(f["Camembert"]) == ["04/12 20h30", "05/12 17h30", "06/12 15h00"]
    # Deux fiches par page : chaque moitié garde ses séances.
    assert heures(f["La bataille de Gaulle – Partie 1 : L’âge de fer"]) == ["19/12 14h00"]
    assert heures(f["La bataille de Gaulle – Partie 2 : J’écris ton nom"]) == ["20/12 14h00"]
    # Un film sur deux semaines (deux fiches) n'en fait qu'un ; les séances de janvier sont en 2027.
    assert max(s.debut for s in f["Changer l’eau des fleurs"]["seances"]).strftime("%d/%m/%Y %Hh%M") == "02/01/2027 17h30"
    assert f["Mariage au goût d’orange"]["seances"][0].debut.year == 2027


def test_journal_coquille_de_mois_corrigee_par_le_jour():
    # « Dimanche 6 novembre » dans les séances du 2 au 8 décembre : le 6 novembre est un vendredi.
    assert heures(films_du_journal()["L’affaire Marie-Claire"]) == ["06/12 20h30"]


def test_journal_versions_tarifs_et_notes():
    f = films_du_journal()
    dune = {s.debut.strftime("%d/%m"): s.version for s in f["Dune : Troisième partie"]["seances"]}
    assert dune["16/12"] == "VO" and dune["19/12"] == "VF" and len(dune) == 10
    assert f["Dune : Troisième partie"]["sortie_nationale"] and not f["Dune : Troisième partie"]["vo"]
    assert f["Paper Tiger"]["vo"] and f["Paper Tiger"]["seances"][0].version is None
    braves = {s.debut.strftime("%d/%m"): s.tarif for s in f["Les braves (coward)"]["seances"]}
    assert braves == {"02/12": None, "05/12": "4,50 €", "08/12": None}
    assert f["Carmen, l’oiseau rebelle"]["seances"][1].tarif == "5,00 €"
    assert f["Astérix : Le royaume de Nubie"]["seances"][0].note == "La séance est suivie d’un goûter"
    assert f["Faire santé commune"]["seances"][0].note.startswith("Séance en présence de Mathilde Syre, réalisatrice")
    ernest = f["Le noël d’Ernest et Célestine"]["seances"]
    assert ernest[0].note == "Ciné goûter co-organisé par le distributeur du film KMBO FILMS"
    assert ernest[1].note.startswith("Cycle « Mon p’tit Ciné »") and ernest[1].tarif == "4,50 €"


def test_journal_lien_du_site():
    page = ('<a href="https://drive.google.com/file/d/JOURNAL/view?usp=sharing" title="Journal décembre">J</a>'
            '<a href="https://drive.google.com/file/d/LIVRET/view" title="livret novembre 26">L</a>'
            '<a href="https://drive.google.com/file/d/GRILLE/view" title="grille novembre 26">G</a>')
    grilles = dict(grilles_du_site(page, date(2026, 11, 29)))
    assert grilles[date(2026, 11, 1)].endswith("/GRILLE/view")  # la grille passe avant le livret
    assert grilles[date(2026, 12, 1)].endswith("/JOURNAL/view?usp=sharing")
    assert grille_du_mois(list(grilles.items()), date(2026, 12, 1)).endswith("/JOURNAL/view?usp=sharing")
    # Sans année, en janvier, « décembre » est le mois qui vient de finir.
    assert list(dict(grilles_du_site(page, date(2027, 1, 2))))[0] == date(2026, 12, 1)


def test_publication_depuis_le_journal(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    site = '<a href="https://drive.google.com/file/d/1KtdmP0jdqedDv34IKGAUVpXgeouGRa6e/view" title="Journal décembre">J</a>'
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=site))
        mock.get("https://drive.google.com/uc").mock(return_value=httpx.Response(200, content=JOURNAL))
        site_des_seances(mock)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, datetime(2026, 12, 10, 10, 0, tzinfo=timezone.utc))
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    assert d.films[0].titre == "Demain je tombe amoureux"  # le 10 à 20h30
    assert "Camembert" not in {x.titre for x in d.films}
    # « Sortie nationale » : le 16 décembre seulement, pas aux séances suivantes.
    dune = [x for x in d.films if x.titre == "Dune : Troisième partie"]
    assert [x.sortie_nationale for x in dune] == [True, False]
    assert {s.debut.astimezone(PARIS).date() for s in dune[0].seances} == {date(2026, 12, 16)}
    assert all(s.debut.astimezone(PARIS).date() > date(2026, 12, 16) for s in dune[1].seances)
    assert {s.version for x in dune for s in x.seances} == {"VO", "VF"}
    # Réservation : chaque séance de décembre en vente a son lien, chaque film sa page sur le site.
    decembre = [s for x in d.films for s in x.seances if s.debut.month == 12]
    assert decembre and all(s.reservation and s.reservation.startswith("https://tickets.allocine.fr/") for s in decembre)
    assert all(s.reservation is None for x in d.films for s in x.seances if s.debut.year == 2027)
    en_vente = [x for x in d.films if any(s.debut.month == 12 for s in x.seances)]
    assert en_vente and all(re.fullmatch(r"https://www\.cinesevigne\.fr/movies/\d+-[a-z0-9-]+/", x.page_salle or "")
                            for x in en_vente)
    assert all(x.page_salle is None for x in d.films if x not in en_vente)  # séances de janvier pas encore en vente


def test_sortie_nationale_le_jour_meme_seulement():
    from cesson.collecteurs.cinema import Seance
    seances = [Seance(debut=datetime(2026, 12, j, 20, 30, tzinfo=PARIS)) for j in (15, 16, 17, 26)]

    def etiquettes(detail, jour, seances=seances):
        film = {"titre": "Film", "sortie_nationale": True, "seances": seances, "detail": detail}
        brut = {"grille": {"films": [film], "annonces": [], "tarifs": None}, "lien": URL_SITE}
        d = CollecteurCinema().convertir(brut, datetime(2026, 12, jour, 9, 0, tzinfo=timezone.utc))
        return {s.debut.day: x.sortie_nationale for x in d.films for s in x.seances}

    sortie = {"release": "2026-12-16"}
    assert etiquettes(sortie, 10) == {15: False, 16: True, 17: False, 26: False}  # avant-première comprise
    assert etiquettes(sortie, 17) == {17: False, 26: False}
    # Sans date de sortie : la première séance, si c'est un mercredi ; sinon, dans le doute, rien.
    assert etiquettes(None, 10, seances[1:]) == {16: True, 17: False, 26: False}
    assert etiquettes(None, 17, seances[1:]) == {17: False, 26: False}
    assert not any(etiquettes(None, 10).values())  # un mardi : avant-première


def test_avant_premiere():
    from cesson.collecteurs.cinema import Seance

    def lire(detail, notes, fiche=None):
        seances = [Seance(debut=datetime(2026, 12, j, 20, 30, tzinfo=PARIS), note=n) for j, n in notes.items()]
        # Rien dans le programme : la date du site suffit pour l'avant-première comme pour le jour de la sortie.
        site = [{"id": "1", "titre": "Film", "vo": False, "page_salle": None, "seances": seances, "detail": detail}]
        d = CollecteurCinema().convertir({"grille": reunir(site, None), "lien": URL_SITE, "fiches": {"Film": fiche} if fiche else {}},
                                         datetime(2026, 12, 10, 9, 0, tzinfo=timezone.utc))
        return {s.debut.day: (x.avant_premiere, x.sortie_nationale, s.note) for x in d.films for s in x.seances}

    assert lire({"release": "2026-12-16"}, {13: None, 15: "En présence de l'équipe", 16: None, 17: "Débat"}) == {
        13: (True, False, "Avant-première"), 15: (True, False, "Avant-première. En présence de l'équipe"),
        16: (False, True, None), 17: (False, False, "Débat")}
    # Sans date sur le site : celle de TMDB. Avec les deux, celle du site.
    fiche = Fiche(tmdb=1, titre="Film", sortie_france=date(2026, 12, 16), page_tmdb="https://tmdb/1")
    assert lire({}, {15: None, 16: None, 17: None}, fiche) == {
        15: (True, False, "Avant-première"), 16: (False, True, None), 17: (False, False, None)}
    assert lire({"release": "2026-12-09"}, {15: None, 16: None}, fiche) == {15: (False, False, None), 16: (False, False, None)}
    # Date de sortie inconnue : seulement si le programme le dit.
    assert lire({}, {13: "Avant-première suivie d'un débat", 16: None}) == {
        13: (True, False, "Avant-première suivie d'un débat"), 16: (False, False, None)}


def test_sortie_nationale_chaque_jour_avec_chaque_source():
    """Les vrais programmes de novembre et décembre 2026, rejoués jour par jour, avec le site, les PDF ou les deux :
    l'étiquette n'apparaît que le jour de la sortie."""
    import json
    from cesson.collecteurs.cinema import fusionner
    journal, grille = lire_journal(JOURNAL, date(2026, 11, 29)), lire_grille(PDF, date(2026, 11, 29))
    site = lire_site(json.loads(SEANCES_SITE), json.loads(FILMS_SITE), PLAN_SITE)
    sorties = {"laffairemarieclaire": date(2026, 11, 4), "1518": date(2026, 11, 11), "unbonpetitsoldat": date(2026, 11, 25),
               "dunetroisiemepartie": date(2026, 12, 16)}
    vus = set()
    for avec_site, pdfs in ((True, [journal, grille]), (True, [journal]), (True, []), (False, [journal, grille]),
                            (False, [journal]), (False, [grille])):
        for n in range(60):
            jour = date(2026, 11, 4) + timedelta(days=n)
            # Le site n'annonce que les séances à venir.
            a_venir = [f for f in (dict(f, seances=[s for s in f["seances"] if s.debut.date() >= jour]) for f in site)
                       if f["seances"]] if avec_site else []
            g = reunir(a_venir, fusionner(pdfs) if pdfs else None)
            if not any(s.debut.date() >= jour for f in g["films"] for s in f["seances"]):
                continue
            maintenant = datetime(jour.year, jour.month, jour.day, 8, tzinfo=PARIS)
            for f in CollecteurCinema().convertir({"grille": g, "lien": URL_SITE}, maintenant).films:
                assert not f.avant_premiere  # aucune dans ces deux mois
                if f.sortie_nationale:
                    assert {s.debut.astimezone(PARIS).date() for s in f.seances} == {sorties[cle(f.titre)]}, (jour, f.titre)
                    vus.add(cle(f.titre))
    assert vus == set(sorties)  # et elle apparaît bien ce jour-là


def test_lire_site():
    import json
    films = {f["titre"]: f for f in lire_site(json.loads(SEANCES_SITE), json.loads(FILMS_SITE), PLAN_SITE)}
    camembert = films["Camembert"]
    s = next(x for x in camembert["seances"] if x.debut == datetime(2026, 12, 4, 20, 30, tzinfo=PARIS))
    assert s.reservation == "https://tickets.allocine.fr/cesson-sevigne/reserver/r/12400"
    assert camembert["page_salle"] == "https://www.cinesevigne.fr/movies/316136-camembert/"
    # Un film en VO et en VF : la version de chaque séance ; sinon rien (comme dans le programme).
    assert any({x.version for x in f["seances"]} == {"VO", "VF"} for f in films.values())
    assert all(x.version is None for x in camembert["seances"])
    assert sum(len(f["seances"]) for f in films.values()) == 56
    assert lire_site({}, [], "") == []


def test_reunir_site_et_programme():
    """Le site fait foi pour les séances en vente ; le PDF ajoute tarifs, notes et les séances pas encore en vente."""
    import json
    from cesson.collecteurs.cinema import Seance
    site = lire_site(json.loads(SEANCES_SITE), json.loads(FILMS_SITE), PLAN_SITE)
    d = lambda j, h, m: datetime(j.year, j.month, j.day, h, m, tzinfo=PARIS)  # noqa: E731
    programme = {"films": [
        {"titre": "Camembert", "seances": [Seance(debut=d(date(2026, 12, 4), 20, 30), tarif="4,50 €", note="Débat"),
                                           Seance(debut=d(date(2026, 12, 9), 18, 0)),  # absente du site : écartée
                                           Seance(debut=d(date(2027, 1, 3), 15, 0))]},  # pas encore en vente
        {"titre": "Film de janvier Sortie nationale", "seances": [Seance(debut=d(date(2027, 1, 6), 20, 30))]},
    ], "annonces": ["Fermé le 25"], "tarifs": "7 €"}
    r = reunir(site, programme)
    camembert = next(f for f in r["films"] if f["titre"] == "Camembert")
    heures = [s.debut for s in camembert["seances"]]
    assert d(date(2026, 12, 9), 18, 0) not in heures and heures[-1] == d(date(2027, 1, 3), 15, 0)
    s = next(s for s in camembert["seances"] if s.debut == d(date(2026, 12, 4), 20, 30))
    assert (s.tarif, s.note, s.reservation is not None) == ("4,50 €", "Débat", True)
    janvier = next(f for f in r["films"] if f["titre"] == "Film de janvier")
    assert janvier["sortie_nationale"] and janvier["seances"][0].reservation is None
    assert r["annonces"] == ["Fermé le 25"] and r["tarifs"] == "7 €"
    assert reunir([], programme) is programme


def grille_de_janvier():
    g = lire_grille((Path(__file__).parent / "fixtures" / "cinema" / "grille_janvier_2027.pdf").read_bytes(), date(2026, 12, 31))
    return g, {nettoyer_titre(f["titre"])[0]: f for f in g["films"]}


def test_grille_de_janvier_un_film_par_rangee_du_tableau():
    g, f = grille_de_janvier()
    assert len(f) == 24 and sum(len(x["seances"]) for x in f.values()) == 45
    # Deux films que l'espacement des lignes ne séparait pas, et un titre coupé en deux.
    assert heures(f["L’âge de glace : le réveil du volcan"]) == ["31/01 15h00"]
    assert heures(f["Adieu Monsieur Haffmann"]) == ["30/01 15h00"]
    assert heures(f["Le merveilleux hiver de Tom le chat"]) == ["17/01 10h30"]
    assert heures(f["Les misérables"]) == ["29/01 20h00"]


def test_grille_de_janvier_versions_et_notes():
    g, f = grille_de_janvier()
    assert [s.version for s in f["I play Rocky"]["seances"]] == ["VF", "VO"]
    assert f["Mysterious skin (2004)"]["seances"][0].note == \
        "Soirée ciné-club. Présenté par Eddy Francheteau, programmateur du ciné-club"
    assert f["L’âge de glace : le réveil du volcan"]["seances"][0].note == "Avant-première"
    assert f["Les misérables"]["seances"][0].note == "En présence du réalisateur Fred Cavayé"
    # Une annonce dans la rangée d'un film parle de ce film.
    assert f["Adieu Monsieur Haffmann"]["seances"][0].note.startswith("La projection sera suivie d’une masterclass")
    assert f["Le merveilleux hiver de Tom le chat"]["seances"][0].note.startswith("Cycle « Mon p’tit Ciné »")
    assert g["annonces"] == []


def test_seance_mal_datee_corrigee_a_la_main():
    g, f = grille_de_janvier()
    correction = [{"film": "Les misérables", "annoncee": "2027-01-29T20:00", "corrigee": "2027-01-30T20:00"}]
    cinema.corriger(g, correction)
    assert heures(f["Les misérables"]) == ["30/01 20h00"]
    assert f["Les misérables"]["seances"][0].note == "En présence du réalisateur Fred Cavayé"
    assert heures(f["Le faux soir"]) == ["28/01 14h30", "29/01 20h30", "31/01 20h30"]
    cinema.corriger(g, correction)  # programme déjà corrigé par la salle : rien ne bouge
    assert heures(f["Les misérables"]) == ["30/01 20h00"]


def test_journal_une_date_impossible_n_ecarte_que_sa_seance(monkeypatch):
    # Le journal de janvier 2027 annonce « Samedi 31 janvier », un dimanche.
    vraie = cinema._date_seance
    monkeypatch.setattr(cinema, "_date_seance", lambda j, n, *a: None if (j.lower(), n) == ("dimanche", 6) else vraie(j, n, *a))
    f = films_du_journal()
    assert "06/12 20h30" not in heures(f["L’affaire Marie-Claire"]) and len(f) > 15
    monkeypatch.setattr(cinema, "_date_seance", lambda *a: None)
    with pytest.raises(ErreurValidation):
        films_du_journal()


def test_conferences_seules_en_vente_n_effacent_pas_le_film_du_soir():
    # 31 décembre 2026 : le site ne vend que les conférences des 6 et 20 janvier.
    site = [_du_site("1", "Australie", [_seance(1, 6, 14)]), _du_site("2", "Îles éoliennes", [_seance(1, 20, 14)])]
    programme = {"films": [{"titre": "Je vois des immeubles", "seances": [_seance(1, 6, 20)]}], "annonces": [], "tarifs": None}
    assert "Je vois des immeubles" in {f["titre"] for f in reunir(site, programme)["films"]}


def test_conference_vendue_d_avance_n_efface_pas_les_films():
    """Fin décembre 2026 : le site vend jusqu'au 30/12, puis seulement les conférences des 6 et 20/01. Les films du 2 au
    5 janvier, annoncés par le programme, restent ; La bola negra, en VO sur le site, passe aussi en VF."""
    from cesson.collecteurs.cinema import Seance

    def s(j, h, m=0, **k):
        return Seance(debut=datetime(2027 if j < 25 else 2026, 1 if j < 25 else 12, j, h, m, tzinfo=PARIS), **k)

    def du_site(ident, titre, seances, vo=False):
        return {"id": ident, "titre": titre, "vo": vo, "seances": seances, "page_salle": None, "detail": None}

    site = [du_site("1", "La Bola Negra", [s(30, 20, 30, reservation="https://billets/1")], vo=True),
            du_site("2", "Carmen, l’oiseau rebelle", [s(28, 15), s(30, 15)]),
            du_site("3", "Connaissance du Monde : Australie", [s(6, 14, 30)]),
            du_site("4", "Connaissance du monde : Les îles éoliennes", [s(20, 14, 30)])]
    programme = {"films": [
        {"titre": "La bola negra", "seances": [s(30, 20, 30, version="VO"), s(2, 20, 30, version="VO"), s(3, 17, 15, version="VF"),
                                                 s(5, 20, 30, version="VO")]},
        # Le 29 et le 30 sont couverts par le site : séances annulées, écartées.
        {"titre": "Carmen, l’oiseau rebelle", "seances": [s(29, 18), s(30, 15), s(30, 18), s(2, 15, tarif="5,00 €"), s(3, 15)]},
        {"titre": "Mariage au goût d’orange", "seances": [s(3, 20, 30), s(4, 20, 30)]},
    ], "annonces": [], "tarifs": None}
    films = {f["titre"]: f for f in reunir(site, programme)["films"]}
    bola, carmen = films["La Bola Negra"], films["Carmen, l’oiseau rebelle"]
    assert not bola["vo"]
    assert [(x.debut.day, x.version) for x in bola["seances"]] == [(30, "VO"), (2, "VO"), (3, "VF"), (5, "VO")]
    assert bola["seances"][0].reservation == "https://billets/1"
    assert [(x.debut.day, x.debut.hour, x.tarif) for x in carmen["seances"]] == [
        (28, 15, None), (30, 15, None), (2, 15, "5,00 €"), (3, 15, None)]
    assert [x.debut.day for x in films["Mariage au goût d’orange"]["seances"]] == [3, 4]


def _seance(mois, jour, heure, **k):
    from cesson.collecteurs.cinema import Seance
    return Seance(debut=datetime(2027, mois, jour, heure, tzinfo=PARIS), **k)


def _du_site(ident, titre, seances, vo=False):
    return {"id": ident, "titre": titre, "vo": vo, "seances": seances, "page_salle": None, "detail": None}


def test_version_inconnue_du_programme_sans_etiquette():
    """Le site vend le film en VO et en VF ; la grille annonce d'autres dates sans dire la version : aucune étiquette."""
    site = [_du_site("1", "Dune", [_seance(1, 10, 20, version="VO"), _seance(1, 11, 20, version="VF")])]
    programme = {"films": [{"titre": "Dune", "seances": [_seance(2, 10, 20), _seance(2, 12, 20)]}], "annonces": [], "tarifs": None}
    (dune,) = reunir(site, programme)["films"]
    assert [s.version for s in dune["seances"]] == ["VO", "VF", None, None]
    # Site en VO seulement, programme : une séance VF, une sans version.
    site = [_du_site("1", "Dune", [_seance(1, 10, 20)], vo=True)]
    programme["films"][0]["seances"] = [_seance(2, 10, 20, version="VF"), _seance(2, 12, 20)]
    (dune,) = reunir(site, programme)["films"]
    assert not dune["vo"] and [s.version for s in dune["seances"]] == ["VO", "VF", None]


@pytest.mark.parametrize("jour_conference", [6, 7, 8, 20])
def test_conference_proche_n_efface_ni_son_jour_ni_les_precedents(jour_conference):
    site = [_du_site("1", "Carmen", [_seance(1, 2, 15), _seance(1, 5, 15)]),
            _du_site("2", "Connaissance du monde", [_seance(1, jour_conference, 14)])]
    films = [{"titre": "Dune", "seances": [_seance(1, j, 20) for j in (4, 6, 7, 8, 20)]},
             {"titre": "Connaissance du monde", "seances": [_seance(1, jour_conference, 14)]}]
    res = {f["titre"]: f for f in reunir(site, {"films": films, "annonces": [], "tarifs": None})["films"]}
    assert [s.debut.day for s in res["Dune"]["seances"]] == [6, 7, 8, 20]  # le 4, en vente : séance annulée
    assert len(res["Connaissance du monde"]["seances"]) == 1


def test_sortie_nationale_apres_une_avant_premiere_annoncee():
    from cesson.collecteurs.cinema import jour_de_sortie
    avant = _seance(1, 5, 20, note="Avant-première en présence du réalisateur")
    assert jour_de_sortie({"seances": [avant, _seance(1, 6, 20)]}, None, True) == date(2027, 1, 6)
    assert jour_de_sortie({"seances": [avant, _seance(1, 7, 20)]}, None, True) is None  # un jeudi : dans le doute, rien
    assert jour_de_sortie({"seances": [avant]}, None, True) is None


def test_journal_fiche_et_affiche_d_un_film_inconnu_de_tmdb(tmp_path):
    g = lire_journal(JOURNAL, date(2026, 11, 29))
    fsc = next(f for f in g["films"] if f["titre"] == "Faire santé commune")["fiche_pdf"]
    assert fsc["realisateurs"] == ["Mathilde Syre"] and fsc["duree_min"] == 65
    assert fsc["synopsis"].startswith("Dans le quartier prioritaire de Vaulx en Velin")  # césure « prio- » recollée
    assert "Ensemble, ils défendent" in fsc["synopsis"]  # espace oubliée après la virgule
    marie_claire = next(f for f in g["films"] if f["titre"] == "L’affaire Marie-Claire")["fiche_pdf"]
    assert "un procès hors norme secoue la France entière" in marie_claire["synopsis"]  # ligne justifiée lettre à lettre
    assert marie_claire["distribution"] == ["Charlotte Gainsbourg", "Cécile de France", "Grégory Gadebois"]

    dune_tmdb = Fiche(tmdb=1, titre="Dune", affiche="affiches/1.jpg", synopsis="…", page_tmdb="https://tmdb/1")
    fiches = completer_par_le_journal(g, {"Dune : Troisième partie": dune_tmdb}, tmp_path, "https://programme",
                                      {"Faire santé commune", "Dune : Troisième partie"})
    assert set(fiches) == {"Faire santé commune", "Dune : Troisième partie"}
    assert fiches["Dune : Troisième partie"] == dune_tmdb  # la fiche TMDB complète reste telle quelle
    f = fiches["Faire santé commune"]
    assert f.tmdb == 0 and f.page_tmdb == "https://programme" and f.resume.startswith("Dans le quartier prioritaire")
    assert re.fullmatch(r"affiches/\d{16}\.jpg", f.affiche)
    im = Image.open(tmp_path / f.affiche)
    assert im.mode == "RGB" and im.size == (172, 230)  # plus petite que 185 px : gardée telle quelle
    assert im.getpixel((92, 20))[0] > 200  # fond clair de l'affiche : couleurs CMJN non inversées

    # Le film ne passe plus : son affiche est retirée, celles de TMDB restent.
    (tmp_path / "affiches" / "103.jpg").write_bytes(b"tmdb")
    completer_par_le_journal(g, {}, tmp_path, "https://programme", set())
    assert [p.name for p in (tmp_path / "affiches").iterdir()] == ["103.jpg"]


def test_transition_entre_deux_mois(tmp_path):
    """Le 29 novembre, la grille de novembre s'arrête au 1er décembre : le journal de décembre, déjà en ligne, donne
    la suite, pour toujours voir au moins une semaine de séances."""
    site = ('<a href="https://drive.google.com/file/d/GRILLE_NOVEMBRE/view" title="grille novembre 26">G</a>'
            '<a href="https://drive.google.com/file/d/JOURNAL_DECEMBRE/view" title="Journal décembre">J</a>')
    assert programmes_utiles(grilles_du_site(site, date(2026, 11, 29)), date(2026, 11, 29)) == [
        "https://drive.google.com/file/d/GRILLE_NOVEMBRE/view", "https://drive.google.com/file/d/JOURNAL_DECEMBRE/view"]
    # Début décembre : le journal d'abord, la grille de novembre pour le 1er.
    assert programmes_utiles(grilles_du_site(site, date(2026, 12, 1)), date(2026, 12, 1))[0].endswith("JOURNAL_DECEMBRE/view")

    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    pdfs = {"GRILLE_NOVEMBRE": PDF, "JOURNAL_DECEMBRE": JOURNAL}
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=site))
        mock.get("https://drive.google.com/uc").mock(
            side_effect=lambda req: httpx.Response(200, content=pdfs[req.url.params["id"]]))
        site_des_seances(mock)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, datetime(2026, 11, 29, 9, 0, tzinfo=timezone.utc))
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    jours = sorted({s.debut.date() for f in d.films for s in f.seances})
    assert jours[0] == date(2026, 11, 29) and date(2026, 12, 1) in jours and jours[-1] == date(2027, 1, 5)
    assert sum(1 for j in jours if j <= date(2026, 12, 6)) >= 7
    assert d.grille.endswith("GRILLE_NOVEMBRE/view")  # le programme du mois en cours
    # Un film des deux programmes n'apparaît qu'une fois, avec les séances de chacun (le jour d'une sortie nationale à part).
    entrees = [(cle(f.titre), f.sortie_nationale) for f in d.films]
    assert len(entrees) == len(set(entrees))


def test_grille_en_images_le_journal_prend_le_relais(tmp_path):
    """2 déc. 2026 : le site publie une « Grille décembre1 » faite d'images (sans texte) à côté du journal lisible."""
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    site = ('<a href="https://drive.google.com/file/d/JOURNAL_DECEMBRE/view" title="Journal décembre">J</a>'
            '<a href="https://drive.google.com/file/d/GRILLE_IMAGES/view" title="Grille décembre1">G</a>'
            '<a href="https://drive.google.com/file/d/GRILLE_IMAGES/view" title="grille décembre 2">G</a>')
    import io
    images = io.BytesIO()
    Image.new("RGB", (842, 595), "white").save(images, "PDF")  # une page sans texte, comme la grille scannée
    pdfs = {"JOURNAL_DECEMBRE": JOURNAL, "GRILLE_IMAGES": images.getvalue()}
    assert [l.split("/")[-2] for _, l in programmes_du_site(site, date(2026, 12, 2))] == ["GRILLE_IMAGES", "JOURNAL_DECEMBRE"]
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=site))
        mock.get("https://drive.google.com/uc").mock(
            side_effect=lambda req: httpx.Response(200, content=pdfs[req.url.params["id"]]))
        site_des_seances(mock)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, datetime(2026, 12, 2, 20, 0, tzinfo=timezone.utc))
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    assert d.grille.endswith("JOURNAL_DECEMBRE/view") and d.films


def test_programme_illisible_le_site_suffit(tmp_path):
    """Seule une grille en images est publiée : les séances du site sont publiées, avec leurs fiches et affiches."""
    import io
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    site = '<a href="https://drive.google.com/file/d/GRILLE_IMAGES/view" title="Grille décembre1">G</a>'
    images = io.BytesIO()
    Image.new("RGB", (842, 595), "white").save(images, "PDF")
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=site))
        mock.get("https://drive.google.com/uc").mock(return_value=httpx.Response(200, content=images.getvalue()))
        site_des_seances(mock)
        with httpx.Client() as client:
            r = CollecteurCinema().executer(publieur, sante, client, datetime(2026, 12, 2, 8, 0, tzinfo=timezone.utc))
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    assert d.grille == URL_SITE and d.annonces == []
    assert sum(len(f.seances) for f in d.films) == 56
    # Sans l'accord de l'association, aucune fiche ni affiche tirée du site (TMDB seul, ici sans jeton).
    assert all(f.fiche is None for f in d.films)
    assert not list((publieur.dossier / "affiches").glob("2*.jpg"))


def test_fiches_du_site_avec_accord(tmp_path):
    import io
    saisie = tmp_path / "cinema.yaml"
    saisie.write_text("cinema:\n  nom: Cinéma Le Sévigné\n  fiches_du_site: true\n", encoding="utf-8")
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    site = '<a href="https://drive.google.com/file/d/GRILLE_IMAGES/view" title="Grille décembre1">G</a>'
    images = io.BytesIO()
    Image.new("RGB", (842, 595), "white").save(images, "PDF")
    with respx.mock() as mock:
        mock.get(URL_SITE).mock(return_value=httpx.Response(200, text=site))
        mock.get("https://drive.google.com/uc").mock(return_value=httpx.Response(200, content=images.getvalue()))
        site_des_seances(mock, affiches=True)
        with httpx.Client() as client:
            r = CollecteurCinema(saisie).executer(publieur, sante, client, datetime(2026, 12, 2, 8, 0, tzinfo=timezone.utc))
    assert r.etat == Etat.OK, r.erreur
    d = FichierModule[DonneesCinema].model_validate_json(publieur.chemin("cinema").read_text()).donnees
    braves = next(f for f in d.films if f.titre == "Les Braves (Coward)")
    assert braves.fiche and braves.fiche.tmdb == 0 and braves.fiche.realisateurs == ["Lukas Dhont"]
    assert braves.fiche.duree_min == 127 and braves.fiche.page_tmdb == braves.page_salle
    assert re.fullmatch(r"affiches/2\d{15}\.jpg", braves.fiche.affiche)
    assert (publieur.dossier / braves.fiche.affiche).exists()
