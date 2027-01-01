import json
from datetime import datetime, timedelta, timezone
from pathlib import Path

import httpx
import respx
from google.transit import gtfs_realtime_pb2 as rt

from cesson.collecteurs.perturbations_trains import (
    AGE_MAX, RELECTURE, URL_ALERTES, Alerte, Perturbation, Releve, axes_du_gtfs, choisir, enregistrer, lire_alertes, relever, resumer, texte_simple,
)
from cesson.collecteurs.trains import decoder_rt

FIXTURES = Path(__file__).parent / "fixtures"
# Flux réel du 1er janvier 2027 (tempête Eric) : les messages qui citent des trains bretons ou parisiens, et 12 autres.
FLUX = (FIXTURES / "sncf_alertes_tempete.pb").read_bytes()
AXES = json.loads((FIXTURES / "sncf_axes_tempete.json").read_text())
SUIVIS = {n for zones in AXES.values() for numeros in zones.values() for n in numeros}
MAINTENANT = datetime(2027, 1, 1, 11, 0, tzinfo=timezone.utc)


def releve(*alertes: Alerte) -> Releve:
    return Releve(lu_le=MAINTENANT, alertes=list(alertes))


def alerte(zone: str, n: int, debut: int = 0) -> Alerte:
    return Alerte(titre="Panne", texte="Texte.", numeros=AXES["20270101"][zone][debut:debut + n])


def test_tempete_eric():
    bretagne, paris = choisir(Releve(lu_le=MAINTENANT, alertes=lire_alertes(decoder_rt(FLUX), SUIVIS, MAINTENANT)), AXES, MAINTENANT)
    assert (bretagne.zone, bretagne.titre) == ("bretagne", "TEMPETE ERIC du 01.01.2027")
    assert "aucun train du réseau BreizhGo ne circulera vendredi 1er janvier." in bretagne.texte
    assert (paris.zone, paris.libelle) == ("paris", "Bretagne – Paris-Montparnasse")
    assert paris.titre == "Perturbations des circulations TGV en raison des intempéries"
    assert "certains TGV sont supprimés" in paris.texte
    assert resumer([bretagne, paris]) == "Tempête : trains perturbés en Bretagne et vers Paris"
    assert bretagne.resume == "Tempête : trains perturbés en Bretagne"
    assert paris.resume == "Intempéries : trains perturbés vers Paris"
    for p in (bretagne, paris):
        assert "<" not in p.texte and "&" not in p.texte and "  " not in p.texte
        assert p.episode == f"2027-01-01|{p.zone}"


def test_toutes_les_alertes_en_une_ligne():
    def p(zone, titre, texte=""):
        return Perturbation(zone=zone, libelle="", resume="", titre=titre, texte=texte, episode="", url="")
    panne = p("bretagne", "Trafic interrompu", "À la suite d'une panne de signalisation à Rennes")
    assert resumer([]) is None
    assert resumer([panne]) == "Panne : trains perturbés en Bretagne"
    assert resumer([p("bretagne", "Mouvement social", "En raison d'une panne…")]) == "Grève : trains perturbés en Bretagne"  # le titre d'abord
    assert resumer([panne, p("paris", "Grève")]) == "Panne, grève : trains perturbés en Bretagne et vers Paris"
    assert resumer([p("bretagne", "Trafic interrompu"), p("paris", "Train supprimé")]) == "Trains perturbés en Bretagne et vers Paris"


def test_incident_isole_ignore():
    assert choisir(releve(alerte("bretagne", 10), alerte("paris", 2)), AXES, MAINTENANT) == []
    # Trois TGV sur 39 : moins d'un dixième. Deux messages de trois trains : davantage.
    assert choisir(releve(alerte("paris", 3)), AXES, MAINTENANT) == []
    assert [p.zone for p in choisir(releve(alerte("paris", 3), alerte("paris", 3, 3)), AXES, MAINTENANT)] == ["paris"]


def test_messages_de_service_travaux_et_messages_finis_ignores():
    def flux(titre="Panne", cause=rt.Alert.OTHER_CAUSE, debut=0, fin=0) -> rt.FeedMessage:
        f = rt.FeedMessage()
        a = f.entity.add(id="1").alert
        a.cause = cause
        a.header_text.translation.add(text=titre, language="fr")
        a.informed_entity.add().trip.trip_id = f"OCESN{AXES['20270101']['bretagne'][0]}F"
        a.active_period.add(start=debut, end=fin)
        return f
    t = int(MAINTENANT.timestamp())
    assert len(lire_alertes(flux(), SUIVIS, MAINTENANT)) == 1
    assert len(lire_alertes(flux(debut=t + 3600, fin=4102444800), SUIVIS, MAINTENANT)) == 1  # « 2100 » : sans fin connue
    for ecarte in (flux("AFFLUENCE"), flux("Voitures hors quai"), flux("Travaux : ligne 14"), flux(cause=rt.Alert.MAINTENANCE),
                   flux(debut=1, fin=t - 60), flux(debut=t + 30 * 3600)):
        assert lire_alertes(ecarte, SUIVIS, MAINTENANT) == []


def test_un_episode_par_perturbation():
    r = releve(alerte("bretagne", 100))
    def episode(quand):
        return choisir(r, {d.strftime("%Y%m%d"): AXES["20270101"] for d in (quand, quand + timedelta(days=1))}, quand)[0].episode
    assert episode(MAINTENANT) == "2027-01-01|bretagne"
    for h in range(6, 42, 6):  # la tempête dure : même épisode, même si le message change
        assert episode(MAINTENANT + timedelta(hours=h)) == "2027-01-01|bretagne"
    assert episode(MAINTENANT + timedelta(days=4)) == "2027-01-05|bretagne"


@respx.mock
def test_flux_relu_avec_mesure_et_panne(tmp_path):
    route = respx.get(URL_ALERTES).mock(return_value=httpx.Response(200, content=FLUX))
    with httpx.Client() as client:
        r = relever(client, tmp_path, SUIVIS, MAINTENANT)
        assert r.alertes and route.call_count == 1
        enregistrer(tmp_path, r)
        assert relever(client, tmp_path, SUIVIS, MAINTENANT + timedelta(minutes=2)) == r and route.call_count == 1
        route.mock(return_value=httpx.Response(200, content=b"\xff\xff"))  # illisible : le dernier relevé, puis plus rien
        assert relever(client, tmp_path, SUIVIS, MAINTENANT + RELECTURE) == r
        assert relever(client, tmp_path, SUIVIS, MAINTENANT + AGE_MAX + timedelta(minutes=1)) is None


def test_axes_du_gtfs():
    axes = axes_du_gtfs({"OCESN8619F1": {"87391003", "87471003"}, "OCESN855207F1": {"87334490", "87471003"}, "OCESN1F": {"87391003"}},
                        {"OCESN8619F1": {"20270101"}, "OCESN855207F1": {"20270101", "20270102"}, "OCESN1F": {"20270101"}})
    assert axes == {"20270101": {"bretagne": ["855207"], "paris": ["8619"]}, "20270102": {"bretagne": ["855207"]}}


def test_texte_simple():
    assert texte_simple("<p>L&#39;été&nbsp;<b>à</b> Rennes .</p>\n<p>Suite</p>") == "L'été à Rennes. Suite"
