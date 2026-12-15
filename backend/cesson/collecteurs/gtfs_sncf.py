"""Téléchargement prudent du GTFS national SNCF, partagé par les modules trains et trains_retour.

Deux protections, nées du changement de service du 14/12/2026 : l'export publié ce matin-là ne contenait aucun
train du jour (corrigé par la SNCF dans l'après-midi), et l'extraction, gardée 20 h, a vidé les cartes toute la
journée.

- Le GTFS est revérifié toutes les heures par une requête conditionnelle (If-None-Match / If-Modified-Since) :
  un export corrigé est pris dans l'heure, et un export inchangé ne coûte qu'une réponse 304.
- Un jour de la semaine à venir qui avait des trains dans l'extraction précédente et n'en a plus aucun dans la
  nouvelle est un export incomplet, pas une décision de la SNCF (une fermeture de ligne prévue figure des semaines
  à l'avance dans les exports) : les trains de l'extraction précédente sont gardés pour ce jour. Une suppression
  de dernière minute passe par le temps réel, qui marque alors les trains supprimés.
"""

from __future__ import annotations

from collections.abc import Callable
from datetime import date, datetime, timedelta
from typing import Any

import httpx

from ..commun.collecteur import obtenir

URL_GTFS = "https://eu.ftp.opendatasoft.com/sncf/plandata/Export_OpenData_SNCF_GTFS_NewTripId.zip"
VERIFICATION = timedelta(hours=1)  # revérification du GTFS (requête conditionnelle)
AGE_MAX_HORAIRES = timedelta(hours=20)  # au-delà, nouvelle extraction même si l'export n'a pas changé (fenêtre glissante)
JOURS_PROTEGES = 7  # jours à venir dont un export incomplet ne peut pas effacer les trains


def a_verifier(actuel: dict | None, maintenant: datetime) -> bool:
    """Vrai s'il faut interroger la SNCF : pas d'extraction, ou dernière vérification vieille d'une heure."""
    if actuel is None:
        return True
    verifie = datetime.fromisoformat(actuel.get("verifie_le") or actuel["genere_le"])
    return maintenant - verifie >= VERIFICATION


def telecharger(client: httpx.Client, actuel: dict | None, maintenant: datetime) -> httpx.Response | None:
    """Le GTFS, ou None s'il n'a pas changé depuis l'extraction [actuel] (encore assez récente pour resservir)."""
    entetes = {}
    if actuel is not None and maintenant - datetime.fromisoformat(actuel["genere_le"]) < AGE_MAX_HORAIRES:
        if actuel.get("gtfs_etag"):
            entetes["If-None-Match"] = actuel["gtfs_etag"]
        if actuel.get("gtfs_modifie_le"):
            entetes["If-Modified-Since"] = actuel["gtfs_modifie_le"]
    if entetes:
        r = client.get(URL_GTFS, headers=entetes, timeout=client.timeout)
        if r.status_code == 304:
            return None
        if r.status_code == 200:
            return r
    return obtenir(client, URL_GTFS)


def signature(r: httpx.Response) -> dict[str, str]:
    """De quoi reconnaître l'export à la prochaine vérification."""
    return {"gtfs_etag": r.headers.get("etag", ""), "gtfs_modifie_le": r.headers.get("last-modified", "")}


def combler(neufs: list[dict], anciens: list[dict], aujourdhui: date, cle: Callable[[dict], Any]) -> list[str]:
    """Reprend dans [neufs] les trains des [anciens] pour les jours protégés que le nouvel export a vidés.

    Chaque élément porte ses jours de circulation (`dates`, « AAAAMMJJ ») ; [cle] identifie un même départ d'un
    export à l'autre. Rend les jours comblés.
    """
    protege = {(aujourdhui + timedelta(days=i)).strftime("%Y%m%d") for i in range(JOURS_PROTEGES)}
    avant = {j for a in anciens for j in a["dates"] if j in protege}
    apres = {j for n in neufs for j in n["dates"] if j in protege}
    trous = sorted(avant - apres)
    if not trous:
        return []
    par_cle = {cle(n): n for n in neufs}
    for a in anciens:
        jours = [j for j in a["dates"] if j in trous]
        if not jours:
            continue
        n = par_cle.get(cle(a))
        if n is None:
            n = par_cle[cle(a)] = {**a, "dates": []}
            neufs.append(n)
        n["dates"] = sorted(set(n["dates"]) | set(jours))
    return trous
