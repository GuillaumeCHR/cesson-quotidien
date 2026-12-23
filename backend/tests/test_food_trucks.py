import copy
import io
from datetime import date, datetime, timezone

import httpx
import pytest
import respx
from PIL import Image

from cesson.collecteurs.food_trucks import API, CollecteurFoodTrucks, DonneesFoodTrucks, feries_a_venir
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

MAINTENANT = datetime(2026, 12, 16, 4, 20, tzinfo=timezone.utc)
JOURS = ["lundi", "mardi", "mercredi", "jeudi", "vendredi"]


def passage(i, jour, label, debut="11:30", fin="14:00", camion="camion-a", lat=48.13086, lng=-1.62463):
    return {"companySlug": camion, "id": f"id{i}", "day": jour, "dayLabel": label, "start": debut, "end": fin, "moment": None,
            "place": {"label": "Place du Chêne Germain", "city": "Cesson-Sévigné", "lat": lat, "lng": lng,
                      "address": "11 Rue du Chêne Germain 35510 Cesson-Sévigné"}}


def camion(slug, nom):
    return {"slug": slug, "name": nom, "cuisines": [{"code": "pizza", "label": "Pizza"}],
            "imageUrl": "https://hellotrucks.app/cuisines/pizza.webp",
            "url": f"https://hellotrucks.app/foodtruck/{slug}?utm_source=cesson-app", "updatedAt": "2026-11-17T14:25:53.011Z"}


@pytest.fixture
def brut():
    """Même forme que la réponse de l'API (15 déc. 2026), avec des camions inventés."""
    slots = [passage(i, i % 5 + 1, JOURS[i % 5]) for i in range(25)]
    marche = passage(25, 6, "samedi", "08:00", "13:00", "camion-b")
    marche["place"] |= {"label": "Place du Marché", "address": "Place du Marché 35510 Cesson-Sévigné"}
    return {"version": "1", "generatedAt": "2026-12-15T17:52:12.635Z", "attribution": "Données HelloTrucks",
            "city": {"slug": "cesson-sevigne"}, "companies": [camion("camion-b", "Zeste"), camion("camion-a", "Le  Four")],
            "slots": slots + [marche]}


def convertir(b):
    c = CollecteurFoodTrucks()
    c.valider(b)
    return c.convertir(b, MAINTENANT)


def test_camions_et_passages(brut):
    d = convertir(brut)
    assert [c.nom for c in d.camions] == ["Le Four", "Zeste"]
    assert d.camions[0].lien.endswith("?utm_source=cesson-app") and d.camions[0].mis_a_jour == date(2026, 11, 17)
    p = d.passages[0]
    assert (p.jour, p.debut, p.fin, p.marche) == (1, "11:30", "14:00", False)
    assert p.lieu.adresse == "11 Rue du Chêne Germain" and p.lieu.coord.lat == 48.13086
    assert [x.jour for x in d.passages if x.marche] == [6]


def test_dimanche_quel_que_soit_son_numero(brut):
    brut["slots"] += [passage(98, 0, "dimanche"), passage(99, 7, "dimanche")]
    assert [p.jour for p in convertir(brut).passages][-2:] == [7, 7]


@pytest.mark.parametrize("lat,lng", [(None, None), (0, 0), (43.6, 1.44)])
def test_coordonnees_absentes_ou_fausses(brut, lat, lng):
    brut["slots"][0]["place"] |= {"lat": lat, "lng": lng}
    d = convertir(brut)
    assert len(d.passages) == 26 and [p.lieu.coord for p in d.passages].count(None) == 1


def test_passage_incomplet_ecarte(brut):
    brut["slots"][0]["start"] = "midi"
    brut["slots"][1]["companySlug"] = "inconnu"
    brut["slots"][2]["place"] = None
    assert len(convertir(brut).passages) == 23


def test_reponse_inattendue(brut):
    with pytest.raises(ErreurValidation):
        CollecteurFoodTrucks().valider({"error": "x"})
    peu = copy.deepcopy(brut) | {"slots": brut["slots"][:5]}
    with pytest.raises(ErreurValidation):
        CollecteurFoodTrucks().valider(peu)


