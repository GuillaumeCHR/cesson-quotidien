import io
import json
from datetime import datetime, timezone
from pathlib import Path

import httpx
import pytest
from PIL import Image

from cesson.collecteurs.associations import CollecteurAssociations, sans_coordonnees, site_web
from cesson.commun.collecteur import ErreurValidation

# Annuaire réel du 5 déc. 2026 (103 associations), enregistré sans contact, téléphone ni courriel.
BRUT = json.loads((Path(__file__).parent / "fixtures" / "associations" / "annuaire.json").read_text())
MAINTENANT = datetime(2026, 12, 5, 22, 0, tzinfo=timezone.utc)


def donnees(brut=BRUT):
    c = CollecteurAssociations()
    c.valider(brut)
    return c.convertir(brut, MAINTENANT)


def test_associations_triees_et_nettoyees():
    d = donnees()
    assert len(d.associations) == 79  # 103 lignes : une par public et par activité
    noms = [a.nom for a in d.associations]
    assert noms == sorted(noms, key=str.casefold)
    assert not any(n.startswith('"') for n in noms)
    danse = next(a for a in d.associations if a.nom == "CESSON DANSE")
    assert danse.activites == ["danses de salon"] and danse.publics == ["Adultes"]
    karate = next(a for a in d.associations if a.nom == "ASSOCIATION ARTS MARTIAUX CESSONNAIS")
    assert karate.publics == ["Adultes", "Enfants - Adolescents"]
    assert danse.site == "https://cessondanse.sportsregions.fr/"
    assert d.publics == ["Adultes", "Enfants - Adolescents", "Jeunes enfants (- 5 ans)"]


def test_aucune_coordonnee_publiee():
    texte = json.dumps(donnees().model_dump(mode="json"), ensure_ascii=False)
    assert "telephone" not in texte and "courriel" not in texte and "contact" not in texte
    assert sans_coordonnees("Écrire à bureau@asso.fr ou appeler le 06 12 34 56 78.") == \
        "Écrire à (courriel sur l'annuaire) ou appeler le (téléphone sur l'annuaire)."


def test_coordonnees_refusees_si_elles_passent():
    fiches = [dict(f, telephone="0600000000") for f in BRUT["fiches"]]
    with pytest.raises(ErreurValidation):
        CollecteurAssociations().valider({"fiches": fiches})


def test_annuaire_trop_court_refuse():
    with pytest.raises(ErreurValidation):
        CollecteurAssociations().valider({"fiches": BRUT["fiches"][:10]})


def test_site_web():
    assert site_web("www.club.fr") == "https://www.club.fr"
    assert site_web("contact@club.fr") is None and site_web("") is None


def test_telechargement_ecarte_les_coordonnees_et_reduit_les_logos(tmp_path):
    png = io.BytesIO()
    Image.new("RGB", (600, 300), "red").save(png, "PNG")
    fiche = {"reference": "abc", "raisonSociale": "Club", "activite": "judo", "public": "Adultes",
             "date": "2026-01-01T00:00:00Z", "logoUrl": "/logo?version=2026-01-01T10:00:00.000Z",
             "contact": "Prénom NOM", "courriel": "x@y.fr", "telephone": "0600000000"}

    def repondre(requete):
        if requete.method == "POST":
            assert requete.headers["authorization"].startswith("Basic ")
            return httpx.Response(200, json={"hits": {"hits": [{"_source": fiche}]}})
        return httpx.Response(200, content=png.getvalue())

    c = CollecteurAssociations()
    c._public = tmp_path
    brut = c.telecharger(httpx.Client(transport=httpx.MockTransport(repondre)))
    f = brut["fiches"][0]
    assert not {"contact", "courriel", "telephone"} & set(f)
    logo = tmp_path / f["_logo"]
    assert logo.exists() and max(Image.open(logo).size) == 128
