import base64
import json
import threading
from datetime import date, datetime, timedelta

import httpx
import pytest
import respx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

from cesson.__main__ import main
from cesson.commun.collecteur import ErreurSource
from cesson.reveils import apns, registre as module_registre
from cesson.reveils.faits import PARIS, Memoire, faits, faut_reveiller
from cesson.reveils.registre import Inscription, Registre, RegistrePlein
from cesson.reveils.serveur import creer_serveur

A, B = "a" * 64, "b" * 64
MIDI = datetime(2026, 12, 23, 12, 0, tzinfo=PARIS)
AUJOURDHUI = date(2026, 12, 23)


def publier(dossier, module, donnees):
    dossier.mkdir(exist_ok=True)
    (dossier / f"{module}.json").write_text(json.dumps({"module": module, "donnees": donnees}))


def train(**champs):
    return {"heure_theorique": "2026-12-23T11:02:00Z", "direction": "est", "statut": "a_l_heure", "retard_min": 0} | champs


# --- Registre -----------------------------------------------------------------------------------

def test_registre_inscrit_et_retire(tmp_path):
    r = Registre(tmp_path / "reveils")
    r.inscrire(A, False, AUJOURDHUI)
    r.inscrire(B, True, AUJOURDHUI)
    assert r.lire()[B].bac_a_sable
    assert r.chemin.stat().st_mode & 0o777 == 0o600
    r.retirer(A, "inconnu")
    assert list(r.lire()) == [B]


def test_registre_oublie_les_jetons_sans_nouvelle(tmp_path):
    r = Registre(tmp_path)
    r.inscrire(A, False, AUJOURDHUI - timedelta(days=91))
    r.inscrire(B, False, AUJOURDHUI - timedelta(days=90))
    r.oublier_les_anciens(AUJOURDHUI)
    assert list(r.lire()) == [B]


def test_registre_plein_garde_les_inscrits(tmp_path, monkeypatch):
    monkeypatch.setattr(module_registre, "MAXIMUM", 1)
    r = Registre(tmp_path)
    r.inscrire(A, False, AUJOURDHUI)
    r.inscrire(A, False, AUJOURDHUI)  # déjà connu : renouvelé
    with pytest.raises(RegistrePlein):
        r.inscrire(B, False, AUJOURDHUI)


# --- Service d'inscription ----------------------------------------------------------------------

@pytest.fixture
def service(tmp_path):
    r = Registre(tmp_path)
    s = creer_serveur(r, 0)
    threading.Thread(target=s.serve_forever, daemon=True).start()
    yield f"http://127.0.0.1:{s.server_port}", r
    s.shutdown()
    s.server_close()


def test_service_inscrit_puis_retire(service):
    base, r = service
    assert httpx.post(f"{base}/reveils/inscrire", json={"jeton": A, "bac_a_sable": True}).status_code == 204
    assert r.lire()[A].bac_a_sable
    assert httpx.post(f"{base}/reveils/retirer", json={"jeton": A}).status_code == 204
    assert r.lire() == {}


@pytest.mark.parametrize("corps", [{"jeton": "xyz"}, {"jeton": A.upper()}, {}, [], {"jeton": 3}, {"jeton": A, "bac_a_sable": "oui"}])
def test_service_refuse_ce_qui_n_est_pas_un_jeton(service, corps):
    base, r = service
    assert httpx.post(f"{base}/reveils/inscrire", json=corps).status_code == 400
    assert r.lire() == {}


def test_service_refuse_le_reste(service):
    base, _ = service
    assert httpx.post(f"{base}/autre", json={"jeton": A}).status_code == 404
    assert httpx.post(f"{base}/reveils/inscrire", content=b"x" * 2000).status_code == 413
    assert httpx.get(f"{base}/reveils/inscrire").status_code == 501


# --- Faits --------------------------------------------------------------------------------------

def test_faits_rien_a_signaler(tmp_path):
    publier(tmp_path, "vigilance_meteo", {"jours": [{"debut": "2026-12-23T09:00:00Z", "fin": "2026-12-23T23:00:00Z", "phenomenes": []}]})
    publier(tmp_path, "qualite_air", {"jours": [{"date": "2026-12-23", "code": 2}, {"date": "2026-12-22", "code": 5}, {"date": "2026-12-24", "code": 7}]})
    publier(tmp_path, "trains", {"departs": [train(), train(retard_min=4)]})
    assert faits(tmp_path, MIDI) == set()


