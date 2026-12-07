#!/usr/bin/env bash
# Configuration unique de la sauvegarde vers le NAS (restic en SFTP). Interactif : à lancer dans votre terminal,
# après avoir préparé le NAS (voir SAUVEGARDE.md) et déployé le backend (envoyer.sh) :
#     ssh -t cesson-pi@cesson-pi.local sudo bash cesson-backend/deploy/raspberry/configurer-sauvegarde.sh
#
# 1. crée la clé SSH du Pi et la dépose sur le NAS (le mot de passe de l'utilisateur du NAS est demandé une fois) ;
# 2. crée le dépôt restic chiffré, avec une phrase de passe tirée au hasard que vous gardez dans votre
#    gestionnaire de mots de passe (sans elle, la sauvegarde est illisible), ou reprend un dépôt existant ;
# 3. lance une première sauvegarde.
# Relançable sans risque : ce qui est déjà fait est gardé.
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "À lancer avec sudo." >&2; exit 1; }
command -v cesson-restic &>/dev/null || { echo "Déployer d'abord le backend (envoyer.sh) : cesson-restic manque." >&2; exit 1; }

CONF=/etc/cesson-sauvegarde
install -d -m 700 "$CONF"
ETAPE=""
etape() { ETAPE=$*; printf '\n== %s\n' "$*"; }
trap 'echo "Arrêt pendant « $ETAPE » (ligne $LINENO) : rien n'"'"'est perdu, corrigez puis relancez." >&2' ERR

etape "NAS"
# Valeurs par défaut fixes (jamais une réponse précédente, qui peut être fausse) ; réponse nettoyée des caractères
# de contrôle (un Ctrl+Z tapé par erreur), puis vérifiée : ni mot de passe collé au mauvais endroit, ni faute.
demander() {  # libellé, défaut, motif attendu
    local r
    while true; do
        read -rp "$1 [$2] : " r
        r=$(tr -cd '[:graph:]' <<< "$r"); r=${r:-$2}
        [[ $r =~ $3 ]] && { printf '%s' "$r"; return; }
        echo "Valeur inattendue : appuyez simplement sur Entrée pour garder [$2]." >&2
    done
}
NAS=$(demander "Adresse du NAS" 192.168.1.2 '^[A-Za-z0-9.-]+$')
UTILISATEUR=$(demander "Utilisateur du NAS" cesson-pi '^[A-Za-z0-9._-]+$')
DOSSIER=$(demander "Dossier partagé" /sauvegardes-cesson-pi '^/[A-Za-z0-9._/-]+$')
if [[ ${UTILISATEUR,,} == admin || ${UTILISATEUR,,} == root ]]; then
    echo "Refusé : la clé du Pi (exposé sur Internet par Tailscale Funnel) ne doit pas ouvrir un compte administrateur" >&2
    echo "du NAS. Créez l'utilisateur dédié cesson-pi (SFTP seulement), voir SAUVEGARDE.md." >&2
    exit 1
fi
printf 'NAS=%q\nUTILISATEUR=%q\nDOSSIER=%q\n' "$NAS" "$UTILISATEUR" "$DOSSIER" > "$CONF/restic.env"
chmod 600 "$CONF/restic.env"

etape "Clé SSH du Pi"
[[ -s $CONF/cle ]] || ssh-keygen -q -t ed25519 -N '' -C "cesson-pi-sauvegarde" -f "$CONF/cle"
if ! grep -q "$NAS" "$CONF/known_hosts" 2>/dev/null; then
    ssh-keyscan -t ed25519 "$NAS" 2>/dev/null > "$CONF/known_hosts"
    echo "Empreinte du NAS (comparez si vous la connaissez) :"
    ssh-keygen -lf "$CONF/known_hosts"
fi
SSH_CLE=(-i "$CONF/cle" -o IdentitiesOnly=yes -o UserKnownHostsFile="$CONF/known_hosts")
cle_acceptee() { sftp "${SSH_CLE[@]}" -o BatchMode=yes -b - "$UTILISATEUR@$NAS" <<< "ls $DOSSIER" &>/dev/null; }

