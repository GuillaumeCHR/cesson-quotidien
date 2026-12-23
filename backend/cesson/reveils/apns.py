"""Envoi des réveils silencieux à Apple (APNs, HTTP/2, clé .p8 du compte développeur).

Identifiants dans /srv/cesson/secrets/apns.env, jamais dans le dépôt :
    equipe=XXXXXXXXXX            (Team ID)
    cle_id=XXXXXXXXXX            (identifiant de la clé APNs)
    fichier=/srv/cesson/secrets/apns.p8
"""

from __future__ import annotations

import base64
import json
import logging
from collections.abc import Iterable, Mapping
from pathlib import Path

import httpx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature

from ..commun.collecteur import ErreurSource
from .registre import Inscription

log = logging.getLogger(__name__)
SUJET = "com.yogistudio.cesson"
SERVEUR = "https://api.push.apple.com"
SERVEUR_BAC_A_SABLE = "https://api.sandbox.push.apple.com"
CORPS = {"aps": {"content-available": 1}}
CONSERVATION_S = 3600  # iPhone éteint : au-delà d'une heure, l'app se mettra à jour à son ouverture

# Réponses d'Apple qui condamnent un jeton (app désinstallée, jeton d'une autre app ou inventé).
JETONS_MORTS = {"BadDeviceToken", "Unregistered", "ExpiredToken", "DeviceTokenNotForTopic"}


def _b64(octets: bytes) -> str:
    return base64.urlsafe_b64encode(octets).rstrip(b"=").decode()


def signer(secrets: Mapping[str, str], emis_le: int) -> str:
    """Jeton d'authentification ES256 (JWT) demandé par Apple, valable une heure."""
    try:
        cle = serialization.load_pem_private_key(Path(secrets["fichier"]).read_bytes(), password=None)
    except (OSError, ValueError) as e:
        raise ErreurSource(f"clé APNs illisible ({secrets['fichier']})") from e
    if not isinstance(cle, ec.EllipticCurvePrivateKey):
        raise ErreurSource("clé APNs : une clé .p8 d'Apple (courbe P-256) est attendue")
    contenu = ".".join(_b64(json.dumps(x, separators=(",", ":")).encode()) for x in (
        {"alg": "ES256", "kid": secrets["cle_id"]}, {"iss": secrets["equipe"], "iat": emis_le}))
    r, s = decode_dss_signature(cle.sign(contenu.encode(), ec.ECDSA(hashes.SHA256())))
    return f"{contenu}.{_b64(r.to_bytes(32) + s.to_bytes(32))}"


def reveiller(client: httpx.Client, jetons: Iterable[tuple[str, Inscription]], autorisation: str,
              maintenant: int) -> tuple[int, list[str]]:
    """Envoie un réveil à chaque jeton. Rend le nombre d'envois acceptés et les jetons à oublier."""
    acceptes, morts = 0, []
    entetes = {
        "authorization": f"bearer {autorisation}",
        "apns-topic": SUJET,
        "apns-push-type": "background",
        "apns-priority": "5",  # imposé par Apple pour un réveil silencieux
        "apns-expiration": str(maintenant + CONSERVATION_S),
        "apns-collapse-id": "reveil",
    }
    for jeton, inscription in jetons:
        serveur = SERVEUR_BAC_A_SABLE if inscription.bac_a_sable else SERVEUR
        try:
            r = client.post(f"{serveur}/3/device/{jeton}", json=CORPS, headers=entetes)
        except httpx.HTTPError as e:
            log.warning("réveils : Apple injoignable (%s)", type(e).__name__)
            continue
        if r.status_code == 200:
            acceptes += 1
            continue
        try:
            raison = r.json().get("reason", "")
        except ValueError:
            raison = ""
        if r.status_code == 410 or raison in JETONS_MORTS:
            morts.append(jeton)
        elif r.status_code == 403:  # clé refusée : inutile d'insister, tous les envois échoueraient
            raise ErreurSource(f"clé APNs refusée par Apple ({raison or 'HTTP 403'})")
        else:
            log.warning("réveils : HTTP %s %s", r.status_code, raison)
    return acceptes, morts
