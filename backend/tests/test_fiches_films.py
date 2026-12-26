import json
from datetime import date, datetime, timedelta, timezone

import httpx
import respx

from cesson.collecteurs.fiches_films import API, IMAGES, SPARQL, WIKIDATA, FichesFilms, choisir, liens_wikidata, titre_et_annee

AUJOURDHUI = date(2026, 11, 18)
MAINTENANT = datetime(2026, 11, 18, 18, 0, tzinfo=timezone.utc)


def r(ident, titre, sortie, popularite=1.0, original=None):
    return {"id": ident, "title": titre, "original_title": original or titre, "release_date": sortie,
            "popularity": popularite}


def test_annee_dans_le_titre():
    assert titre_et_annee("Taxi driver (1976)") == ("Taxi driver", 1976)
    assert titre_et_annee("15/18") == ("15/18", None)
    resultats = [r(1, "Taxi Driver", "2025-03-01", 50), r(103, "Taxi Driver", "1976-02-08", 10)]
    assert choisir(resultats, "Taxi driver", 1976, False, AUJOURDHUI) == 103


def test_sortie_nationale_prend_le_plus_recent():
    resultats = [r(10, "Moulin", "1998-05-01", 30), r(11, "Moulin", "2026-11-12", 2)]
    assert choisir(resultats, "Moulin", None, True, AUJOURDHUI) == 11
    # Sans sortie nationale aussi : le seul sorti depuis moins de six mois.
    assert choisir(resultats, "Moulin", None, False, AUJOURDHUI) == 11
    # Deux homonymes anciens : le nettement plus connu l'emporte.
    anciens = [r(10, "Moulin", "1998-05-01", 30), r(12, "Moulin", "2005-05-01", 2)]
    assert choisir(anciens, "Moulin", None, False, AUJOURDHUI) == 10


def test_doute_pas_de_fiche():
    resultats = [r(1, "Hope", "2019-01-01", 5), r(2, "Hope", "2024-01-01", 4)]
    assert choisir(resultats, "Hope", None, False, AUJOURDHUI) is None
    assert choisir([r(3, "Autre chose", "2020-01-01")], "Hope", None, False, AUJOURDHUI) is None


def test_homonymes_le_seul_recent():
    # « Le monde à l'envers » (Mon p'tit Ciné) : courts métrages de 2026, homonymes de 1998 et 2012 plus connus.
    resultats = [r(1711490, "Le Monde à l'envers", "2026-10-07", 0.36), r(572216, "Le monde à l'envers", "1998-08-14", 0.66),
                 r(162140, "Le monde à l'envers", "2012-01-01", 0.65)]
    assert choisir(resultats, "Le monde à l’envers", None, False, AUJOURDHUI) == 1711490


def test_titre_original_et_typographie():
    resultats = [r(5, "Shaun le Mouton : La Bêêête d'Halloween", "2026-10-15"), r(6, "Shaun le mouton", "2015-02-01", 40)]
    assert choisir(resultats, "Shaun le mouton : la bêêête d’Halloween", None, False, AUJOURDHUI) == 5
    assert choisir([r(7, "Le Jardin", "2020-01-01", original="Gradiva")], "Gradiva", None, False, AUJOURDHUI) == 7


def test_liens_wikidata():
    entite = {"sitelinks": {"frwiki": {"title": "Taxi Driver"}},
              "claims": {"P1265": [{"mainsnak": {"datavalue": {"value": "1405"}}}]}}
    assert liens_wikidata(entite) == {"wikipedia": "https://fr.wikipedia.org/wiki/Taxi_Driver",
                                      "allocine": "https://www.allocine.fr/film/fichefilm_gen_cfilm=1405.html"}


