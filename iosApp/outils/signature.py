"""Signature de distribution, préparée avec l'API d'App Store Connect.

xcodebuild refuse la clé d'équipe quand il se connecte lui-même à Apple (« exportArchive Authentication failed ») alors que
l'API l'accepte. Ce script crée donc un certificat et deux profils pour un seul envoi, puis les efface. Révoquer ce
certificat ne touche pas les versions déjà envoyées : Apple les signe de nouveau.

    signature.py creer DOSSIER       certificat, profils, options d'export ; contrôle les droits des profils
    signature.py effacer DOSSIER     efface seulement ce que « creer » a noté dans DOSSIER/etat.json
    signature.py attendre NUMERO     attend qu'Apple ait traité le build NUMERO

Variables : ASC_KEY_ID, ASC_ISSUER_ID, ASC_KEY_PATH. Demande PyJWT et cryptography.
"""
import base64
import json
import os
import plistlib
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

import jwt
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

API = os.environ.get("ASC_API", "https://api.appstoreconnect.apple.com")
APP = "com.yogistudio.cesson"
WIDGET = "com.yogistudio.cesson.widget"
GROUPE = "group.com.yogistudio.cesson"


def appel(methode, chemin, corps=None):
    maintenant = int(time.time())
    jeton = jwt.encode({"iss": os.environ["ASC_ISSUER_ID"], "iat": maintenant, "exp": maintenant + 600, "aud": "appstoreconnect-v1"},
                       Path(os.environ["ASC_KEY_PATH"]).read_text(), algorithm="ES256", headers={"kid": os.environ["ASC_KEY_ID"]})
    requete = urllib.request.Request(API + chemin, method=methode, data=json.dumps(corps).encode() if corps else None,
                                     headers={"Authorization": f"Bearer {jeton}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(requete, timeout=60) as r:
            contenu = r.read()
    except urllib.error.HTTPError as e:
        try:
            detail = " ; ".join(x.get("detail") or x.get("title", "") for x in json.loads(e.read())["errors"])
        except (ValueError, KeyError):
            detail = ""
        raise SystemExit(f"Apple refuse {methode} {chemin.split('?')[0]} ({e.code}) : {detail}") from None
    return json.loads(contenu) if contenu else {}


def droits(profil):
    """Droits inscrits dans un profil : une liste plist au milieu d'une enveloppe signée."""
    debut = profil.index(b"<?xml")
    return plistlib.loads(profil[debut:profil.index(b"</plist>") + len(b"</plist>")])["Entitlements"]


def creer(dossier):
    os.umask(0o077)
    dossier.mkdir(parents=True, exist_ok=True)
    etat = {"certificats": [], "profils": []}

    def noter():
        (dossier / "etat.json").write_text(json.dumps(etat))

    identifiants = {}
    for nom in (APP, WIDGET):
        trouves = [b for b in appel("GET", f"/v1/bundleIds?filter[identifier]={nom}&limit=200")["data"] if b["attributes"]["identifier"] == nom]
        if not trouves:
            raise SystemExit(f"L'identifiant {nom} n'existe pas : le créer sur developer.apple.com (Identifiers).")
        identifiants[nom] = trouves[0]
    equipe = identifiants[APP]["attributes"]["seedId"]

    cle = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    demande = (x509.CertificateSigningRequestBuilder()
               .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "CessonApp CI")])).sign(cle, hashes.SHA256()))
    recu = appel("POST", "/v1/certificates", {"data": {"type": "certificates", "attributes": {
        "certificateType": "DISTRIBUTION", "csrContent": demande.public_bytes(serialization.Encoding.PEM).decode()}}})["data"]
    etat["certificats"].append(recu["id"])
    noter()
    certificat = x509.load_der_x509_certificate(base64.b64decode(recu["attributes"]["certificateContent"]))
    # Le trousseau de macOS ne lit que l'ancien chiffrement des fichiers .p12.
    chiffrement = (serialization.PrivateFormat.PKCS12.encryption_builder().kdf_rounds(50000)
                   .key_cert_algorithm(pkcs12.PBES.PBESv1SHA1And3KeyTripleDESCBC).hmac_hash(hashes.SHA1())
                   .build(os.environ["MOT_DE_PASSE_P12"].encode()))
    (dossier / "distribution.p12").write_bytes(pkcs12.serialize_key_and_certificates(b"CessonApp CI", cle, certificat, None, chiffrement))

    noms, erreurs = {}, []
    for nom, identifiant in identifiants.items():
        profil = appel("POST", "/v1/profiles", {"data": {
            "type": "profiles",
            "attributes": {"name": f"CI {nom} {int(time.time())}", "profileType": "IOS_APP_STORE"},
            "relationships": {"bundleId": {"data": {"type": "bundleIds", "id": identifiant["id"]}},
                              "certificates": {"data": [{"type": "certificates", "id": recu["id"]}]}}}})["data"]
        etat["profils"].append(profil["id"])
        noter()
        contenu = base64.b64decode(profil["attributes"]["profileContent"])
        (dossier / f"{profil['attributes']['uuid']}.mobileprovision").write_bytes(contenu)
        noms[nom] = profil["attributes"]["name"]
        accordes = droits(contenu)
        print(nom, ":", ", ".join(sorted(accordes)))
        if GROUPE not in accordes.get("com.apple.security.application-groups", []):
            erreurs.append(f"{nom} n'est pas relié au groupe {GROUPE} (Identifiers, App Groups, Configure).")
        if nom == APP and accordes.get("aps-environment") != "production":
            erreurs.append(f"{nom} n'a pas Push Notifications (Identifiers).")
    if erreurs:
        raise SystemExit("\n".join(erreurs))

    (dossier / "export.plist").write_bytes(plistlib.dumps({
        "method": "app-store-connect", "destination": "export", "signingStyle": "manual", "signingCertificate": "Apple Distribution",
        "teamID": equipe, "provisioningProfiles": noms, "manageAppVersionAndBuildNumber": False}))
    print("Certificat et profils prêts.")


