#!/bin/bash
set -euo pipefail

project_dir="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
adb="$ANDROID_HOME/platform-tools/adb"
package="com.ultratv.tv.nativeapp.debug"
apk="$project_dir/android-native/app/build/outputs/apk/debug/app-debug.apk"

if [[ "${1:-}" == "--help" || "${1:-}" == "-h" ]]; then
  echo "Usage : ./mon-iptv-envoyer.sh [adresse-ip-du-fire-stick]"
  echo "Compile, installe et relance l'application sur un appareil ADB connecté."
  exit 0
fi
[[ $# -le 1 ]] || { echo "Indiquez au plus une adresse IP." >&2; exit 1; }
[[ -x "$adb" && -x "$JAVA_HOME/bin/java" ]] || { echo "ADB ou Java est introuvable." >&2; exit 1; }

if [[ $# -eq 1 ]]; then
  target="${1%:5555}:5555"
  "$adb" connect "$target"
else
  targets=()
  while IFS= read -r device; do targets+=("$device"); done < <("$adb" devices | awk 'NR>1 && $2=="device" {print $1}')
  if [[ ${#targets[@]} -ne 1 ]]; then
    echo "Connectez un seul appareil ADB ou indiquez l'adresse IP du Fire Stick." >&2
    "$adb" devices -l
    exit 1
  fi
  target="${targets[0]}"
fi

[[ "$("$adb" -s "$target" get-state 2>/dev/null)" == "device" ]] || { echo "Fire Stick indisponible. Acceptez la connexion ADB sur la télévision." >&2; exit 1; }
abi="$("$adb" -s "$target" shell getprop ro.product.cpu.abilist | tr -d '\r')"
[[ ",$abi," == *,armeabi-v7a,* ]] || { echo "Cet appareil ne déclare pas la compatibilité armeabi-v7a : $abi" >&2; exit 1; }

echo "Compilation de l'application…"
(cd "$project_dir/android-native" && ./gradlew :app:assembleDebug --no-daemon --max-workers=2)
echo "Installation sur $target…"
"$adb" -s "$target" install -r "$apk"
echo "Relancement de l'application…"
"$adb" -s "$target" shell am force-stop "$package"
"$adb" -s "$target" shell am start -n "$package/com.ultratv.tv.nativeapp.MainActivity"
echo "Terminé."