DETAIL = {
    "id": 103, "title": "Taxi Driver", "original_title": "Taxi Driver", "release_date": "1976-02-08", "runtime": 114,
    "overview": "Vétéran du Vietnam, Travis Bickle est chauffeur de taxi la nuit à New York.",
    "poster_path": "/affiche.jpg", "genres": [{"name": "Crime"}, {"name": "Drame"}],
    "credits": {"crew": [{"job": "Director", "name": "Martin Scorsese"}, {"job": "Writer", "name": "Paul Schrader"}],
                "cast": [{"name": n, "order": i} for i, n in enumerate(
                    ["Robert De Niro", "Jodie Foster", "Cybill Shepherd", "Harvey Keitel", "Peter Boyle"])]},
    "release_dates": {"results": [{"iso_3166_1": "US", "release_dates": [{"certification": "R"}]},
                                  {"iso_3166_1": "FR", "release_dates": [
                                      {"certification": "", "type": 1, "release_date": "1976-05-20T00:00:00.000Z"},
                                      {"certification": "12", "type": 3, "release_date": "1976-06-02T00:00:00.000Z"},
                                      {"certification": "", "type": 3, "release_date": "2026-02-04T00:00:00.000Z"}]}]},
    "external_ids": {"wikidata_id": "Q47221"},
}
WD = {"entities": {"Q47221": {"sitelinks": {"frwiki": {"title": "Taxi Driver"}},
                              "claims": {"P1265": [{"mainsnak": {"datavalue": {"value": "1405"}}}]}}}}


def test_fiche_complete_puis_cache(tmp_path, monkeypatch):
    jeton = tmp_path / "tmdb.env"
    jeton.write_text("jeton=eyJessai\n")
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(jeton))
    public, etat = tmp_path / "public", tmp_path / "etat"
    films = [{"titre": "Taxi driver (1976)", "sortie_nationale": False}, {"titre": "Inconnu", "sortie_nationale": False}]
    with respx.mock() as mock:
        recherche = mock.get(f"{API}/search/movie").mock(side_effect=lambda req: httpx.Response(200, json={
            "results": [r(103, "Taxi Driver", "1976-02-08")] if "Taxi" in req.url.params["query"] else []}))
        detail = mock.get(f"{API}/movie/103").mock(return_value=httpx.Response(200, json=DETAIL))
        mock.get(WIKIDATA).mock(return_value=httpx.Response(200, json=WD))
        mock.get(IMAGES + "/affiche.jpg").mock(return_value=httpx.Response(200, content=b"\xff\xd8\xff jpeg"))
        with httpx.Client() as client:
            fiches = FichesFilms(public, etat).completer(client, films, MAINTENANT)
            assert recherche.calls[0].request.headers["Authorization"] == "Bearer eyJessai"
            assert recherche.calls[0].request.url.params["year"] == "1976"
            # Seconde collecte le même jour : tout vient du cache, aucun appel.
            FichesFilms(public, etat).completer(client, films, MAINTENANT + timedelta(hours=12))
            assert recherche.call_count == 2 and detail.call_count == 1
    f = fiches["Taxi driver (1976)"]
    assert "Inconnu" not in fiches
    assert (f.realisateurs, f.duree_min, f.genres, f.classification, f.annee) == (["Martin Scorsese"], 114, ["Crime", "Drame"], "12", 1976)
    assert f.distribution == ["Robert De Niro", "Jodie Foster", "Cybill Shepherd", "Harvey Keitel"]
    assert f.sortie_france == date(1976, 6, 2)  # en salle : ni l'avant-première, ni la reprise
    assert f.titre_original is None and f.affiche == "affiches/103.jpg"
    assert f.resume == "Vétéran du Vietnam, Travis Bickle est chauffeur de taxi la nuit à New York."
    assert (public / "affiches" / "103.jpg").read_bytes().startswith(b"\xff\xd8")
    assert f.allocine.endswith("cfilm=1405.html") and f.wikipedia.endswith("/Taxi_Driver")
    assert json.loads((etat / "fiches_films.json").read_text())["titres"]["inconnu"]["tmdb"] is None


