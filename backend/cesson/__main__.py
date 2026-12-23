"""Point d'entrée : python -m cesson <commande>.

  collecter <module>… [--sortie public] [--etat etat]   lance un ou plusieurs collecteurs
  schemas [--dossier schemas]                           régénère les JSON Schema
  sante [--etat etat]                                   affiche le tableau de santé
  annonce-trains "texte" --jusqu-au AAAA-MM-JJ [--etat etat]   message de la carte des trains (--effacer pour l'ôter)
  reveils servir [--registre dossier] [--port 8081]     inscription des iPhone aux réveils (voir cesson/reveils)
  reveils envoyer [--public public] [--registre dossier]   réveille les iPhone si une alerte est possible
"""

from __future__ import annotations

import argparse
import fcntl
import json
import logging
import sys
from datetime import datetime, timezone
from pathlib import Path

from .collecteurs import COLLECTEURS
from .commun.collecteur import nouveau_client
from .commun.modele import Etat, FichierModule, Manifest
from .commun.publication import Publieur, ecrire_atomique
from .commun.sante import Sante


def collecter(args: argparse.Namespace) -> int:
    inconnus = [m for m in args.modules if m not in COLLECTEURS]
    if inconnus:
        print(f"module(s) inconnu(s) : {', '.join(inconnus)} ; disponibles : {', '.join(COLLECTEURS)}",
              file=sys.stderr)
        return 2
    sortie, etat = Path(args.sortie), Path(args.etat)
    etat.mkdir(parents=True, exist_ok=True)
    # Verrou global : le manifest est mis à jour par lecture-modification-écriture.
    with open(etat / ".verrou", "w") as verrou:
        fcntl.flock(verrou, fcntl.LOCK_EX)
        publieur, sante = Publieur(sortie), Sante(etat)
        code = 0
        with nouveau_client() as client:
            for m in args.modules:
                r = COLLECTEURS[m]().executer(publieur, sante, client)
                print(f"{m}: {r.etat}" + (f" ({r.erreur})" if r.erreur else ""))
                if r.etat != Etat.OK:
                    code = 1
        return code


def schemas(args: argparse.Namespace) -> int:
    dossier = Path(args.dossier)
    ecrire_atomique(dossier / "manifest.schema.json",
                    json.dumps(Manifest.model_json_schema(), indent=2, ensure_ascii=False) + "\n")
    for nom, c in COLLECTEURS.items():
        schema = FichierModule[c.modele_donnees].model_json_schema()
        ecrire_atomique(dossier / f"{nom}.schema.json", json.dumps(schema, indent=2, ensure_ascii=False) + "\n")
    print(f"{len(COLLECTEURS) + 1} schéma(s) écrits dans {dossier}")
    return 0


def sante(args: argparse.Namespace) -> int:
    maintenant = datetime.now(timezone.utc)
    etats = Sante(Path(args.etat)).lire()
    if not etats:
        print("aucune collecte enregistrée")
        return 0
    code = 0
    for e in etats.values():
        retard = e.en_retard(maintenant)
        reussite = e.derniere_reussite.isoformat(timespec="minutes") if e.derniere_reussite else "jamais"
        print(f"{e.module:<14} {e.etat:<7} réussite {reussite:<26} "
              f"attendu toutes les {e.fraicheur_attendue_s // 60} min"
              + ("  EN RETARD" if retard else "") + (f"  [{e.derniere_erreur}]" if e.derniere_erreur else ""))
        if retard or e.etat != Etat.OK:
            code = 1
    return code


def annonce_trains(args: argparse.Namespace) -> int:
    """Message de la carte des trains, prioritaire sur l'annonce automatique d'une nouvelle grille ; publié à la
    collecte suivante (2 à 5 min)."""
    from datetime import date
    from .collecteurs.trains import FICHIER_ANNONCE
    chemin = Path(args.etat) / FICHIER_ANNONCE
    if args.effacer:
        chemin.unlink(missing_ok=True)
        print("annonce effacée")
        return 0
    if not args.texte or not args.jusqu_au:
        print("texte et --jusqu-au requis (ou --effacer)", file=sys.stderr)
        return 2
    date.fromisoformat(args.jusqu_au)
    ecrire_atomique(chemin, json.dumps({"texte": args.texte, "jusqu_au": args.jusqu_au}, ensure_ascii=False) + "\n")
    print(f"annonce publiée jusqu'au {args.jusqu_au} inclus")
    return 0


