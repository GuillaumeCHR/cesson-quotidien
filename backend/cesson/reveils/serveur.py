"""Inscription des iPhone aux réveils : deux adresses, derrière nginx (127.0.0.1 seulement).

    POST /reveils/inscrire  {"jeton": "…", "bac_a_sable": false}
    POST /reveils/retirer   {"jeton": "…"}

Aucun journal des requêtes : ni adresse, ni jeton n'y sont écrits.
"""

from __future__ import annotations

import json
import logging
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from .faits import PARIS
from .registre import JETON, Registre, RegistrePlein

log = logging.getLogger(__name__)
TAILLE_MAX = 1024


def creer_serveur(registre: Registre, port: int) -> ThreadingHTTPServer:
    class Accueil(BaseHTTPRequestHandler):
        timeout = 10  # un client qui n'envoie rien ne bloque pas un fil pour toujours
        server_version, sys_version = "cesson", ""

        def do_POST(self) -> None:
            self.send_response(self._traiter())
            self.send_header("Content-Length", "0")
            self.end_headers()

        def _traiter(self) -> int:
            if self.path not in ("/reveils/inscrire", "/reveils/retirer"):
                return 404
            try:
                taille = int(self.headers.get("Content-Length", ""))
            except ValueError:
                return 411
            if not 0 < taille <= TAILLE_MAX:
                return 413
            try:
                corps = json.loads(self.rfile.read(taille))
                jeton, bac_a_sable = corps["jeton"], corps.get("bac_a_sable", False)
            except (ValueError, KeyError, TypeError, AttributeError):
                return 400
            if not isinstance(jeton, str) or not JETON.fullmatch(jeton) or not isinstance(bac_a_sable, bool):
                return 400
            try:
                if self.path.endswith("inscrire"):
                    registre.inscrire(jeton, bac_a_sable, datetime.now(PARIS).date())
                else:
                    registre.retirer(jeton)
            except RegistrePlein:
                log.error("réveils : registre plein")
                return 503
            return 204

        def log_message(self, *_) -> None:
            pass

    return ThreadingHTTPServer(("127.0.0.1", port), Accueil)
