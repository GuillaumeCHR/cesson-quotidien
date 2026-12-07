#!/usr/bin/env bash
# Restauration du Pi depuis la sauvegarde du NAS. Deux usages :
#
# Essai (sur le Pi en service, ne modifie rien) : restaure la dernière sauvegarde dans un dossier et la compare
# aux fichiers en place.
#     sudo bash restaurer.sh --essai
#
# Reconstruction (carte SD neuve, Raspberry Pi OS Lite 64 bits, nom d'hôte cesson-pi) : remet les clés d'API,
# l'état, l'historique et l'identité Tailscale (même adresse publique), AVANT l'installation :
#     1. depuis le PC : scp backend/deploy/raspberry/restaurer.sh cesson-pi@cesson-pi.local:
#     2. ssh -t cesson-pi@cesson-pi.local sudo bash restaurer.sh
#        (demande le mot de passe de l'utilisateur du NAS et la phrase de passe du dépôt)
#     3. depuis le PC : backend/deploy/raspberry/envoyer.sh cesson-pi@cesson-pi.local
#     4. ssh -t cesson-pi@cesson-pi.local sudo bash cesson-backend/deploy/raspberry/configurer-sauvegarde.sh
#        (nouvelle clé SSH ; le dépôt existant est repris avec sa phrase de passe)
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "À lancer avec sudo." >&2; exit 1; }
CHEMINS=(/srv/cesson/secrets /srv/cesson/etat /srv/cesson/public /srv/cesson/archives /var/lib/tailscale)
INCLURE=(); for c in "${CHEMINS[@]}"; do INCLURE+=(--include "$c"); done

if [[ ${1:-} == --essai ]]; then
    CIBLE=$(mktemp -d /var/tmp/cesson-essai-restauration.XXXX)
    trap 'rm -rf "$CIBLE"' EXIT
    cesson-restic restore latest --target "$CIBLE" "${INCLURE[@]}"
    echo
    echo "Comparaison avec les fichiers en place (les données publiées et l'état bougent après la sauvegarde : c'est normal) :"
    for c in "${CHEMINS[@]}"; do
        [[ -e $c ]] || continue
        n=$(find "$CIBLE$c" -type f 2>/dev/null | wc -l)
        d=$(diff -rq "$c" "$CIBLE$c" 2>/dev/null | wc -l || true)
        printf '  %-24s %4d fichiers restaurés, %d différences\n' "$c" "$n" "$d"
    done
    # Les clés d'API et l'identité Tailscale ne bougent pas : elles doivent revenir à l'identique.
    diff -rq /srv/cesson/secrets "$CIBLE/srv/cesson/secrets" && echo "Clés d'API : identiques."
    [[ -d /var/lib/tailscale ]] && cmp -s /var/lib/tailscale/tailscaled.state "$CIBLE/var/lib/tailscale/tailscaled.state" \
        && echo "Identité Tailscale : identique."
    exit 0
fi

command -v restic &>/dev/null || { apt-get update -q && apt-get install -y -q restic; }
NAS=192.168.1.2; UTILISATEUR=cesson-pi; DOSSIER=/sauvegardes-cesson-pi
read -rp "Adresse du NAS [$NAS] : " r; NAS=${r:-$NAS}
read -rp "Utilisateur du NAS [$UTILISATEUR] : " r; UTILISATEUR=${r:-$UTILISATEUR}
read -rp "Dossier partagé [$DOSSIER] : " r; DOSSIER=${r:-$DOSSIER}
read -rsp "Phrase de passe du dépôt (gestionnaire de mots de passe) : " RESTIC_PASSWORD; echo
export RESTIC_PASSWORD RESTIC_REPOSITORY="sftp:$UTILISATEUR@$NAS:$DOSSIER/restic"
# Pas encore de clé SSH sur ce Pi : ssh demande le mot de passe de l'utilisateur du NAS.
SFTP=(-o sftp.command="ssh -o PubkeyAuthentication=no -o StrictHostKeyChecking=accept-new $UTILISATEUR@$NAS -s sftp")

TEMP=/var/tmp/cesson-restauration
rm -rf "$TEMP"
restic "${SFTP[@]}" snapshots --compact --tag nuit | tail -n 4
restic "${SFTP[@]}" restore latest --target "$TEMP" "${INCLURE[@]}"

echo "== Mise en place"
id cesson &>/dev/null || useradd --system --create-home --home-dir /srv/cesson --shell /usr/sbin/nologin cesson
chmod 755 /srv/cesson
install -d -o root -g cesson -m 750 /srv/cesson/secrets
cp -a "$TEMP/srv/cesson/secrets/." /srv/cesson/secrets/
chown -R root:cesson /srv/cesson/secrets; chmod 640 /srv/cesson/secrets/*
for d in etat public archives; do
    [[ -d $TEMP/srv/cesson/$d ]] || continue
    install -d -o cesson -g cesson -m 750 "/srv/cesson/$d"
    cp -a "$TEMP/srv/cesson/$d/." "/srv/cesson/$d/"
    chown -R cesson:cesson "/srv/cesson/$d"
done
chmod 755 /srv/cesson/public
if [[ -d $TEMP/var/lib/tailscale ]]; then
    systemctl stop tailscaled 2>/dev/null || true
    install -d -m 700 /var/lib/tailscale
    cp -a "$TEMP/var/lib/tailscale/." /var/lib/tailscale/
    systemctl start tailscaled 2>/dev/null || true   # sinon, l'installeur installe Tailscale et reprend cet état
fi
rm -rf "$TEMP"
cat <<FIN

Restauré : clés d'API, état (sujet ntfy compris), données publiées, archives, identité Tailscale.
Suite, depuis le PC :
  backend/deploy/raspberry/envoyer.sh cesson-pi@cesson-pi.local
  ssh -t cesson-pi@cesson-pi.local sudo bash cesson-backend/deploy/raspberry/configurer-sauvegarde.sh
FIN
