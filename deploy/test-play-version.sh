#!/usr/bin/env bash
# Tests locaux sans GitHub, sans identifiants et sans accès au VPS.
set -euo pipefail
cd "$(dirname "$0")"

gh() {
    case "$*" in
        *play-store.yml/runs*) printf '%s\n' "$RUNS" ;;
        *build.gradle.kts?ref=*) printf '%s\n' "$GRADLE" ;;
        *) return 1 ;;
    esac
}
export -f gh
export RUNS GRADLE
RUNS=$'6\tPlay alpha draft v1.30.0\n5\tPlay internal completed v1.29.0\n4\tPlay beta completed v1.28.0\n3\tPlay alpha completed v1.27.0\r\n2\tPlay alpha completed v1.26.0'
GRADLE=$'   versionName = "1.27.0"\r\n   versionCode = 46\r'
[[ $(bash ./play-version.sh alpha) == '1.27.0 46' ]]
if bash ./play-version.sh production 2>/dev/null; then exit 1; fi
if bash ./play-version.sh internal 2>/dev/null; then exit 1; fi
if bash ./play-version.sh beta 2>/dev/null; then exit 1; fi
GRADLE=$'versionName = "1.28.0"\nversionCode = 47'
[[ $(bash ./play-version.sh beta) == '1.28.0 47' ]]
RUNS=$'48496188756\tPublish Play Store'
GRADLE=$'versionName = "1.26.0"\nversionCode = 44'
[[ $(bash ./play-version.sh) == '1.26.0 44' ]]
GRADLE='versionName = "1.26.0"'
if bash ./play-version.sh 2>/dev/null; then exit 1; fi
echo 'Sélection Play OK'