def test_faits_de_chaque_module(tmp_path):
    publier(tmp_path, "vigilance_meteo", {"jours": [{"debut": "2026-12-23T23:00:00Z", "fin": "2026-12-24T23:00:00Z",
                                                     "phenomenes": [{"id": "1", "couleur": "orange"}]}]})
    publier(tmp_path, "qualite_air", {"jours": [{"date": "2026-12-24", "code": 3}]})
    publier(tmp_path, "pollens", {"jours": [{"date": "2026-12-23", "code": 1, "alerte": True}]})
    publier(tmp_path, "episodes_pollution", {"jours": [{"date": "2026-12-23", "etat": "information"}]})
    publier(tmp_path, "epidemies", {"indicateurs": [{"id": "grippe", "niveau": "eleve"}, {"id": "covid", "niveau": "faible"}]})
    publier(tmp_path, "trains", {"departs": [train(statut="supprime"), train(statut="retard", retard_min=13, direction="rennes")],
                                 "changements": [{"a_partir_du": "2026-12-28", "direction": "est", "avant": "07:01", "apres": None}],
                                 "perturbations": [{"zone": "bretagne", "episode": "2026-12-23|bretagne"}]})
    publier(tmp_path, "agenda", {"evenements": [{"id": "x", "statut": "Annulé"}, {"id": "y"}]})
    assert faits(tmp_path, MIDI) == {
        "vigilance|2026-12-24|1|orange", "air|2026-12-24|3", "pollens|2026-12-23|1|alerte", "episode|2026-12-23|information",
        "epidemie|grippe|eleve", "train|2026-12-23T11:02:00Z|est|supprime", "train|2026-12-23T11:02:00Z|rennes|10",
        "grille|2026-12-28|est|07:01|None", "spectacle|x|Annulé",
        "perturbation|2026-12-23|bretagne"}


def test_un_module_abime_ne_prive_pas_des_autres(tmp_path):
    publier(tmp_path, "trains", {"departs": [{"inattendu": 1}]})
    publier(tmp_path, "agenda", {"evenements": [{"id": "x", "statut": "Reporté"}]})
    assert faits(tmp_path, MIDI) == {"spectacle|x|Reporté"}


def test_reveil_sur_fait_nouveau_seulement():
    memoire = Memoire(faits=["a", "b"], dernier_envoi=MIDI - timedelta(hours=1))
    assert faut_reveiller({"a", "c"}, memoire, MIDI)
    assert not faut_reveiller({"a"}, memoire, MIDI)  # une alerte levée ne réveille personne


def test_reveils_espaces_et_jamais_la_nuit():
    assert not faut_reveiller({"c"}, Memoire(dernier_envoi=MIDI - timedelta(minutes=14)), MIDI)
    assert faut_reveiller({"c"}, Memoire(dernier_envoi=MIDI - timedelta(minutes=15)), MIDI)
    assert not faut_reveiller({"c"}, Memoire(), MIDI.replace(hour=3))
    assert not faut_reveiller({"c"}, Memoire(), MIDI.replace(hour=23))


def test_reveils_reguliers_pour_la_meteo_du_matin():
    matin = MIDI.replace(hour=5, minute=36)
    veille = Memoire(dernier_envoi=matin - timedelta(hours=8))
    assert faut_reveiller(set(), veille, matin)
    assert not faut_reveiller(set(), Memoire(dernier_envoi=matin - timedelta(minutes=1)), matin + timedelta(minutes=20))
    assert not faut_reveiller(set(), veille, matin.replace(hour=7))  # Pi éteint à l'heure dite : trop tard


# --- Apple --------------------------------------------------------------------------------------

@pytest.fixture
def cle(tmp_path):
    prive = ec.generate_private_key(ec.SECP256R1())
    p8 = tmp_path / "apns.p8"
    p8.write_bytes(prive.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
    return prive, {"equipe": "EQUIPE1234", "cle_id": "CLE1234567", "fichier": str(p8)}


def test_signature_verifiable_par_apple(cle):
    prive, secrets = cle
    entete, contenu, signature = apns.signer(secrets, 1_766_000_000).split(".")
    decoder = lambda s: base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))
    assert json.loads(decoder(entete)) == {"alg": "ES256", "kid": "CLE1234567"}
    assert json.loads(decoder(contenu)) == {"iss": "EQUIPE1234", "iat": 1_766_000_000}
    brut = decoder(signature)
    assert len(brut) == 64
    der = encode_dss_signature(int.from_bytes(brut[:32]), int.from_bytes(brut[32:]))
    prive.public_key().verify(der, f"{entete}.{contenu}".encode(), ec.ECDSA(hashes.SHA256()))


