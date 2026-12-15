"""Changement de service SNCF du 14/12/2026, rejoué sur les grilles réellement extraites par le Pi
(archives/trains : 07/12, une semaine avant ; 13/12, la veille ; 14/12, l'export corrigé du jour même)."""

import gzip
import io
import json
import zipfile
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

from cesson.collecteurs.grille_trains import changements_grille
from cesson.collecteurs.gtfs_sncf import combler
from cesson.collecteurs.trains import (
    FICHIER_SERVICE, PARIS, CollecteurTrains, ServiceSncf, heure_gtfs, horaires_reguliers, lire_service,
)
from cesson.commun.sante import Sante

from test_trains import GTFS

ARCHIVES = Path(__file__).parent / "fixtures" / "trains_archives"


def archive(jour: str) -> dict:
    return json.loads(gzip.decompress((ARCHIVES / f"{jour}.json.gz").read_bytes()))


def locaux(trains: list[dict], numeros: bool = True) -> list:
    return [(heure_gtfs(j, t["depart"]).astimezone(PARIS), t["direction"], t["destination"],
             t["numero"] if numeros else None) for t in trains for j in t["dates"]]


def test_changement_du_14_12_vu_une_semaine_avant():
    c = changements_grille(locaux(archive("2026-12-07")["trains"]), date(2026, 12, 7))
    assert len(c) == 16  # ceux signalés par ntfy le 07/12
    sept_h = next(x for x in c if x.direction == "rennes" and x.avant == "07:08")
    assert (sept_h.apres, sept_h.a_partir_du, sept_h.jours, sept_h.numero) == (
        "07:06", date(2026, 12, 14), [1, 2, 3, 4, 5], "855207")
    assert all(x.apres and x.numero for x in c)  # tous des trains déplacés, reconnus à leur numéro


def test_meme_numero_rapproche_un_train_tres_deplace():
    """Le 7h08 passe à 7h40 (32 min) : au-delà des 15 min, seul le numéro dit que c'est le même train."""
    lundi = date(2026, 12, 7)
    departs = []
    for i in range(35):
        j = lundi + timedelta(days=i)
        if j.isoweekday() <= 5:
            h = "07:40" if j >= date(2026, 12, 14) else "07:08"
            departs.append((datetime.combine(j, datetime.strptime(h, "%H:%M").time(), PARIS), "rennes", "Rennes", "855207"))
    (c,) = changements_grille(departs, lundi)
    assert (c.avant, c.apres, c.numero) == ("07:08", "07:40", "855207")
    sans = changements_grille([d[:3] for d in departs], lundi)
    assert {(x.avant, x.apres) for x in sans} == {("07:08", None), (None, "07:40")}


def test_export_du_matin_du_14_12_comble():
    """L'export du 14/12 au matin n'avait aucun train ce jour-là : la veille, il y en avait 43."""
    veille = archive("2026-12-13")["trains"]
    troue = [{**t, "dates": [j for j in t["dates"] if j != "20261214"]} for t in archive("2026-12-14")["trains"]]
    assert combler(troue, veille, date(2026, 12, 14), lambda t: (t["numero"], t["depart"], t["direction"])) == ["20261214"]
    assert sum("20261214" in t["dates"] for t in troue) == 43


def test_horaires_portent_les_numeros():
    h = horaires_reguliers(archive("2026-12-14")["trains"], datetime(2026, 12, 14, 6, tzinfo=timezone.utc))
    assert next(x for x in h if x.heure == "07:06" and x.direction == "rennes").numeros == ["855207"]


def test_periode_du_gtfs():
    s = lire_service(zipfile.ZipFile(io.BytesIO(GTFS)))
    assert s is not None and s["valide_du"] <= s["valide_jusqu_au"]
    sans = io.BytesIO()
    zipfile.ZipFile(sans, "w").writestr("stops.txt", "stop_id\n")
    assert lire_service(zipfile.ZipFile(sans)) is None


def test_alertes_de_service_une_seule_fois(tmp_path):
    alertes = []
    sante = Sante(tmp_path / "etat", url_alerte="")
    sante.alerter = alertes.append
    c = CollecteurTrains(dossier_etat=tmp_path / "etat")
    (tmp_path / "etat").mkdir(exist_ok=True)
    maintenant = datetime(2027, 5, 1, 8, tzinfo=timezone.utc)
    actuel = ServiceSncf(valide_du=date(2026, 12, 14), valide_jusqu_au=date(2027, 5, 31))
    c._signaler_service(sante, actuel, maintenant)
    assert alertes == []  # première période connue : rien à dire
    c._signaler_service(sante, actuel, maintenant + timedelta(days=12))  # 19 jours avant la fin
    c._signaler_service(sante, actuel, maintenant + timedelta(days=13))
    assert len(alertes) == 1 and "aucun horaire SNCF connu après le 31/05/2027" in alertes[0]
    suivant = ServiceSncf(valide_du=date(2027, 5, 14), valide_jusqu_au=date(2027, 12, 11))
    c._signaler_service(sante, suivant, maintenant + timedelta(days=14))
    c._signaler_service(sante, suivant, maintenant + timedelta(days=15))
    assert len(alertes) == 2 and "jusqu'au 11/12/2027 (avant : 31/05/2027)" in alertes[1]
    assert json.loads((tmp_path / "etat" / FICHIER_SERVICE).read_text())["fin"] == "2027-12-11"


