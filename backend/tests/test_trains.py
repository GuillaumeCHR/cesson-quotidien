from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import httpx
import pytest
import respx
from google.transit import gtfs_realtime_pb2 as rt

from cesson.collecteurs.trains import (
    ARRET, FICHIER_HORAIRES, URL_GTFS, URL_RT, CollecteurTrains, DonneesTrains, extraire_horaires, heure_gtfs,
    index_rt, numero_train,
)
from cesson.commun.collecteur import ErreurValidation
from cesson.commun.modele import Etat, FichierModule, StatutDepart
from cesson.commun.publication import Publieur
from cesson.commun.sante import Sante

# Extrait réel du GTFS SNCF du 14 nov. 2026, limité aux 63 trains qui desservent Cesson.
GTFS = (Path(__file__).parent / "fixtures" / "sncf_gtfs_cesson.zip").read_bytes()
# Lundi 16 nov. 2026, 7h à Paris.
MAINTENANT = datetime(2026, 11, 16, 6, 0, tzinfo=timezone.utc)
HORAIRES = extraire_horaires(GTFS, date(2026, 11, 16))


def prochains(n: int) -> list[dict]:
    """Les n prochains trains du lundi matin, tirés des vrais horaires."""
    lundi = [(heure_gtfs("20261116", t["depart"]), t) for t in HORAIRES["trains"] if "20261116" in t["dates"]]
    return [t for h, t in sorted(lundi, key=lambda x: x[0]) if h >= MAINTENANT][:n]


def flux(*entites: rt.TripUpdate) -> rt.FeedMessage:
    f = rt.FeedMessage()
    f.header.gtfs_realtime_version = "2.0"
    f.header.timestamp = int(MAINTENANT.timestamp())
    for i, tu in enumerate(entites):
        e = f.entity.add()
        e.id = str(i)
        e.trip_update.CopyFrom(tu)
    return f


def mise_a_jour(train: dict, *, retard_s: int | None = None, supprime=False, saute=False) -> rt.TripUpdate:
    tu = rt.TripUpdate()
    # Identifiant d'un autre export du GTFS : seul le numéro de train et la date doivent compter.
    tu.trip.trip_id = f"OCESN{train['numero']}F1187_F:TER:autre-version"
    tu.trip.start_date = "20261116"
    if supprime:
        tu.trip.schedule_relationship = rt.TripDescriptor.CANCELED
    if retard_s is not None:
        s = tu.stop_time_update.add()
        s.stop_id = train["arrets_avant"][-1]  # gare précédente : le retard se propage jusqu'à Cesson
        s.departure.delay = retard_s
    if saute:
        s = tu.stop_time_update.add()
        s.stop_id = ARRET
        s.schedule_relationship = rt.TripUpdate.StopTimeUpdate.SKIPPED
    return tu


@pytest.mark.parametrize("societe", ["SN", "LO", "BO", "EA"])
def test_temps_reel_des_filiales_ter(societe):
    """Les trains des filiales TER de la SNCF n'ont pas le préfixe OCESN : leur temps réel compte aussi."""
    tu = rt.TripUpdate()
    tu.trip.trip_id, tu.trip.start_date = f"OCE{societe}859741F1187_F:TER:x", "20261116"
    assert numero_train(tu.trip.trip_id) == "859741"
    assert ("859741", "20261116") in index_rt(flux(tu))


def test_extraction_du_gtfs_reel():
    trains = HORAIRES["trains"]
    assert {t["direction"] for t in trains} == {"rennes", "est"}
    assert {t["ligne"] for t in trains} <= {"C4", "P4", "P41"}
    assert all(t["arrets_avant"] and t["dates"] for t in trains)
    assert all(t["destination"].startswith("Rennes") == (t["direction"] == "rennes") for t in trains)


def test_gtfs_sans_cesson_rejete():
    with pytest.raises(ErreurValidation):
        extraire_horaires(b"pas un zip", date(2026, 11, 16))


def test_heure_gtfs_apres_minuit():
    assert heure_gtfs("20261116", "07:05:00") == datetime(2026, 11, 16, 6, 5, tzinfo=timezone.utc)
    assert heure_gtfs("20261116", "24:30:00") == datetime(2026, 11, 16, 23, 30, tzinfo=timezone.utc)


