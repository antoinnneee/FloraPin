#!/usr/bin/env bash
# Sortie machine : versionName versionCode. Aucun accès au VPS.
set -euo pipefail
repo=antoinnneee/FloraPin
track=${1:-alpha}
case "$track" in
    alpha|beta|production) ;;
    *) echo "Piste Play non prise en charge : $track" >&2; exit 1 ;;
esac
cli=gh
if ! command -v gh >/dev/null; then
    cli=gh.exe # WSL avec GitHub CLI installé sous Windows
    command -v "$cli" >/dev/null || { echo "GitHub CLI (gh) est requis." >&2; exit 1; }
fi

# Seules les exécutions réussies du workflow officiel sont éligibles.
# Un job réussi peut aussi être un brouillon, d'où le statut dans le titre.
runs=$("$cli" api --paginate \
    "repos/$repo/actions/workflows/play-store.yml/runs?event=workflow_dispatch&status=success&per_page=100" \
    --jq '.workflow_runs[] | [.id, .display_title] | @tsv' | tr -d '\r')
tag=
while IFS=$'\t' read -r id title; do
    if [[ $title == "Play $track completed "* ]]; then
        tag=${title##* }
        break
    fi
    # Avant l'introduction de run-name, seule cette publication historique
    # a été vérifiée sur Play Console (Alpha, 11/12/2026).
    if [[ $track == alpha && $id == 48496188756 && $title == "Publish Play Store" ]]; then
        tag=v1.26.0
        break
    fi
done <<< "$runs"
if [[ ! $tag =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "Aucune publication Play vérifiable pour $track." >&2
    exit 1
fi

gradle=$("$cli" api -H 'Accept: application/vnd.github.raw+json' \
    "repos/$repo/contents/app/build.gradle.kts?ref=$tag" | tr -d '\r')
version=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"([^"]+)".*/\1/p' <<< "$gradle")
code=$(sed -nE 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*([0-9]+)[[:space:]]*(\/\/.*)?$/\1/p' <<< "$gradle")
if [[ v$version != "$tag" || ! $code =~ ^[1-9][0-9]{0,9}$ ]]; then
    echo "Version incohérente pour $tag." >&2
    exit 1
fi
printf '%s %s\n' "$version" "$code"
