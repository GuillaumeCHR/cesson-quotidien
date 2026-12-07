# Sauvegarde du Pi vers le NAS

Chaque nuit vers 3h15, le Pi envoie une sauvegarde **chiffrée** (restic, en SFTP) sur le NAS Synology du réseau local
(192.168.1.2). restic ne transmet que ce qui a changé : l'instantané quotidien des données
publiées garde l'historique des collectes pour presque rien.

| Sauvegardé | Pourquoi |
|---|---|
| `/srv/cesson/secrets` | clés d'API (ATMO, Météo-France, acceslibre, TMDB, Rennes) |
| `/var/lib/tailscale` | identité Tailscale : même adresse publique `cesson-pi.tail7e6f0d.ts.net`, figée dans l'app |
| `/srv/cesson/etat` | sujet ntfy privé, état des collecteurs |
| `/srv/cesson/public`, `/srv/cesson/archives` | données publiées : historique des collectes |
| `/srv/cesson/log` | journaux |

Le code, nginx et le cron ne sont pas sauvegardés : ils viennent de git (`installer.sh`).

- **Conservation** : chaque nuit pendant 13 mois, puis une par mois pendant 5 ans.
- **Contrôle** : alerte ntfy si une sauvegarde échoue ; le 1er du mois, relecture de 10 % des données.
- **Chiffrement** : phrase de passe tirée au hasard à la configuration, gardée sur le Pi (root seulement) et dans le
  gestionnaire de mots de passe. Le NAS ne voit que des données chiffrées. **Sans la phrase de passe, la sauvegarde
  est illisible** : si la carte SD meurt, c'est la copie du gestionnaire qui sert.
- **Limite connue** : le NAS n'a pas de copie hors de la maison (incendie, vol). À lever un jour avec Hyper Backup
  vers un stockage distant.

## 1. Préparer le NAS (une fois, dans DSM : http://192.168.1.2:5000)

1. **Panneau de configuration > Dossier partagé > Créer** : nom `sauvegardes-cesson-pi`. Pas besoin de chiffrer le
   dossier (restic chiffre déjà). La corbeille peut être désactivée.
2. **Panneau de configuration > Utilisateur et groupe > Avancé** : cocher « Activer le service d'accueil de
   l'utilisateur » (le dossier personnel reçoit la clé SSH du Pi). Appliquer.
3. **Utilisateur > Créer** :
   - nom `cesson-pi`, un mot de passe solide (servira une fois, pour déposer la clé) ;
   - groupe : `users` seulement (pas `administrators`) ;
   - permissions des dossiers partagés : **Lecture/Écriture** sur `sauvegardes-cesson-pi`, **Pas d'accès** partout
     ailleurs ;
   - quota (facultatif) : 20 Go sur ce volume ;
   - applications : **Autoriser SFTP** seulement, refuser les autres (DSM, File Station, SMB…).
4. **Panneau de configuration > Services de fichiers > FTP > SFTP** : cocher « Activer le service SFTP » (port 22).

## 2. Configurer le Pi (une fois)

Depuis le PC, après le déploiement (`envoyer.sh`), dans votre terminal :

    ssh -t cesson-pi@cesson-pi.local sudo bash cesson-backend/deploy/raspberry/configurer-sauvegarde.sh

Le script demande le mot de passe de l'utilisateur `cesson-pi` du NAS (pour déposer la clé), affiche la phrase de
passe du dépôt à enregistrer dans le gestionnaire de mots de passe, la fait recoller pour vérifier, puis lance la
première sauvegarde.

**Si la clé est refusée** (« Permission denied (publickey,password) ») : le dossier personnel de `cesson-pi` garde
les droits étendus (ACL) de DSM, trop ouverts pour SSH, qui ignore alors la clé. Avec un compte administrateur
(activer au besoin Panneau de configuration > Terminal & SNMP > SSH) :

    ssh VOTRE_ADMIN@192.168.1.2
    sudo chmod 755 /var/services/homes/cesson-pi
    sudo chmod 700 /var/services/homes/cesson-pi/.ssh
    sudo chmod 600 /var/services/homes/cesson-pi/.ssh/authorized_keys

puis relancer `configurer-sauvegarde.sh`. Vérifier aussi les points 2 et 3 ci-dessus.

## 3. Au quotidien

    sudo cesson-consulter                          # les sauvegardes disponibles
    sudo cesson-consulter 2026-12-03 trains        # trains.json tel que publié la nuit du 3 décembre
    sudo cesson-consulter 2026-12-03 2026-12-07    # fichiers publiés qui ont changé entre ces deux nuits
    sudo cesson-restic stats                       # place occupée sur le NAS
    sudo systemctl start cesson-sauvegarde         # sauvegarde immédiate
    sudo tail /srv/cesson/log/sauvegarde.log       # journal

Depuis le PC : `ssh -t cesson-pi@cesson-pi.local sudo cesson-consulter 2026-12-03 trains > trains-0312.json`.

## 4. Restaurer

**Essai** (sur le Pi en service, ne modifie rien) : à faire après la configuration, puis de temps en temps.

    ssh -t cesson-pi@cesson-pi.local sudo bash cesson-backend/deploy/raspberry/restaurer.sh --essai

**Carte SD morte** : flasher Raspberry Pi OS Lite 64 bits (nom d'hôte `cesson-pi`, utilisateur `cesson-pi`, votre
clé SSH), puis suivre l'en-tête de `restaurer.sh` : restauration, `envoyer.sh`, `configurer-sauvegarde.sh` (qui
reprend le dépôt existant avec sa phrase de passe). L'adresse publique et le sujet ntfy reviennent à l'identique.