def test_sans_temps_reel_tout_est_theorique():
    d = CollecteurTrains().convertir({"horaires": HORAIRES, "flux": None}, MAINTENANT)
    assert d.departs and all(x.statut == StatutDepart.THEORIQUE for x in d.departs)
    assert not d.temps_reel_disponible
    for direction in ("rennes", "est"):
        assert 1 <= sum(x.direction == direction for x in d.departs) <= 8
    heures = [x.heure_theorique for x in d.departs]
    assert heures == sorted(heures) and heures[0] >= MAINTENANT


def test_horaires_reguliers_pour_les_favoris():
    from cesson.commun.horaires import PARIS
    d = CollecteurTrains().convertir({"horaires": HORAIRES, "flux": None}, MAINTENANT)
    assert d.horaires and {h.direction for h in d.horaires} == {"rennes", "est"}
    cles = [(h.heure, h.direction) for h in d.horaires]
    assert cles == sorted(cles) and len(cles) == len(set(cles))
    jour = MAINTENANT.astimezone(PARIS).date()
    for h in d.horaires:
        assert len(h.heure) == 5 and h.dates == sorted(h.dates)
        assert all(jour <= x < jour + timedelta(days=7) for x in h.dates)
    # Chaque départ publié correspond à un horaire régulier, à la même heure de Paris.
    for x in d.departs:
        local = x.heure_theorique.astimezone(PARIS)
        assert any(h.heure == local.strftime("%H:%M") and h.direction == x.direction and local.date() in h.dates
                   for h in d.horaires)


def test_retard_suppression_et_arret_saute():
    a, b, c = prochains(3)
    f = flux(mise_a_jour(a, retard_s=7 * 60), mise_a_jour(b, supprime=True), mise_a_jour(c, saute=True))
    d = CollecteurTrains().convertir({"horaires": HORAIRES, "flux": f}, MAINTENANT)
    par_numero = {x.numero: x for x in d.departs}
    assert par_numero[a["numero"]].statut == StatutDepart.RETARD and par_numero[a["numero"]].retard_min == 7
    assert par_numero[a["numero"]].heure_reelle - par_numero[a["numero"]].heure_theorique == timedelta(minutes=7)
    assert par_numero[b["numero"]].statut == StatutDepart.SUPPRIME
    assert par_numero[c["numero"]].statut == StatutDepart.SUPPRIME
    assert d.temps_reel_disponible


def test_a_l_heure():
    (a,) = prochains(1)
    d = CollecteurTrains().convertir({"horaires": HORAIRES, "flux": flux(mise_a_jour(a, retard_s=20))}, MAINTENANT)
    x = next(x for x in d.departs if x.numero == a["numero"])
    assert x.statut == StatutDepart.A_L_HEURE and x.retard_min == 0


def test_collecte_garde_les_horaires_un_jour(tmp_path):
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    (a,) = prochains(1)
    with respx.mock() as mock:
        gtfs = mock.get(URL_GTFS).mock(return_value=httpx.Response(200, content=GTFS))
        mock.get(URL_RT).mock(return_value=httpx.Response(200, content=flux(mise_a_jour(a, retard_s=300))
                                                          .SerializeToString()))
        with httpx.Client() as client:
            r1 = CollecteurTrains().executer(publieur, sante, client, MAINTENANT)
            r2 = CollecteurTrains().executer(publieur, sante, client, MAINTENANT + timedelta(minutes=2))
    assert r1.etat == r2.etat == Etat.OK, (r1.erreur, r2.erreur)
    assert gtfs.call_count == 1  # le GTFS national n'est téléchargé qu'une fois par jour
    assert (tmp_path / "etat" / FICHIER_HORAIRES).exists()
    f = FichierModule[DonneesTrains].model_validate_json(publieur.chemin("trains").read_text())
    assert f.donnees.halte.nom == "Halte de Cesson-Sévigné"
    assert any(x.statut == StatutDepart.RETARD for x in f.donnees.departs)


def test_temps_reel_en_panne_publie_les_horaires_prevus(tmp_path, monkeypatch):
    monkeypatch.setattr("cesson.commun.collecteur.time.sleep", lambda s: None)  # pas d'attente entre essais
    publieur, sante = Publieur(tmp_path / "public"), Sante(tmp_path / "etat", url_alerte="")
    with respx.mock() as mock:
        mock.get(URL_GTFS).mock(return_value=httpx.Response(200, content=GTFS))
        mock.get(URL_RT).mock(return_value=httpx.Response(503))
        with httpx.Client() as client:
            r = CollecteurTrains().executer(publieur, sante, client, MAINTENANT)
    assert r.etat == Etat.OK
    f = FichierModule[DonneesTrains].model_validate_json(publieur.chemin("trains").read_text())
    assert not f.donnees.temps_reel_disponible


