#!/usr/bin/env bash
# Contrôle avant chaque version Android de Cesson'App : compatibilité avec les anciens Android et déclaration envoyée
# au Play Store. À lancer depuis n'importe où, une fois versionCode et versionName changés :
#
#   tools/version/verifier-version.sh            # contrôles + essai sur l'émulateur Android 8.0 s'il existe
#   tools/version/verifier-version.sh --sans-emulateur
#
# Échoue (code 1) au premier problème. Voir docs/COMPATIBILITE.md.
set -euo pipefail

RACINE="$(cd "$(dirname "$0")/../.." && pwd)"
ANDROID="$RACINE/android"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
AVD="Cesson_API26"
PAQUET="com.yogistudio.cesson"
# Empreinte SHA-256 du certificat de la clé d'envoi (identique depuis la 0.6.1).
CERTIFICAT="75a126929c82bc095eec05cd20fd8290c631a8488f81b19b1ceb14a83251d6b7"
EMULATEUR=1
[ "${1:-}" = "--sans-emulateur" ] && EMULATEUR=0

ok()    { printf '  \033[32m✓\033[0m %s\n' "$*"; }
echec() { printf '  \033[31m✗ %s\033[0m\n' "$*"; exit 1; }
etape() { printf '\n\033[1m%s\033[0m\n' "$*"; }

