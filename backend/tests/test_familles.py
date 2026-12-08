import json
from datetime import date, datetime, timezone
from pathlib import Path

import pytest

from cesson.collecteurs.familles import CollecteurFamilles, annee_proche, lire_menus, menus_utiles
from cesson.commun.collecteur import ErreurValidation

# Réponse réelle du portail familles (15 nov. 2026), réduite aux actualités publiques, plus une actualité privée
# fictive ; menu de novembre 2026 des restaurants scolaires de Bourgchevreuil et Beausoleil.
F = Path(__file__).parent / "fixtures" / "familles"
ACTUS = json.loads((F / "actualites.json").read_text())
PDF = (F / "menu_novembre_2026.pdf").read_bytes()
LUNDI = datetime(2026, 11, 16, 8, 0, tzinfo=timezone.utc)


def donnees(maintenant=LUNDI, pdfs=None):
    c = CollecteurFamilles()
    brut = {"actualites": ACTUS, "pdfs": {"133": PDF} if pdfs is None else pdfs}
    c.valider(brut)
    return c.convertir(brut, maintenant)


def test_menu_du_jour_range_par_rubrique():
    d = donnees()
    assert d.restaurants == "Bourgchevreuil et Beausoleil"
    lundi = d.menus[0]
    assert lundi.jour == date(2026, 11, 16)
    assert lundi.hors_doeuvre == ["Carottes râpées au citron"]
    assert lundi.plat == ["Reblochonnade", "Salade verte"]
    assert lundi.dessert == ["Fruit frais"] and lundi.gouter == ["Lait", "Céréales"]
    mercredi = d.menus[2]
    assert mercredi.plat == ["Tortellinis à la Ricotta et aux épinard sauce tomate et basilic"]


def test_semaines_du_mois_et_suivante():
    jours, _ = lire_menus(PDF, date(2026, 11, 10))
    assert jours[0].jour == date(2026, 10, 26) and jours[-1].jour == date(2026, 12, 4)
    assert all(j.jour.weekday() < 5 for j in jours)
    assert all(j.laitier == ["Fromage"] for j in jours if not j.note)  # rien de la légende ne s'y glisse
    ferie = next(j for j in jours if j.note)
    assert ferie.jour == date(2026, 11, 11) and ferie.note == "11 novembre, Armistice 1918" and not ferie.plat
    assert d_menus_futurs()[0] == date(2026, 11, 16)


def d_menus_futurs():
    return [m.jour for m in donnees().menus]


def test_actualites_publiques_seulement():
    titres = [a.titre for a in donnees().actualites]
    assert "Actualité réservée aux familles" not in titres
    assert not any(t.lower().startswith("menu") for t in titres)  # le menu a sa propre carte
    assert titres[0] == "PAI - 2026-2027"  # datée et en cours : en tête
    pai = donnees().actualites[0]
    assert pai.lien.endswith("/news/108") and pai.resume.startswith("Si votre enfant")


def test_actualites_datees_les_plus_recentes_en_tete():
    actus = donnees().actualites
    assert actus[0].publie_le == actus[0].du  # datée : sa diffusion fait foi
    dates = [a.publie_le for a in actus if a.publie_le]
    assert dates == sorted(dates, reverse=True)
    assert all(a.publie_le for a in actus[: len(dates)])  # les sans-date à la fin
    assert all(a.publie_le is None for a in actus if a.du is None)  # pages permanentes : pas de date


def test_annee_au_tournant_de_l_annee():
    assert annee_proche(4, 1, date(2026, 12, 20)) == date(2027, 1, 4)
    assert annee_proche(28, 12, date(2027, 1, 3)) == date(2026, 12, 28)


def test_pdf_illisible_refuse():
    with pytest.raises(ErreurValidation):
        donnees(pdfs={"133": b"%PDF-1.4 vide"})


def menu(ident, du, au, prive=False):
    return {"idActualite": ident, "titre": f"Menu {ident}", "dateDebut": f"{du}T00:00:00.000",
            "dateFin": f"{au}T00:00:00.000", "estVisible": "True", "estPrive": str(prive),
            "contenu": f'<a href="/api/files/{ident}">menu</a>'}


def test_transition_menus_precedent_en_cours_et_suivant():
    octobre, novembre = menu(1, "2026-10-01", "2026-11-06"), menu(2, "2026-11-01", "2026-12-05")
    decembre, janvier = menu(3, "2026-12-07", "2027-01-08"), menu(4, "2027-01-04", "2027-02-05")
    reserve = menu(5, "2026-11-20", "2026-12-20", prive=True)
    tous = [janvier, reserve, decembre, novembre, octobre]
    # Le 29 novembre : le précédent encore en ligne, celui en cours, et décembre déjà publié (diffusion le 7).
    assert [a["idActualite"] for a in menus_utiles(tous, date(2026, 11, 29))] == [1, 2, 3]
    # Le 6 décembre, entre deux diffusions : novembre échu et décembre à venir restent lus.
    assert [a["idActualite"] for a in menus_utiles(tous, date(2026, 12, 6))] == [2, 3]


def test_menu_publie_avant_sa_diffusion_est_affiche():
    # Le menu de novembre est échu, le suivant (ici le même PDF) n'est diffusé qu'à partir du 7 décembre :
    # sans transition, la carte n'aurait plus aucun repas le samedi 5.
    actus = [a for a in ACTUS if a["idActualite"] != 133] + [
        {**next(a for a in ACTUS if a["idActualite"] == 133), "dateFin": "2026-12-04T00:00:00.000"},
        {**menu(200, "2026-12-07", "2027-01-08"), "contenu": next(a for a in ACTUS if a["idActualite"] == 133)["contenu"]
         .replace("/api/files/", "/api/files/9")}]
    c = CollecteurFamilles()
    d = c.convertir({"actualites": actus, "pdfs": {"200": PDF}}, datetime(2026, 12, 5, 8, 0, tzinfo=timezone.utc))
    assert d.menus and d.menus[-1].jour == date(2026, 12, 4)
    assert not any(a.titre.lower().startswith("menu") for a in d.actualites)
