"""Jetons APNs des iPhone à réveiller : le jeton, le service d'Apple à utiliser et le jour du dernier signe de vie.

Ni adresse IP, ni modèle, ni alertes choisies. Un jeton disparaît quand l'app le retire (alertes coupées), quand Apple
le dit périmé (app désinstallée) ou après 90 jours sans nouvelle (l'app se rappelle au serveur chaque semaine).
"""

from __future__ import annotations

import fcntl
import json
import os
import re
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import date, timedelta
from pathlib import Path

from pydantic import BaseModel

from ..commun.publication import ecrire_atomique

FICHIER = "jetons.json"
JETON = re.compile(r"[0-9a-f]{64,200}")
OUBLI = timedelta(days=90)
MAXIMUM = 20_000  # bien plus que d'habitants : au-delà, quelqu'un remplit le registre exprès


class Inscription(BaseModel):
    bac_a_sable: bool = False  # version de développement : autre serveur d'Apple
    vu_le: date


class RegistrePlein(Exception):
    pass


class Registre:
    def __init__(self, dossier: Path):
        self.dossier = Path(dossier)
        self.chemin = self.dossier / FICHIER

    def lire(self) -> dict[str, Inscription]:
        if not self.chemin.exists():
            return {}
        return {k: Inscription.model_validate(v) for k, v in json.loads(self.chemin.read_text(encoding="utf-8")).items()}

    @contextmanager
    def _modifier(self) -> Iterator[dict[str, Inscription]]:
        """Le service d'inscription et l'envoi (cron) écrivent tous deux ici : un verrou entre processus."""
        self.dossier.mkdir(parents=True, exist_ok=True)
        with open(self.dossier / ".verrou", "w") as verrou:
            fcntl.flock(verrou, fcntl.LOCK_EX)
            avant = self.lire()
            apres = dict(avant)
            yield apres
            if apres != avant:
                contenu = {k: v.model_dump(mode="json") for k, v in sorted(apres.items())}
                ecrire_atomique(self.chemin, json.dumps(contenu) + "\n")
                os.chmod(self.chemin, 0o600)

    def inscrire(self, jeton: str, bac_a_sable: bool, aujourdhui: date) -> None:
        with self._modifier() as jetons:
            if jeton not in jetons and len(jetons) >= MAXIMUM:
                raise RegistrePlein
            jetons[jeton] = Inscription(bac_a_sable=bac_a_sable, vu_le=aujourdhui)

    def retirer(self, *a_retirer: str) -> None:
        with self._modifier() as jetons:
            for j in a_retirer:
                jetons.pop(j, None)

    def oublier_les_anciens(self, aujourdhui: date) -> None:
        with self._modifier() as jetons:
            for j in [j for j, i in jetons.items() if aujourdhui - i.vu_le > OUBLI]:
                del jetons[j]