def effacer(dossier):
    fichier = dossier / "etat.json"
    if not fichier.exists():
        return
    etat, rate = json.loads(fichier.read_text()), False
    for chemin, ids in (("/v1/profiles/", etat["profils"]), ("/v1/certificates/", etat["certificats"])):
        for i in ids:
            try:
                appel("DELETE", chemin + i)
            except SystemExit as e:
                rate = True
                print(f"::warning::{e}")
    print("Certificat et profils effacés." if not rate else "Il en reste chez Apple : voir ci-dessus.")


def attendre(numero):
    app = next(a["id"] for a in appel("GET", f"/v1/apps?filter[bundleId]={APP}&limit=200")["data"] if a["attributes"]["bundleId"] == APP)
    fin, etat = time.time() + int(os.environ.get("DELAI", "2400")), None
    while time.time() < fin:
        builds = appel("GET", f"/v1/builds?filter[app]={app}&filter[version]={numero}&limit=5")["data"]
        nouveau = builds[0]["attributes"]["processingState"] if builds else "pas encore visible"
        if nouveau != etat:
            etat = nouveau
            print(time.strftime("%H:%M:%S"), f"build {numero} :", etat, flush=True)
        if etat == "VALID":
            return
        if etat in ("FAILED", "INVALID"):
            raise SystemExit("Apple a refusé ce build : voir App Store Connect et le courriel d'Apple.")
        time.sleep(30)
    raise SystemExit("Toujours pas traité : regarder dans App Store Connect, onglet TestFlight.")


if __name__ == "__main__":
    action, valeur = sys.argv[1:]
    {"creer": lambda: creer(Path(valeur)), "effacer": lambda: effacer(Path(valeur)), "attendre": lambda: attendre(valeur)}[action]()
