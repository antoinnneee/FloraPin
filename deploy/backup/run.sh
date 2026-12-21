#!/bin/bash
set -euo pipefail
umask 077
cd /var/snap/docker/common/florapin-backup
export PATH="/snap/bin:/usr/local/bin:/usr/bin:/bin"
export GOMAXPROCS=2
exec 9>/run/florapin-backup.lock
flock -n 9 || { echo "Une opération de sauvegarde est déjà en cours." >&2; exit 1; }
restic="$PWD/bin/restic"
export RESTIC_PASSWORD_FILE="$PWD/config/password"
export RESTIC_CACHE_DIR="$PWD/cache"
export TMPDIR="$PWD/tmp"
mkdir -m 0700 -p tmp state

require_restic() {
    [[ -s config/password ]] || { echo "Configurer le mot de passe Restic avec : $0 password" >&2; exit 1; }
    [[ -x $restic ]] || { echo "Binaire Restic absent. Relancer install.sh." >&2; exit 1; }
}

verify_mount() {
    [[ -s repo-dir ]] || { echo "Répertoire de sauvegarde non configuré (repo-dir manquant)." >&2; exit 1; }
    repo_dir=$(cat repo-dir)
    [[ $repo_dir =~ ^/[a-zA-Z0-9_./-]+$ && $repo_dir != *..* && -d $repo_dir ]] || {
        echo "Répertoire de sauvegarde introuvable ou invalide : $repo_dir" >&2
        exit 1
    }
    repo_dir=$(realpath -e "$repo_dir")
    # Empêcher toute écriture sur le disque local si le montage Google Drive est tombé.
    mount_target=$(findmnt -T "$repo_dir" -n -o TARGET)
    mount_fstype=$(findmnt -T "$repo_dir" -n -o FSTYPE)
    if [[ $mount_fstype != fuse.rclone || -z $mount_target || $mount_target == / || $mount_target == /data ]]; then
        echo "Montage Google Drive absent sur $repo_dir (fstype=${mount_fstype:-inconnu}, target=${mount_target:-inconnu})." >&2
        exit 1
    fi
    repo_mode=$(stat -c '%a' "$repo_dir")
    if (( (8#$repo_mode & 077) != 0 )); then
        echo "Permissions trop larges sur $repo_dir (mode $repo_mode) : accès groupe/autres interdit." >&2
        exit 1
    fi
    export RESTIC_REPOSITORY="$repo_dir"
}

case "${1:-}" in
    configure)
        echo "Ce service utilise directement le montage Google Drive de l'hôte (voir repo-dir)."
        echo "Aucun rclone.conf séparé n'est nécessaire : vérifier rclone-gdrive-florapin.service et lancer '$0 about'."
        exit 0 ;;
    password)
        [[ -t 0 && ! -e config/password ]] || exit 1
        read -rsp "Mot de passe Restic conservé hors du serveur : " first
        echo
        read -rsp "Confirmer : " second
        echo
        [[ ${#first} -ge 24 && $first == "$second" ]] || { echo "Saisie invalide" >&2; exit 1; }
        set -C
        printf '%s\n' "$first" > config/password
        exit 0 ;;
    about)
        verify_mount
        findmnt -T "$repo_dir" -o TARGET,SOURCE,FSTYPE
        df -h "$repo_dir"
        if [[ -d /data/.rclone-cache-florapin ]]; then
            echo "Cache local rclone FloraPin (fichiers récents ou en attente d'envoi) :"
            du -sh /data/.rclone-cache-florapin 2>/dev/null || true
        elif [[ -d /data/.rclone-cache ]]; then
            echo "Cache local rclone (fichiers récents ou en attente d'envoi) :"
            du -sh /data/.rclone-cache 2>/dev/null || true
        fi
        ;;
    init)
        require_restic
        verify_mount
        exec "$restic" init ;;
    snapshots)
        require_restic
        verify_mount
        exec "$restic" snapshots --tag florapin ;;
    check)
        require_restic
        verify_mount
        exec "$restic" check --read-data ;;
    dump)
        [[ ${2:-} =~ ^[0-9a-f]{8,64}$ ]] || exit 2
        require_restic
        verify_mount
        exec "$restic" dump "$2" /florapin.zip ;;
    backup)
        require_restic
        verify_mount
        app=$(cat app-dir)
        FLORA_API_CONTAINER=$(docker compose -f "$app/docker-compose.yml" ps -q api)
        [[ $FLORA_API_CONTAINER =~ ^[0-9a-f]{12,64}$ ]] || { echo "API indisponible" >&2; exit 1; }
        export FLORA_API_CONTAINER
        rm -f state/incomplete
        "$restic" backup --host florapin --tag florapin --stdin-filename florapin.zip \
            --stdin-from-command -- docker compose -p florapin-drive-backup \
            --env-file "$app/.env" -f src/compose.yml \
            run --rm --no-deps -T --entrypoint python3 backup /opt/backup/export.py
        # Vérifie la cohérence structurelle du dépôt monté (via le cache VFS rclone).
        # Pour une relecture complète des blocs distants, lancer la commande manuelle `check`.
        "$restic" check
        if [[ -s state/incomplete ]]; then
            count=$(tr -cd '0-9' < state/incomplete)
            rm -f state/incomplete
            echo "Sauvegarde conservée mais ${count:-?} référence(s) manquante(s) dans MinIO." >&2
            exit 3
        fi
        ;;
    *) echo "Usage : $0 configure|password|about|init|backup|snapshots|check|dump ID" >&2; exit 2 ;;
esac
