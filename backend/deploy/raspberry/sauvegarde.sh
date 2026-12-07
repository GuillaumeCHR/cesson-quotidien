#!/usr/bin/env bash
# Sauvegarde nocturne du Pi vers le NAS (installée en /usr/local/sbin/cesson-sauvegarde, lancée par
# cesson-sauvegarde.timer). restic chiffre tout avant l'envoi et ne transmet que ce qui a changé : l'instantané
# quotidien des données publiées garde ainsi l'historique des collectes pour presque rien.
#
# Contenu : clés d'API (secrets), état de travail (dont le sujet ntfy), données publiées, archives, journaux, et
# l'identité Tailscale (pour retrouver la même adresse publique, figée dans l'app).
# Conservation : chaque nuit pendant 13 mois, puis une par mois pendant 5 ans.
# Échec : alerte ntfy. Le premier du mois, relecture d'un dixième des données pour vérifier le dépôt.
set -uo pipefail

[[ -r /etc/cesson-sauvegarde/restic.env ]] || { echo "Sauvegarde non configurée (configurer-sauvegarde.sh) : rien à faire."; exit 0; }

SUJET=$(cat /srv/cesson/etat/ntfy-sujet 2>/dev/null || true)
alerte() {
    [[ -n $SUJET ]] && curl -fsS -m 20 -H "Title: Cesson'App : sauvegarde du Pi" -H "Priority: high" \
        -d "$1" "https://ntfy.sh/$SUJET" >/dev/null || true
}
echec() {
    echo "ÉCHEC : $1"
    alerte "Sauvegarde vers le NAS échouée ($1). Journal : /srv/cesson/log/sauvegarde.log"
    exit 1
}

echo "== $(date '+%F %T')"
CHEMINS=(/srv/cesson/secrets /srv/cesson/etat /srv/cesson/public /srv/cesson/archives /srv/cesson/log)
[[ -d /var/lib/tailscale ]] && CHEMINS+=(/var/lib/tailscale)

cesson-restic backup --tag nuit --one-file-system --exclude-caches "${CHEMINS[@]}" || echec "copie"

ELAGUER=(); [[ $(date +%u) == 7 ]] && ELAGUER=(--prune)   # libérer la place une fois par semaine
cesson-restic forget --tag nuit --keep-daily 400 --keep-monthly 60 "${ELAGUER[@]}" || echec "rotation"

if [[ $(date +%d) == 01 ]]; then
    cesson-restic check --read-data-subset=10% || echec "vérification du dépôt"
fi
echo "Sauvegarde réussie."