# --- Étape 2 : historique, précisions et annonce décidés par le Pi -------------------------------------------------

from cesson.collecteurs.grille_trains import (  # noqa: E402
    ChangementGrille, annonce, fusionner, precisions, texte_precision,
)
from cesson.collecteurs.trains import FICHIER_HISTORIQUE, lire_annonce, locaux_paris  # noqa: E402


def rejouer(*jours: str) -> list[ChangementGrille]:
    h = []
    for j in jours:
        d, departs = date.fromisoformat(j), locaux_paris(archive(j)["trains"])
        h = fusionner(h, changements_grille(departs, d), d, departs)
    return h


def test_historique_garde_le_changement_la_veille_et_apres():
    """La veille, la détection ne voit plus le changement du lundi (sa grille de référence est déjà la nouvelle) :
    l'historique le garde, puis le publie encore 60 jours pour un téléphone resté éteint."""
    for jours in (("2026-12-07", "2026-12-13"), ("2026-12-07", "2026-12-13", "2026-12-14")):
        h = rejouer(*jours)
        assert any(c.avant == "07:08" and c.apres == "07:06" and c.a_partir_du == date(2026, 12, 14) for c in h)
    assert fusionner(rejouer("2026-12-07"), [], date(2027, 2, 18)) == []  # 61 jours après le dernier (19/12) : oubliés


def test_changement_annule_par_la_sncf_disparait():
    h = rejouer("2026-12-07")
    faux = ChangementGrille(direction="rennes", avant="07:06", apres="07:30", destination="Rennes",
                            a_partir_du=date(2026, 12, 21), jours=[1, 2, 3, 4, 5])
    departs = locaux_paris(archive("2026-12-13")["trains"])  # le 7h06 circule toujours après le 21/12
    garde = fusionner(h + [faux], [], date(2026, 12, 13), departs)
    assert faux not in garde and len(garde) == len(h)


def test_precisions_et_annonce_de_la_nouvelle_grille():
    h = rejouer("2026-12-07", "2026-12-13")
    p = precisions(h, date(2026, 12, 13))
    assert texte_precision(p[("rennes", "07:06")], [date(2026, 12, 14), date(2026, 12, 15)]) == "dès le 14/12"
    assert texte_precision(p[("rennes", "07:08")], [date(2026, 12, 11)]) == "jusqu'au 13/12"
    # Un départ qui circule déjà avant la date annoncée n'a pas de précision : ses dates font foi.
    assert texte_precision(p[("rennes", "07:06")], [date(2026, 12, 13), date(2026, 12, 14)]) is None
    assert annonce(h, date(2026, 12, 13)) == ("Nouvelle grille SNCF à partir du lundi 14 décembre à la halte : "
                                              "13 trains décalés. Les trains favoris suivent seuls leur nouvel horaire.")
    assert annonce(h, date(2026, 12, 16)).startswith("Nouvelle grille SNCF depuis le lundi 14 décembre")
    assert annonce(h, date(2026, 11, 20)) is None  # plus de deux semaines avant
    assert precisions(h, date(2026, 12, 14)).get(("rennes", "07:06")) is None  # la grille est en vigueur


def test_historique_reconstitue_depuis_les_archives(tmp_path):
    c = CollecteurTrains(dossier_etat=tmp_path / "etat")
    c.dossier_archives = ARCHIVES
    (tmp_path / "etat").mkdir()
    h = c._historique(date(2026, 12, 15))
    assert len(h) == 16 and (tmp_path / "etat" / FICHIER_HISTORIQUE).exists()
    assert len(c._historique(date(2026, 12, 15))) == 16  # relu depuis l'état


def test_annonce_ecrite_a_la_main(tmp_path):
    from cesson.__main__ import main
    etat = tmp_path / "etat"
    etat.mkdir()
    assert main(["annonce-trains", "Travaux : car de remplacement le 20/12.", "--jusqu-au", "2026-12-20",
                 "--etat", str(etat)]) == 0
    assert lire_annonce(etat, date(2026, 12, 20)) == "Travaux : car de remplacement le 20/12."
    assert lire_annonce(etat, date(2026, 12, 21)) is None
    assert main(["annonce-trains", "--effacer", "--etat", str(etat)]) == 0
    assert lire_annonce(etat, date(2026, 12, 20)) is None


def test_historique_rejoue_jour_par_jour_sans_doublon():
    """Les archives quotidiennes du 07 au 14/12, comme le Pi les a relues au déploiement : le 7h08 → 7h06 vu le
    08/12 « à partir du 15 » est le même changement que celui vu le 07/12 « à partir du 14 »."""
    h = rejouer(*[f"2026-12-{j:02d}" for j in range(7, 15)])
    assert len(h) == 16
    sept_h = [c for c in h if c.avant == "07:08"]
    assert len(sept_h) == 1 and sept_h[0].a_partir_du == date(2026, 12, 14) and sept_h[0].jours == [1, 2, 3, 4, 5]
    assert precisions(h, date(2026, 12, 14)).get(("rennes", "06:43")) is None
