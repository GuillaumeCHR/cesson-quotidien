#!/usr/bin/env bash
# restic pointé sur le dépôt de sauvegarde du NAS (installé en /usr/local/sbin/cesson-restic).
#     sudo cesson-restic snapshots          # liste des sauvegardes
#     sudo cesson-restic stats              # place occupée
# Réglages écrits une fois par configurer-sauvegarde.sh dans /etc/cesson-sauvegarde (root seulement) :
# restic.env (NAS, UTILISATEUR, DOSSIER), cle (SSH), known_hosts, mot-de-passe (phrase de passe du dépôt).
set -euo pipefail
CONF=${CESSON_SAUVEGARDE_CONF:-/etc/cesson-sauvegarde}
[[ -r $CONF/restic.env ]] || { echo "Sauvegarde non configurée : lancer configurer-sauvegarde.sh" >&2; exit 2; }
# shellcheck source=/dev/null
source "$CONF/restic.env"
export RESTIC_REPOSITORY="sftp:$UTILISATEUR@$NAS:$DOSSIER/restic"
export RESTIC_PASSWORD_FILE="$CONF/mot-de-passe"
export RESTIC_CACHE_DIR=/var/cache/restic
exec restic -o sftp.command="ssh -i $CONF/cle -o IdentitiesOnly=yes -o BatchMode=yes -o UserKnownHostsFile=$CONF/known_hosts -o ServerAliveInterval=60 $UTILISATEUR@$NAS -s sftp" "$@"
