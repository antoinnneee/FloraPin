#!/bin/bash
# À lancer en root depuis les sources de sauvegarde sur le VPS.
set -euo pipefail
umask 077
export PATH="/snap/bin:/usr/local/bin:/usr/bin:/bin"
[[ $EUID == 0 ]] || { echo "Exécuter avec sudo." >&2; exit 1; }
app=$(realpath "${1:?Indiquer le répertoire deploy du projet}")
[[ -f $app/docker-compose.yml && -s $app/.env ]] || exit 1
repo_dir="${FLORAPIN_BACKUP_REPO_DIR:-/data/googleDrive-florapin}"
[[ $repo_dir =~ ^/[a-zA-Z0-9_./-]+$ && $repo_dir != *..* ]] || {
    echo "Répertoire de dépôt invalide : $repo_dir" >&2
    exit 1
}
dir=/var/snap/docker/common/florapin-backup
cd "$(dirname "$0")"
exec 9>/run/florapin-backup.lock
flock -n 9 || exit 1
install -d -m 0700 "$dir" "$dir/src" "$dir/config" "$dir/cache" "$dir/bin" "$dir/state" "$dir/tmp"
for file in Dockerfile .dockerignore requirements.txt export.py backup.sh compose.yml run.sh; do
    install -m 0600 "$file" "$dir/src/$file"
done
chmod 0700 "$dir/src/run.sh"
printf '%s\n' "$app" > "$dir/app-dir"
printf '%s\n' "$repo_dir" > "$dir/repo-dir"
if [[ ${2:-} == --prebuilt ]]; then
    docker image inspect florapin-drive-backup:1 >/dev/null
else
    docker build -t florapin-drive-backup:1 "$dir/src"
fi
docker run --network none --read-only --cap-drop ALL --rm --entrypoint bash florapin-drive-backup:1 -ec \
    'restic version; rclone version; pg_dump --version; python3 -c "import boto3, psycopg2"'
# Extraire le binaire Restic figé par l'image pour écrire vers le montage FUSE de l'hôte.
cid=$(docker create florapin-drive-backup:1)
trap 'docker rm -f "$cid" >/dev/null 2>&1 || true' EXIT
docker cp "$cid:/usr/local/bin/restic" "$dir/bin/restic.new"
docker rm -f "$cid" >/dev/null
trap - EXIT
chmod 0700 "$dir/bin/restic.new"
mv -f "$dir/bin/restic.new" "$dir/bin/restic"
"$dir/bin/restic" version
api=$(docker compose -f "$app/docker-compose.yml" ps -q api)
[[ $api =~ ^[0-9a-f]{12,64}$ ]] || exit 1
FLORA_API_CONTAINER="$api" docker compose -p florapin-drive-backup --env-file "$app/.env" \
    -f "$dir/src/compose.yml" config --quiet
# Contrôle sans sauvegarde, sans connexion aux sources ni écriture sur Drive.
FLORA_API_CONTAINER="$api" docker compose -p florapin-drive-backup --env-file "$app/.env" \
    -f "$dir/src/compose.yml" run --rm --no-deps -T --entrypoint bash backup \
    -ec 'test -w /state && test -w /tmp && python3 -c "import boto3, psycopg2"'
if [[ -d $repo_dir ]]; then
    findmnt -T "$repo_dir" -o TARGET,SOURCE,FSTYPE || true
else
    echo "Avertissement : répertoire de dépôt absent ($repo_dir)." >&2
fi
systemd-analyze verify ./florapin-backup.service ./florapin-backup.timer
install -m 0644 florapin-backup.service florapin-backup.timer /etc/systemd/system/
systemctl daemon-reload
systemctl show florapin-backup.timer -p LoadState -p ActiveState -p UnitFileState
echo "Installation terminée. La commande ne démarre ni la sauvegarde ni le minuteur."