# --- Rémanence des retards et des suppressions ----------------------------------------------------

def test_train_supprime_garde_jusqu_au_suivant(tmp_path):
    """Un train supprimé reste affiché après son heure prévue, jusqu'au départ du train suivant vers la même
    direction (au plus une heure)."""
    a = prochains(1)[0]
    meme_direction = [t for t in prochains(20) if t["direction"] == a["direction"] and t is not a]
    suivant = heure_gtfs("20261116", meme_direction[0]["depart"])
    depart_a = heure_gtfs("20261116", a["depart"])
    f = flux(mise_a_jour(a, supprime=True))
    c = CollecteurTrains(dossier_etat=tmp_path)
    x = next(x for x in c.convertir({"horaires": HORAIRES, "flux": f}, MAINTENANT).departs if x.numero == a["numero"])
    attendu = min(suivant + timedelta(minutes=2), depart_a + timedelta(hours=1))
    assert x.statut == StatutDepart.SUPPRIME and x.visible_jusqu_a == attendu
    # 5 min après son horaire, le flux ne parle plus du train : il reste affiché, toujours supprimé.
    plus_tard = depart_a + timedelta(minutes=5)
    if plus_tard < attendu:
        d = c.convertir({"horaires": HORAIRES, "flux": flux()}, plus_tard)
        x = next(x for x in d.departs if x.numero == a["numero"])
        assert x.statut == StatutDepart.SUPPRIME
    # Après le départ du train suivant, il disparaît.
    d = c.convertir({"horaires": HORAIRES, "flux": flux()}, attendu + timedelta(seconds=1))
    assert all(x.numero != a["numero"] for x in d.departs)


def test_retard_garde_quand_le_flux_n_en_parle_plus(tmp_path):
    (a,) = prochains(1)
    depart_a = heure_gtfs("20261116", a["depart"])
    c = CollecteurTrains(dossier_etat=tmp_path)
    c.convertir({"horaires": HORAIRES, "flux": flux(mise_a_jour(a, retard_s=20 * 60))}, MAINTENANT)
    # 5 min après l'heure prévue, le flux a « oublié » le train, qui n'est pas parti : le retard reste.
    d = c.convertir({"horaires": HORAIRES, "flux": flux()}, depart_a + timedelta(minutes=5))
    x = next(x for x in d.departs if x.numero == a["numero"])
    assert x.statut == StatutDepart.RETARD and x.retard_min == 20
    assert x.visible_jusqu_a == depart_a + timedelta(minutes=22)
    # Parti (heure réelle + 2 min dépassée) : il disparaît.
    d = c.convertir({"horaires": HORAIRES, "flux": flux()}, depart_a + timedelta(minutes=23))
    assert all(x.numero != a["numero"] for x in d.departs)


def test_memoire_perimee_ignoree(tmp_path):
    (a,) = prochains(1)
    c = CollecteurTrains(dossier_etat=tmp_path)
    c.convertir({"horaires": HORAIRES, "flux": flux(mise_a_jour(a, retard_s=3 * 3600))}, MAINTENANT)
    assert (tmp_path / "trains_memoire.json").exists()
    # Plus de 90 min sans confirmation du flux : le retard n'est plus repris.
    d = c.convertir({"horaires": HORAIRES, "flux": flux()}, MAINTENANT + timedelta(minutes=91))
    assert all(x.statut == StatutDepart.THEORIQUE for x in d.departs if x.numero == a["numero"])


def test_les_trains_passes_ne_prennent_pas_la_place_des_prochains(tmp_path):
    a = prochains(1)[0]
    depart_a = heure_gtfs("20261116", a["depart"])
    c = CollecteurTrains(dossier_etat=tmp_path)
    c.convertir({"horaires": HORAIRES, "flux": flux(mise_a_jour(a, retard_s=40 * 60))}, MAINTENANT)
    d = c.convertir({"horaires": HORAIRES, "flux": flux()}, depart_a + timedelta(minutes=10))
    a_venir = [x for x in d.departs if x.direction == a["direction"] and x.heure_theorique >= depart_a + timedelta(minutes=10)]
    assert any(x.numero == a["numero"] for x in d.departs)
    assert len(a_venir) == 8  # les 8 prochains, en plus du train en retard