def reveils_servir(args: argparse.Namespace) -> int:
    from .reveils.registre import Registre
    from .reveils.serveur import creer_serveur
    creer_serveur(Registre(Path(args.registre)), args.port).serve_forever()
    return 0


def reveils_envoyer(args: argparse.Namespace) -> int:
    import httpx
    from .commun.collecteur import ErreurSource
    from .commun.secrets import lire_secrets
    from .reveils import apns, faits
    from .reveils.registre import Registre
    logging.getLogger("httpx").setLevel(logging.WARNING)  # il écrit chaque adresse appelée, jeton compris
    dossier, maintenant = Path(args.registre), datetime.now(timezone.utc)
    registre, fichier = Registre(dossier), dossier / "memoire.json"
    registre.oublier_les_anciens(maintenant.astimezone(faits.PARIS).date())
    try:
        memoire = faits.Memoire.model_validate_json(fichier.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        memoire = faits.Memoire()
    actuels = faits.faits(Path(args.public), maintenant)
    jetons = registre.lire()
    if not jetons or not faits.faut_reveiller(actuels, memoire, maintenant):
        return 0
    try:
        secrets = lire_secrets("APNs", "CESSON_APNS", "apns.env", ("equipe", "cle_id", "fichier"))
        autorisation = apns.signer(secrets, int(maintenant.timestamp()))
        with httpx.Client(http2=True, timeout=20) as client:
            acceptes, morts = apns.reveiller(client, jetons.items(), autorisation, int(maintenant.timestamp()))
    except ErreurSource as e:
        print(f"réveils: {e}", file=sys.stderr)
        return 1
    registre.retirer(*morts)
    # Apple injoignable pour tous : on garde les faits comme nouveaux, le passage suivant réessaiera.
    if acceptes or morts:
        memoire = faits.Memoire(faits=sorted(actuels), dernier_envoi=maintenant)
        ecrire_atomique(fichier, memoire.model_dump_json() + "\n")
    print(f"réveils: {acceptes} envoyé(s), {len(morts)} oublié(s)")
    return 0 if acceptes or morts else 1


def main(argv: list[str] | None = None) -> int:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    p = argparse.ArgumentParser(prog="cesson")
    sp = p.add_subparsers(dest="commande", required=True)
    c = sp.add_parser("collecter")
    c.add_argument("modules", nargs="+")
    c.add_argument("--sortie", default="public")
    c.add_argument("--etat", default="etat")
    c.set_defaults(f=collecter)
    s = sp.add_parser("schemas")
    s.add_argument("--dossier", default="schemas")
    s.set_defaults(f=schemas)
    h = sp.add_parser("sante")
    h.add_argument("--etat", default="etat")
    h.set_defaults(f=sante)
    a = sp.add_parser("annonce-trains")
    a.add_argument("texte", nargs="?")
    a.add_argument("--jusqu-au", dest="jusqu_au")
    a.add_argument("--effacer", action="store_true")
    a.add_argument("--etat", default="etat")
    a.set_defaults(f=annonce_trains)
    r = sp.add_parser("reveils").add_subparsers(dest="action", required=True)
    rs = r.add_parser("servir")
    rs.add_argument("--port", type=int, default=8081)
    rs.set_defaults(f=reveils_servir)
    re_ = r.add_parser("envoyer")
    re_.add_argument("--public", default="public")
    re_.set_defaults(f=reveils_envoyer)
    for commande in (rs, re_):
        commande.add_argument("--registre", default="reveils")
    args = p.parse_args(argv)
    return args.f(args)


if __name__ == "__main__":
    sys.exit(main())