if cle_acceptee; then
    echo "Le NAS accepte déjà la clé du Pi."
else
    echo "Dépôt de la clé sur le NAS : tapez le mot de passe de l'utilisateur $UTILISATEUR du NAS."
    # Le dossier personnel de l'utilisateur apparaît en /home dans le SFTP de Synology.
    sftp -o UserKnownHostsFile="$CONF/known_hosts" -o PubkeyAuthentication=no "$UTILISATEUR@$NAS" <<FIN || true
-mkdir /home/.ssh
put $CONF/cle.pub /home/.ssh/authorized_keys
chmod 700 /home/.ssh
chmod 600 /home/.ssh/authorized_keys
FIN
    cle_acceptee || {
        cat >&2 <<FIN
Le NAS refuse encore la clé (voir SAUVEGARDE.md, « Si la clé est refusée »). Le plus souvent, les droits du
dossier personnel sont trop ouverts ; avec un compte administrateur du NAS :
    ssh VOTRE_ADMIN@$NAS
    sudo chmod 755 /var/services/homes/$UTILISATEUR
    sudo chmod 700 /var/services/homes/$UTILISATEUR/.ssh
    sudo chmod 600 /var/services/homes/$UTILISATEUR/.ssh/authorized_keys
Vérifiez aussi dans DSM : service d'accueil de l'utilisateur activé ; $UTILISATEUR a le droit SFTP et
lecture/écriture sur ${DOSSIER#/}. Puis relancez ce script.
FIN
        exit 1
    }
    echo "Clé acceptée."
fi

etape "Dépôt chiffré"
# restic cat config échoue si le dépôt n'existe pas encore (ou si la phrase de passe est fausse).
if [[ -s $CONF/mot-de-passe ]] && cesson-restic cat config &>/dev/null; then
    echo "Dépôt déjà en place, phrase de passe connue."
elif sftp "${SSH_CLE[@]}" -o BatchMode=yes -b - "$UTILISATEUR@$NAS" <<< "ls $DOSSIER/restic/config" &>/dev/null; then
    echo "Un dépôt existe déjà sur le NAS (Pi réinstallé ?) : collez sa phrase de passe."
    read -rsp "Phrase de passe : " PHRASE; echo
    printf '%s' "$PHRASE" > "$CONF/mot-de-passe"; chmod 600 "$CONF/mot-de-passe"
    cesson-restic cat config &>/dev/null || { rm -f "$CONF/mot-de-passe"; echo "Phrase de passe refusée." >&2; exit 1; }
    echo "Dépôt repris."
else
    PHRASE=$(head -c 30 /dev/urandom | base64 | tr '+/' '-_')
    cat <<FIN

Phrase de passe du dépôt (affichée une seule fois) :

    $PHRASE

Enregistrez-la MAINTENANT dans votre gestionnaire de mots de passe (« Cesson'App : sauvegarde du Pi »).
Si la carte SD du Pi meurt, c'est la seule façon de relire la sauvegarde.
FIN
    while true; do
        read -rsp "Pour vérifier, collez-la depuis votre gestionnaire : " COLLEE; echo
        [[ $COLLEE == "$PHRASE" ]] && break
        echo "Différente : réessayez (Ctrl+C pour abandonner, rien n'est encore créé)."
    done
    printf '%s' "$PHRASE" > "$CONF/mot-de-passe"; chmod 600 "$CONF/mot-de-passe"
    cesson-restic init
fi

etape "Première sauvegarde (quelques minutes)"
systemctl enable --now cesson-sauvegarde.timer
systemctl start cesson-sauvegarde.service && tail -n 5 /srv/cesson/log/sauvegarde.log
cesson-restic snapshots --compact
cat <<FIN

Terminé. Sauvegarde chaque nuit vers 3h15, alerte ntfy en cas d'échec.
- Consulter l'historique : sudo cesson-consulter
- Restaurer : voir SAUVEGARDE.md
FIN