def test_absences_et_prochaine_date(brut):
    semaine = {"startDate": "2026-12-22", "endDate": "2026-12-28"}
    brut["companies"][1]["absences"] = [semaine | {"slotIds": ["id3"]}, {"startDate": "2027-02-01", "endDate": None, "slotIds": []},
                                        {"startDate": "bientôt", "slotIds": []}]
    brut["slots"][2]["nextDate"] = "2026-12-16"  # mercredi, aujourd'hui
    brut["slots"][3] |= {"nextDate": "2026-12-17", "periodicity": {"code": "week-odd", "label": "en semaine impaire"}}
    brut["slots"][4]["nextDate"] = "2026-12-17"  # un jeudi, pour un passage du vendredi : ignorée
    brut["slots"][0]["nextDate"] = "2026-12-28"  # au-delà de la semaine affichée : retiré
    p = {x.lieu.id.split(":")[1]: x for x in convertir(brut).passages}
    assert "id0" not in p and len(p) == 25
    assert p["id2"].prochain == date(2026, 12, 16) and p["id2"].periodicite is None
    assert p["id3"].prochain == date(2026, 12, 17) and p["id3"].periodicite == "en semaine impaire"
    assert [(a.debut, a.fin) for a in p["id3"].absences] == [(date(2026, 12, 22), date(2026, 12, 28)), (date(2027, 2, 1), None)]
    assert len(p["id2"].absences) == 1 and p["id25"].absences == []
    assert p["id4"].prochain is None


def test_jours_feries():
    assert [f.jour for f in feries_a_venir(date(2026, 12, 16))] == [date(2026, 12, 25), date(2027, 1, 1)]


def test_vignettes(tmp_path, monkeypatch, brut):
    cle = tmp_path / "hellotrucks.env"
    cle.write_text("cle_api=x\n")
    monkeypatch.setenv("CESSON_HELLOTRUCKS_IDENTIFIANTS", str(cle))
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    tampon = io.BytesIO()
    Image.new("RGBA", (836, 418), (200, 30, 30, 255)).save(tampon, "WEBP")

    def collecter(url):
        brut["companies"][1]["imageUrl"] = url
        with respx.mock(assert_all_called=False) as mock, httpx.Client() as client:
            mock.get(API).mock(return_value=httpx.Response(200, json=brut))
            photo = mock.get(url__startswith="https://hellotrucks.app/users/").mock(
                return_value=httpx.Response(200, content=tampon.getvalue()))
            CollecteurFoodTrucks().executer(publieur, sante, client, MAINTENANT)
        f = FichierModule[DonneesFoodTrucks].model_validate_json(publieur.chemin("food_trucks").read_text())
        return {c.id: c.vignette for c in f.donnees.camions}, photo.call_count

    base = "https://hellotrucks.app/users/companies/a.webp?v="
    v1, appels = collecter(base + "1")
    assert appels == 1 and v1["camion-b"] is None  # image générique de la cuisine : pas reprise
    with Image.open(publieur.dossier / v1["camion-a"]) as im:
        assert im.format == "JPEG" and im.size == (264, 176)
    assert collecter(base + "1") == (v1, 0)  # déjà là
    v2, _ = collecter(base + "2")
    assert v2["camion-a"] != v1["camion-a"] and not (publieur.dossier / v1["camion-a"]).exists()


def test_collecte_complete_et_cle_jamais_publiee(tmp_path, monkeypatch, brut):
    cle = tmp_path / "hellotrucks.env"
    cle.write_text("cle_api=cle-secrete\n")
    monkeypatch.setenv("CESSON_HELLOTRUCKS_IDENTIFIANTS", str(cle))
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock, httpx.Client() as client:
        route = mock.get(API).mock(return_value=httpx.Response(200, json=brut))
        r = CollecteurFoodTrucks().executer(publieur, sante, client, MAINTENANT)
        assert r.etat == Etat.OK, r.erreur
        assert route.calls.last.request.headers["X-API-Key"] == "cle-secrete"
        # Clé refusée : la dernière version reste publiée, marquée périmée.
        route.mock(return_value=httpx.Response(401, json={"error": "invalid_api_key"}))
        r = CollecteurFoodTrucks().executer(publieur, sante, client, MAINTENANT)
    assert r.etat != Etat.OK and "cle-secrete" not in r.erreur
    texte = publieur.chemin("food_trucks").read_text()
    assert "cle-secrete" not in texte
    f = FichierModule[DonneesFoodTrucks].model_validate_json(texte)
    assert f.meta.etat == Etat.PERIME and len(f.donnees.passages) == 26
