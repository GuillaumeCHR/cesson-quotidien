# Compatibilité avec les anciens Android

Cesson'App déclare **minSdk 26** : le Play Store la propose à tous les téléphones **Android 8.0 et plus récents**.
Chaque version doit donc marcher sur Android 8.0, pas seulement sur le téléphone de développement.

La 1.0.4 l'a appris à ses dépens : la carte Éphéméride appelait `Duration.toMinutesPart()`, qui n'existe qu'à partir
d'Android 12 (API 31). L'app plantait dès l'accueil sur Android 10 et 11 (corrigé en 1.0.5).

## Les garde-fous

1. **Dans le build** (`android/build.gradle.kts`, tous les modules) : un appel plus récent que minSdk (`NewApi`,
   `InlinedApi`, `WrongConstant`) est une erreur **fatale**. `assembleRelease` et `bundleRelease` échouent ;
   `lintDebug` aussi. Les modules
   partagés avec l'iPhone ne sont analysés que par `lintAndroidMain`, lancé par le contrôle ci-dessous.
2. **Avant chaque version** : `tools/version/verifier-version.sh`. Il vérifie :
   - que le versionCode augmente et que **minSdk n'a pas changé** depuis la dernière version taguée ;
   - l'analyse de compatibilité et les tests unitaires ;
   - la déclaration réelle de l'APK signé (version, minSdk, targetSdk, certificat de la clé d'envoi) : une
     bibliothèque qui relèverait minSdk serait repérée ici ;
   - un essai sur l'émulateur **Android 8.0** (`Cesson_API26`) : guide passé, onglets parcourus, guide suivi
     jusqu'au bout, sans plantage.

Créer l'émulateur, une fois :

```sh
sdkmanager "system-images;android-26;google_apis;x86_64"
avdmanager create avd -n Cesson_API26 -k "system-images;android-26;google_apis;x86_64" -d pixel_5
```

## En écrivant du code

- Une fonction récente (Java, Android) : soit une alternative ancienne (`toMinutes() % 60` au lieu de
  `toMinutesPart()`), soit un test `Build.VERSION.SDK_INT >= …` avec un repli raisonnable.
- Fonctions de version récente (notifications, permissions, photos) : toujours prévoir le chemin des anciennes
  versions, comme `PhotoSignalement.kt` ou `Position.kt`.
- **Relever minSdk ou abandonner des versions d'Android est une décision du mainteneur**, à lui demander d'abord
  (par exemple, une bibliothèque qui l'exigerait) : ce n'est jamais fait en passant.
