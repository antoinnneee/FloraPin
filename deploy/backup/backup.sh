#!/bin/bash
set -euo pipefail
umask 077
export GOMAXPROCS=2
incomplete_file="${INCOMPLETE_FILE:-/tmp/incomplete}"
case "${1:-}" in
    init) exec restic init ;;
    about)
        if [[ ${RESTIC_REPOSITORY:-} == rclone:* ]]; then
            exec rclone about florapin:
        fi
        exec df -h "${RESTIC_REPOSITORY:-.}"
        ;;
    snapshots) exec restic snapshots --tag florapin ;;
    check) exec restic check --read-data ;;
    dump)
        [[ ${2:-} =~ ^[0-9a-f]{8,64}$ ]] || exit 2
        exec restic dump "$2" /florapin.zip ;;
    backup)
        rm -f "$incomplete_file"
        restic backup --host florapin --tag florapin --stdin-filename florapin.zip \
            --stdin-from-command -- python3 /opt/backup/export.py
        restic check
        if [[ -s $incomplete_file ]]; then
            echo "Sauvegarde conservée mais $(tr -cd '0-9' < "$incomplete_file") référence(s) manquante(s) dans MinIO." >&2
            exit 3
        fi
        ;;
    *) echo "Commande inconnue" >&2; exit 2 ;;
esac