def test_fiche_d_une_ancienne_version_redemandee(tmp_path, monkeypatch):
    """Une fiche en cache sans date de sortie est redemandée ; TMDB muet, elle sert encore."""
    jeton = tmp_path / "tmdb.env"
    jeton.write_text("jeton=eyJessai\n")
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(jeton))
    etat, le = tmp_path / "etat", MAINTENANT.isoformat()
    etat.mkdir()
    (etat / "fiches_films.json").write_text(json.dumps({
        "titres": {"taxidriver1976": {"tmdb": 103, "le": le}},
        "fiches": {"103": {"fiche": {"tmdb": 103, "titre": "Taxi Driver", "page_tmdb": "https://www.themoviedb.org/movie/103"},
                           "le": le}}}))
    def lire():
        with httpx.Client() as client:
            return FichesFilms(tmp_path / "public", etat).completer(client, [{"titre": "Taxi driver (1976)"}], MAINTENANT)
    with respx.mock() as mock:
        mock.get(f"{API}/movie/103").mock(return_value=httpx.Response(404))
        assert lire()["Taxi driver (1976)"].sortie_france is None
    with respx.mock() as mock:
        mock.get(f"{API}/movie/103").mock(return_value=httpx.Response(200, json=DETAIL))
        mock.get(WIKIDATA).mock(return_value=httpx.Response(200, json=WD))
        mock.get(IMAGES + "/affiche.jpg").mock(return_value=httpx.Response(200, content=b"\xff\xd8\xff jpeg"))
        assert lire()["Taxi driver (1976)"].sortie_france == date(1976, 6, 2)


def test_sans_jeton_ni_reseau_les_fiches_en_cache_restent(tmp_path, monkeypatch):
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(tmp_path / "absent.env"))
    etat = tmp_path / "etat"
    etat.mkdir()
    (etat / "fiches_films.json").write_text(json.dumps({
        "titres": {"taxidriver1976": {"tmdb": 103, "le": "2026-11-01T00:00:00+00:00"}},
        "fiches": {"103": {"fiche": {"tmdb": 103, "titre": "Taxi Driver", "page_tmdb": "https://www.themoviedb.org/movie/103"},
                           "le": "2026-11-01T00:00:00+00:00"}}}))
    with respx.mock(), httpx.Client() as client:  # aucun appel permis
        fiches = FichesFilms(tmp_path / "public", etat).completer(
            client, [{"titre": "Taxi driver (1976)"}, {"titre": "Autre"}], MAINTENANT)
    assert list(fiches) == ["Taxi driver (1976)"]


def test_fiche_forcee_ou_refusee(tmp_path, monkeypatch):
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(tmp_path / "absent.env"))
    f = FichesFilms(tmp_path / "public", tmp_path / "etat", {"Hope": 0, "La gradiva": 42})
    assert f._identifiant(None, None, {"titre": "Hope"}, AUJOURDHUI, MAINTENANT) is None
    assert f._identifiant(None, None, {"titre": "La Gradiva"}, AUJOURDHUI, MAINTENANT) == 42



def test_resume_premiere_phrase():
    from cesson.collecteurs.fiches_films import premiere_phrase
    assert premiere_phrase("Dans une famille de croque-morts, deux sœurs et un frère se retrouvent pour les funérailles de "
                           "leur mère. Mais rien ne se passe comme prévu.") == \
        "Dans une famille de croque-morts, deux sœurs et un frère se retrouvent pour les funérailles de leur mère."
    longue = premiere_phrase("Nouvellement embauchée dans le département des Ressources Humaines d’une grande compagnie "
                             "d’assurances, Carla Moretti doit travailler à réconcilier le bien-être des salariés.")
    assert len(longue) <= 120 and longue.endswith("…") and not longue.endswith(" d’…")
    assert premiere_phrase(None) is None and premiere_phrase("") is None
    # Paper Tiger (James Gray) : la première phrase n'est qu'un lieu et une date ; la suivante la complète, raccourcie.
    tigre = premiere_phrase("New York, Queens, 1986. Deux frères que tout oppose s’unissent pour une affaire douteuse liée "
                            "à la mafia russe. Mais ce qui devait être une opportunité devient un cauchemar.")
    assert tigre.startswith("New York, Queens, 1986. Deux frères que tout oppose") and len(tigre) <= 120