# --- Changements de grille ------------------------------------------------------------------------

def _grille(jours: dict[date, list[str]]) -> list:
    """Départs vers Rennes : {jour: [« 07:08 », …]} -> (heure de Paris, direction, destination)."""
    from cesson.commun.horaires import PARIS
    return [(datetime.combine(j, datetime.strptime(h, "%H:%M").time(), PARIS), "rennes", "Rennes")
            for j, heures in jours.items() for h in heures]


def _semaines(debut: date, nb: int, avant: list[str], apres: list[str], bascule: date, sauf=None) -> dict:
    jours = {}
    for i in range(7 * nb):
        j = debut + timedelta(days=i)
        if j.isoweekday() <= 5:
            jours[j] = (sauf or {}).get(j, apres if j >= bascule else avant)
    return jours


def test_train_deplace_supprime_et_nouveau():
    from cesson.collecteurs.grille_trains import changements_grille
    lundi = date(2026, 12, 7)
    jours = _semaines(lundi, 5, ["06:42", "07:08", "08:12", "09:00"], ["06:43", "07:06", "08:12", "10:30"],
                      date(2026, 12, 14))
    c = {(x.avant, x.apres): x for x in changements_grille(_grille(jours), lundi)}
    assert set(c) == {("06:42", "06:43"), ("07:08", "07:06"), ("09:00", None), (None, "10:30")}
    assert c[("07:08", "07:06")].a_partir_du == date(2026, 12, 14)
    assert c[("07:08", "07:06")].jours == [1, 2, 3, 4, 5]


def test_absence_d_un_jour_et_ferie_ignores():
    from cesson.collecteurs.grille_trains import changements_grille
    lundi = date(2026, 12, 7)
    # Le 7h08 manque un jeudi (travaux) et le jour de Noël (vendredi férié), mais reste ensuite : rien à signaler.
    jours = _semaines(lundi, 5, ["07:08"], ["07:08"], lundi,
                      sauf={date(2026, 12, 17): ["07:30"], date(2026, 12, 25): []})
    assert changements_grille(_grille(jours), lundi) == []


def test_changement_en_fin_d_horizon_attendu():
    from cesson.collecteurs.grille_trains import changements_grille
    lundi = date(2026, 12, 7)
    # Une seule semaine avec la nouvelle grille : trop tôt pour conclure.
    jours = _semaines(lundi, 5, ["07:08"], ["07:06"], date(2027, 1, 4))
    assert changements_grille(_grille(jours), lundi) == []


def test_changements_publies_et_signales_une_fois(tmp_path):
    from cesson.collecteurs.trains import FICHIER_CHANGEMENTS
    envoyes = []
    sante = Sante(tmp_path / "etat", url_alerte="")
    sante.alerter = envoyes.append
    publieur = Publieur(tmp_path / "public")
    collecteur = CollecteurTrains()
    with respx.mock() as mock:
        mock.get(URL_GTFS).mock(return_value=httpx.Response(200, content=GTFS))
        mock.get(URL_RT).mock(return_value=httpx.Response(503))
        with httpx.Client() as client:
            for _ in range(2):
                assert collecteur.executer(publieur, sante, client, MAINTENANT).etat == Etat.OK
    archives = list((tmp_path / "archives" / "trains").glob("*.json.gz"))
    assert [a.name for a in archives] == ["2026-11-16T0700.json.gz"]  # 7h à Paris : une archive par export
    f = FichierModule[DonneesTrains].model_validate_json(publieur.chemin("trains").read_text())
    # Le GTFS de test ne couvre que quelques jours : aucun changement durable ne peut y être vu.
    assert f.donnees.changements == [] and envoyes == []
    # Un changement durable : signalé une seule fois, puis oublié quand il n'est plus publié.
    from cesson.collecteurs.grille_trains import ChangementGrille
    collecteur._changements = [ChangementGrille(direction="rennes", avant="07:08", apres="07:06", destination="Rennes",
                                                a_partir_du=date(2026, 12, 14), jours=[1, 2, 3, 4, 5])]
    collecteur._signaler_changements(sante)
    collecteur._signaler_changements(sante)
    assert len(envoyes) == 1 and "7h08 → 7h06 vers Rennes" in envoyes[0] and "14/12" in envoyes[0]
    assert (tmp_path / "etat" / FICHIER_CHANGEMENTS).exists()
