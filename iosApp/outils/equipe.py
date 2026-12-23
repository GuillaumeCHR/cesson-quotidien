"""Identifiant d'équipe Apple (Team ID), lu dans App Store Connect avec la clé d'API : un secret de moins à saisir.

Variables : ASC_KEY_ID, ASC_ISSUER_ID, ASC_KEY_PATH. Demande PyJWT et cryptography. Écrit l'identifiant sur la sortie.
"""
import json
import os
import sys
import time
import urllib.request
from pathlib import Path

import jwt

IDENTIFIANT = "com.yogistudio.cesson"
maintenant = int(time.time())
jeton = jwt.encode({"iss": os.environ["ASC_ISSUER_ID"], "iat": maintenant, "exp": maintenant + 600, "aud": "appstoreconnect-v1"},
                   Path(os.environ["ASC_KEY_PATH"]).read_text(), algorithm="ES256", headers={"kid": os.environ["ASC_KEY_ID"]})
requete = urllib.request.Request(f"https://api.appstoreconnect.apple.com/v1/bundleIds?filter[identifier]={IDENTIFIANT}&limit=200",
                                 headers={"Authorization": f"Bearer {jeton}"})
with urllib.request.urlopen(requete, timeout=30) as r:
    trouves = [b["attributes"] for b in json.load(r)["data"] if b["attributes"]["identifier"] == IDENTIFIANT]
if not trouves:
    sys.exit(f"L'identifiant {IDENTIFIANT} n'existe pas encore : le créer sur developer.apple.com (Identifiers), avec Push Notifications.")
print(trouves[0]["seedId"])