def test_film_du_site_trouve_par_wikidata(tmp_path, monkeypatch):
    """L'identifiant AlloCiné donné par le site mène au film TMDB par Wikidata, sans recherche par titre."""
    jeton = tmp_path / "tmdb.env"
    jeton.write_text("jeton=eyJessai\n")
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(jeton))
    films = [{"titre": "Taxi driver", "site": {"allocine": "1405", "titre_original": "Taxi Driver", "annee": 1976,
                                                "realisateurs": ["Martin Scorsese"]}}]
    with respx.mock() as mock:
        sparql = mock.get(SPARQL).mock(return_value=httpx.Response(200, json={"results": {"bindings": [
            {"allocine": {"value": "1405"}, "tmdb": {"value": "103"}}]}}))
        mock.get(f"{API}/movie/103").mock(return_value=httpx.Response(200, json=DETAIL))
        mock.get(WIKIDATA).mock(return_value=httpx.Response(200, json=WD))
        mock.get(IMAGES + "/affiche.jpg").mock(return_value=httpx.Response(200, content=b"\xff\xd8\xff jpeg"))
        with httpx.Client() as client:
            fiches = FichesFilms(tmp_path / "public", tmp_path / "etat").completer(client, films, MAINTENANT)
            # Seconde collecte : l'identifiant est en cache, Wikidata n'est plus interrogé.
            FichesFilms(tmp_path / "public", tmp_path / "etat").completer(client, films, MAINTENANT + timedelta(hours=1))
    assert '"1405"' in sparql.calls[0].request.url.params["query"] and sparql.call_count == 1
    assert fiches["Taxi driver"].tmdb == 103


def test_film_du_site_departage_par_le_realisateur(tmp_path, monkeypatch):
    """Absent de Wikidata : recherche par titres français et original ; le réalisateur annoncé écarte l'homonyme."""
    jeton = tmp_path / "tmdb.env"
    jeton.write_text("jeton=eyJessai\n")
    monkeypatch.setenv("CESSON_TMDB_IDENTIFIANTS", str(jeton))
    films = [{"titre": "Les Braves (Coward)", "site": {"allocine": "1000017168", "titre_original": "Coward",
                                                        "annee": 2026, "realisateurs": ["Lukas Dhont"]}}]
    resultats = {"Coward": [r(1, "Coward", "2026-05-20", 9.0), r(1437981, "Les Braves", "2026-05-18", 3.0, original="Coward")]}
    equipes = {1: [{"job": "Director", "name": "Jean Autre"}], 1437981: [{"job": "Director", "name": "Lukas Dhont"}]}
    with respx.mock() as mock:
        mock.get(SPARQL).mock(return_value=httpx.Response(200, json={"results": {"bindings": []}}))
        recherche = mock.get(f"{API}/search/movie").mock(side_effect=lambda req: httpx.Response(200, json={
            "results": resultats.get(req.url.params["query"], [])}))
        for ident, equipe in equipes.items():
            mock.get(f"{API}/movie/{ident}/credits").mock(return_value=httpx.Response(200, json={"crew": equipe}))
        mock.get(f"{API}/movie/1437981").mock(return_value=httpx.Response(200, json=dict(DETAIL, id=1437981, poster_path=None)))
        mock.get(WIKIDATA).mock(return_value=httpx.Response(200, json=WD))
        with httpx.Client() as client:
            fiches = FichesFilms(tmp_path / "public", tmp_path / "etat").completer(client, films, MAINTENANT)
    assert {c.request.url.params["query"] for c in recherche.calls} == {"Les Braves (Coward)", "Coward"}
    assert fiches["Les Braves (Coward)"].tmdb == 1437981
