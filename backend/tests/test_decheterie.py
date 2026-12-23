import json
from datetime import datetime, timezone
from pathlib import Path

import pytest

from cesson.collecteurs.decheterie import CollecteurDecheterie
from cesson.commun.collecteur import ErreurValidation

# Réponse réelle de data.rennesmetropole.fr, 17 nov. 2026 (code_insee=35051).
BRUT = json.loads((Path(__file__).parent / "fixtures" / "decheteries_rennes_metropole.json").read_text())
MAINTENANT = datetime(2026, 11, 17, 9, 0, tzinfo=timezone.utc)


def test_dechets_acceptes_et_refus():
    c = CollecteurDecheterie()
    c.valider(BRUT)
    d = c.convertir(BRUT, MAINTENANT)
    assert d.nom == "Déchetterie de Cesson-Sévigné"
    assert d.acceptes[0] == "Végétaux" and "Gravats" in d.acceptes and "Déchets dangereux ou toxiques" in d.acceptes
    assert "Verre" not in d.acceptes and "Tout-venant" not in d.acceptes
    assert d.refuses == ["Verre (colonnes à verre)", "Plastiques rigides"]
    assert d.reemploi and d.fermeture_exceptionnelle is None


def test_aucune_decheterie():
    with pytest.raises(ErreurValidation):
        CollecteurDecheterie().valider({"results": []})


def test_champ_disparu():
    brut = json.loads(json.dumps(BRUT))
    del brut["results"][0]["f_gravats"]
    with pytest.raises(ErreurValidation):
        CollecteurDecheterie().valider(brut)


# Réponse réelle du 21 déc. 2026 : Cesson, Thorigné-Fouillard et Rennes Baud (géométries retirées).
TROIS = json.loads((Path(__file__).parent / "fixtures" / "decheteries_cesson_et_voisines.json").read_text())


def test_trois_decheteries_complementaires():
    c = CollecteurDecheterie()
    c.valider(TROIS)
    d = c.convertir(TROIS, MAINTENANT)
    assert [s.nom for s in d.sites] == ["Cesson", "Thorigné-Fouillard", "la Plaine de Baud"]
    assert [s.reemploi for s in d.sites] == [True, True, False]
    assert "Verre" in d.sites[1].acceptes and "Verre" not in d.sites[0].acceptes
    assert "Végétaux" in d.partout and "Gravats" in d.partout
    groupes = {tuple(r.sites): r.dechets for r in d.repartition}
    assert groupes[("equipement:decheterie",)] == ["Souches", "Pneus", "Amiante"]  # seulement à Cesson, en premier
    assert d.repartition[0].sites == ["equipement:decheterie"]
    assert groupes[("equipement:decheterie_thorigne", "equipement:decheterie_baud")] == ["Verre"]
    assert groupes[("equipement:decheterie", "equipement:decheterie_baud")] == ["Meubles"]
    assert d.nulle_part == ["Plastiques rigides"]
    assert not any("Tout-venant" in r.dechets for r in d.repartition) and "Tout-venant" not in d.partout
    # Les champs de Cesson restent pour les versions de l'app qui ne lisent qu'eux.
    assert d.nom == "Déchetterie de Cesson-Sévigné" and d.refuses == ["Verre (colonnes à verre)", "Plastiques rigides"]


def test_voisine_absente_omise():
    brut = {"results": [r for r in TROIS["results"] if r["nom_court"] != "Rennes Baud"]}
    d = CollecteurDecheterie().convertir(brut, MAINTENANT)
    assert [s.nom for s in d.sites] == ["Cesson", "Thorigné-Fouillard"]
    assert "Verre" in {x for r in d.repartition for x in r.dechets}