def test_cle_absente(tmp_path):
    with pytest.raises(ErreurSource):
        apns.signer({"equipe": "E", "cle_id": "C", "fichier": str(tmp_path / "rien.p8")}, 0)


@respx.mock
def test_envoi_silencieux_et_jetons_morts():
    ok = respx.post(f"{apns.SERVEUR}/3/device/{A}").respond(200)
    parti = respx.post(f"{apns.SERVEUR_BAC_A_SABLE}/3/device/{B}").respond(410, json={"reason": "Unregistered"})
    faux = respx.post(f"{apns.SERVEUR}/3/device/{'c' * 64}").respond(400, json={"reason": "BadDeviceToken"})
    surcharge = respx.post(f"{apns.SERVEUR}/3/device/{'d' * 64}").respond(503)
    i = Inscription(vu_le=AUJOURDHUI)
    with httpx.Client() as client:
        acceptes, morts = apns.reveiller(client, [(A, i), (B, Inscription(bac_a_sable=True, vu_le=AUJOURDHUI)),
                                                  ("c" * 64, i), ("d" * 64, i)], "signature", 1000)
    assert (acceptes, morts) == (1, [B, "c" * 64])
    assert parti.called and faux.called and surcharge.called
    requete = ok.calls.last.request
    assert json.loads(requete.content) == {"aps": {"content-available": 1}}  # rien d'autre ne part chez Apple
    assert requete.headers["apns-push-type"] == "background" and requete.headers["apns-priority"] == "5"


@respx.mock
def test_cle_refusee_arrete_l_envoi():
    respx.post(url__startswith=apns.SERVEUR).respond(403, json={"reason": "InvalidProviderToken"})
    with httpx.Client() as client, pytest.raises(ErreurSource, match="InvalidProviderToken"):
        apns.reveiller(client, [(A, Inscription(vu_le=AUJOURDHUI))], "signature", 0)


# --- Commande -----------------------------------------------------------------------------------

@respx.mock
def test_commande_envoyer(tmp_path, cle, monkeypatch, capsys, caplog):
    caplog.set_level("INFO")
    import cesson.reveils.faits as f
    monkeypatch.setattr(f, "OUVERTURE", f.time(0, 0))
    monkeypatch.setattr(f, "FERMETURE", f.time(23, 59, 59, 999999))
    monkeypatch.setattr(f, "REGULIERS", ())
    _, secrets = cle
    env = tmp_path / "apns.env"
    env.write_text("\n".join(f"{k}={v}" for k, v in secrets.items()))
    monkeypatch.setenv("CESSON_APNS", str(env))
    public, dossier = tmp_path / "public", tmp_path / "reveils"
    publier(public, "agenda", {"evenements": [{"id": "x", "statut": "Annulé"}]})
    route = respx.post(url__startswith=apns.SERVEUR).respond(200)
    commande = ["reveils", "envoyer", "--public", str(public), "--registre", str(dossier)]

    assert main(commande) == 0 and not route.called  # personne d'inscrit

    Registre(dossier).inscrire(A, False, datetime.now(PARIS).date())
    route.mock(side_effect=httpx.ConnectError("coupé"))
    assert main(commande) == 1  # Apple injoignable : on réessaiera
    route.mock(side_effect=None, return_value=httpx.Response(200))
    assert main(commande) == 0
    envois = route.call_count
    assert main(commande) == 0 and route.call_count == envois  # rien de nouveau depuis
    assert A not in capsys.readouterr().out + caplog.text  # aucun jeton dans les journaux


def test_commande_sans_cle_apns(tmp_path, monkeypatch, capsys):
    import cesson.reveils.faits as f
    monkeypatch.setattr(f, "faut_reveiller", lambda *_: True)
    monkeypatch.setenv("CESSON_APNS", str(tmp_path / "absent.env"))
    Registre(tmp_path).inscrire(A, False, datetime.now(PARIS).date())
    assert main(["reveils", "envoyer", "--public", str(tmp_path), "--registre", str(tmp_path)]) == 1
    assert "illisibles" in capsys.readouterr().err
