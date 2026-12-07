#!/usr/bin/env bash
# Historique des collectes, relu dans la sauvegarde du NAS (installé en /usr/local/sbin/cesson-consulter).
#     sudo cesson-consulter                          # les sauvegardes disponibles
#     sudo cesson-consulter 2026-12-03 trains        # trains.json tel que publié la nuit du 3 décembre
#     sudo cesson-consulter 2026-12-03 2026-12-07    # fichiers publiés qui ont changé entre ces deux nuits
# Depuis le PC : ssh -t cesson-pi@cesson-pi.local sudo cesson-consulter 2026-12-03 trains > trains-0312.json
# Une sauvegarde par nuit (vers 3h15) pendant 13 mois, puis une par mois : pour une date sans sauvegarde, la
# plus récente qui la précède est prise (indiquée sur la sortie d'erreur).
set -euo pipefail

instantane() {  # identifiant de la dernière sauvegarde du jour $1 (ou d'avant)
    cesson-restic snapshots --json --tag nuit | python3 -c '
import json, sys
from datetime import datetime
jour = sys.argv[1]
s = sorted(json.load(sys.stdin), key=lambda x: x["time"])
avant = [x for x in s if datetime.fromisoformat(x["time"]).astimezone().date().isoformat() <= jour]
if not avant:
    sys.exit(f"Aucune sauvegarde au {jour} ou avant.")
x = avant[-1]
quand = datetime.fromisoformat(x["time"]).astimezone()
if quand.date().isoformat() != jour:
    print(f"(pas de sauvegarde le {jour} : celle du {quand:%Y-%m-%d %H:%M})", file=sys.stderr)
print(x["short_id"])' "$1"
}

date_valide() { [[ $1 =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]]; }

case $# in
    0) cesson-restic snapshots --compact --tag nuit ;;
    2) date_valide "$1" || { echo "Date attendue : AAAA-MM-JJ" >&2; exit 1; }
       A=$(instantane "$1")
       if date_valide "$2"; then
           B=$(instantane "$2")
           cesson-restic diff "$A" "$B" | grep -E '/srv/cesson/public/[^/]+\.json$' || echo "Aucun changement."
       else
           MODULE=${2%.json}
           cesson-restic dump "$A" "/srv/cesson/public/$MODULE.json"
       fi ;;
    *) sed -n '3,5p' "$0" | sed 's/^# *//' >&2; exit 1 ;;
esac