valeur_toml() { sed -nE "s/^$1 = \"([0-9]+)\".*/\1/p" "$ANDROID/gradle/libs.versions.toml"; }
MIN_SDK="$(valeur_toml minSdk)"
TARGET_SDK="$(valeur_toml targetSdk)"
VERSION_CODE="$(sed -nE 's/^ *versionCode = ([0-9]+).*/\1/p' "$ANDROID/app/build.gradle.kts")"
VERSION_NAME="$(sed -nE 's/^ *versionName = "([^"]+)".*/\1/p' "$ANDROID/app/build.gradle.kts")"

etape "1. Déclaration (libs.versions.toml, app/build.gradle.kts)"
echo "  Version $VERSION_NAME ($VERSION_CODE), minSdk $MIN_SDK, targetSdk $TARGET_SDK"
DERNIER_TAG="$(git -C "$RACINE" tag --list 'v[0-9]*' --sort=-v:refname | grep -v "^v$VERSION_NAME\$" | head -1)"
if [ -n "$DERNIER_TAG" ]; then
    MIN_AVANT="$(git -C "$RACINE" show "$DERNIER_TAG:android/gradle/libs.versions.toml" | sed -nE 's/^minSdk = "([0-9]+)".*/\1/p')"
    CODE_AVANT="$(git -C "$RACINE" show "$DERNIER_TAG:android/app/build.gradle.kts" | sed -nE 's/^ *versionCode = ([0-9]+).*/\1/p')"
    [ "$VERSION_CODE" -gt "$CODE_AVANT" ] || echec "versionCode $VERSION_CODE pas plus grand que celui de $DERNIER_TAG ($CODE_AVANT)"
    ok "versionCode $VERSION_CODE > $CODE_AVANT ($DERNIER_TAG)"
    # Relever minSdk retire l'app (et ses mises à jour) à des téléphones : c'est une décision du mainteneur.
    [ "$MIN_SDK" = "$MIN_AVANT" ] || echec "minSdk passe de $MIN_AVANT à $MIN_SDK depuis $DERNIER_TAG : à décider avec le mainteneur, pas à la volée"
    ok "minSdk inchangé depuis $DERNIER_TAG ($MIN_SDK)"
fi

etape "2. Compatibilité du code (analyse NewApi, tous les modules) et tests"
cd "$ANDROID"
# lintAndroidMain et testAndroidHostTest : les modules partagés avec l'iPhone, que lintDebug et testDebugUnitTest ignorent.
./gradlew -q lintDebug lintAndroidMain >/dev/null 2>&1 || { ./gradlew --continue lintDebug lintAndroidMain 2>&1 | grep -E "Error:|NewApi" | head -20; echec "analyse lint en erreur (appel trop récent pour minSdk $MIN_SDK ?)"; }
ok "aucun appel plus récent qu'Android minSdk $MIN_SDK (NewApi, InlinedApi, WrongConstant)"
./gradlew -q testDebugUnitTest testAndroidHostTest >/dev/null 2>&1 || echec "tests unitaires en échec (./gradlew testDebugUnitTest testAndroidHostTest)"
ok "tests unitaires"

etape "3. Version signée (APK et AAB)"
./gradlew -q :app:assembleRelease :app:bundleRelease >/dev/null 2>&1 || echec "compilation de la version signée"
APK="$ANDROID/app/build/outputs/apk/release/app-release.apk"
AAB="$ANDROID/app/build/outputs/bundle/release/app-release.aab"
BADGE="$("$BT/aapt2" dump badging "$APK" 2>/dev/null)"
grep -q "versionCode='$VERSION_CODE' versionName='$VERSION_NAME'" <<<"$BADGE" || echec "APK : version différente de app/build.gradle.kts"
grep -q "^minSdkVersion:'$MIN_SDK'" <<<"$BADGE" || echec "APK : minSdk déclaré $(grep -o "^minSdkVersion:'[0-9]*'" <<<"$BADGE") au lieu de $MIN_SDK (une bibliothèque l'a relevé ?)"
grep -q "^targetSdkVersion:'$TARGET_SDK'" <<<"$BADGE" || echec "APK : targetSdk différent de $TARGET_SDK"
ok "APK : $VERSION_NAME ($VERSION_CODE), minSdk $MIN_SDK (Android $( case $MIN_SDK in 26) echo 8.0;; 27) echo 8.1;; 28) echo 9;; 29) echo 10;; *) echo "API $MIN_SDK";; esac ) et plus), targetSdk $TARGET_SDK"
"$BT/apksigner" verify --print-certs "$APK" 2>/dev/null | grep -q "SHA-256 digest: $CERTIFICAT" || echec "APK : certificat différent de la clé d'envoi"
ok "APK signé par la clé d'envoi"
# Le manifeste de l'AAB (format protobuf) contient les mêmes niveaux : on vérifie qu'il vient de cette compilation.
[ "$AAB" -nt "$ANDROID/app/build.gradle.kts" ] || echec "AAB plus ancien que app/build.gradle.kts"
ok "AAB construit avec la même configuration : $AAB"

etape "4. Essai sur l'Android le plus ancien accepté (émulateur $AVD)"
if [ "$EMULATEUR" = 0 ] || ! "$SDK/emulator/emulator" -list-avds | grep -qx "$AVD"; then
    echo "  (sauté : émulateur absent ou --sans-emulateur ; voir docs/COMPATIBILITE.md pour le créer)"
    exit 0
fi
SERIE="$(adb devices | awk '/^emulator-/{print $1; exit}')"
DEMARRE=0
if [ -z "$SERIE" ]; then
    "$SDK/emulator/emulator" -avd "$AVD" -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect >/dev/null 2>&1 &
    DEMARRE=1
    for _ in $(seq 1 90); do
        SERIE="$(adb devices | awk '/^emulator-/{print $1; exit}')"
        [ -n "$SERIE" ] && [ "$(adb -s "$SERIE" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
        sleep 4
    done
fi
E=(adb -s "$SERIE")
arreter() { [ "$DEMARRE" = 1 ] && "${E[@]}" emu kill >/dev/null 2>&1 || true; }
trap arreter EXIT
SDK_EMU="$("${E[@]}" shell getprop ro.build.version.sdk | tr -d '\r')"
[ "$SDK_EMU" = "$MIN_SDK" ] || echo "  attention : l'émulateur est en API $SDK_EMU, minSdk est $MIN_SDK"

# Touche le premier élément dont le texte ou la description vaut $1.
toucher() {
    "${E[@]}" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    local xy
    xy="$("${E[@]}" shell cat /sdcard/ui.xml | python3 -c '
import re, sys
cible = sys.argv[1]
for n in re.finditer(r"<node [^>]*>", sys.stdin.read()):
    a = dict(re.findall(r"([\w-]+)=\"([^\"]*)\"", n.group(0)))
    if cible in (a.get("text"), a.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", a["bounds"]))
        print((x1 + x2) // 2, (y1 + y2) // 2); break' "$1")"
    [ -n "$xy" ] || return 1
    "${E[@]}" shell input tap $xy
}
vivante() {
    sleep 6
    "${E[@]}" shell pidof "$PAQUET" >/dev/null || {
        "${E[@]}" logcat -d -b crash | grep -E "Exception|Error|at com\.yogi" | head -8
        echec "plantage sur Android API $SDK_EMU : $1"
    }
}
lancer() {
    "${E[@]}" shell pm clear "$PAQUET" >/dev/null
    "${E[@]}" logcat -b crash -c >/dev/null 2>&1 || true
    "${E[@]}" shell monkey -p "$PAQUET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    sleep 8
}
"${E[@]}" uninstall "$PAQUET" >/dev/null 2>&1 || true
"${E[@]}" install "$APK" >/dev/null || echec "installation impossible sur API $SDK_EMU"
ok "installée sur Android API $SDK_EMU"

lancer; vivante "démarrage"
toucher "Passer" || echec "bouton « Passer » introuvable"; vivante "guide passé"
ok "guide passé, accueil affiché"
for onglet in "Se déplacer" "Sortir" "Écoles" "Environnement / Santé" "Environnement" "Pratique" "Aujourd'hui"; do
    if toucher "$onglet"; then
        sleep 2
        for _ in 1 2 3 4 5 6; do "${E[@]}" shell input swipe 540 1800 540 600 250; sleep 0.5; done
        vivante "onglet $onglet"
    fi
done
ok "onglets parcourus"

# Localisation autorisée : avant Android 11, un LocationListener incomplet faisait planter l'app (corrigé en 1.0.8).
"${E[@]}" shell pm grant "$PAQUET" android.permission.ACCESS_FINE_LOCATION
"${E[@]}" shell pm grant "$PAQUET" android.permission.ACCESS_COARSE_LOCATION
"${E[@]}" shell am force-stop "$PAQUET"
"${E[@]}" shell monkey -p "$PAQUET" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 8
for _ in 1 2 3 4 5 6 7 8; do
    "${E[@]}" shell input swipe 540 1800 540 600 250
    "${E[@]}" emu geo fix -1.6036 48.1213 >/dev/null 2>&1 || true
    sleep 1
done
vivante "recherche de la position"
ok "position reçue sans plantage"

lancer
for _ in $(seq 1 12); do toucher "Suivant" || break; sleep 1; done
toucher "C'est parti" || echec "bouton « C'est parti » introuvable"; vivante "guide terminé"
ok "guide suivi jusqu'au bout, accueil affiché"

printf '\n\033[32mVersion %s (%s) prête à envoyer.\033[0m\n' "$VERSION_NAME" "$VERSION_CODE"
