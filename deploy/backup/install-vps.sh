#!/bin/bash
# Installation indépendante de l'application. Aucun compose up ni accès à Drive.
set -euo pipefail
set +x
umask 077
archive=
if [[ -n ${1:-} ]]; then
    archive=$(realpath -e "$1")
    [[ -s $archive ]] || exit 2
fi
cd "$(dirname "$0")"
source <(tr -d '\r' < ../.deployEnv) 2>/dev/null
[[ $REMOTE_DIR =~ ^/[a-zA-Z0-9_./-]+$ && -n $REMOTE_PASSWORD ]] || exit 2
export SSHPASS="$REMOTE_PASSWORD"
server="$REMOTE_USER@$REMOTE_HOST"
ssh_opts=(-o StrictHostKeyChecking=yes -o ConnectTimeout=20)
if [[ -n ${FLORAPIN_BACKUP_IP:-} ]]; then
    # Seul le trajet change. Vérifier la clé enregistrée pour le nom habituel.
    [[ $FLORAPIN_BACKUP_IP =~ ^[0-9]+(\.[0-9]+){3}$ && $REMOTE_HOST =~ ^[a-zA-Z0-9.-]+$ ]] || exit 2
    server="$REMOTE_USER@$FLORAPIN_BACKUP_IP"
    ssh_opts+=(-o "HostKeyAlias=$REMOTE_HOST")
fi
remote() {
    sshpass -e ssh "${ssh_opts[@]}" "$server" "$@"
}
stage=$(remote 'umask 077; mktemp -d /tmp/florapin-backup.XXXXXXXX')
[[ $stage =~ ^/tmp/florapin-backup\.[a-zA-Z0-9]+$ ]] || exit 2
trap 'remote "rm -rf -- $stage" || true' EXIT
files=(Dockerfile .dockerignore requirements.txt export.py backup.sh compose.yml run.sh
       install.sh florapin-backup.service florapin-backup.timer)
send() {
    sshpass -e rsync -a --chmod=F600 -e "ssh ${ssh_opts[*]}" "$@"
}
send "${files[@]}" "$server:$stage/"
mode=
if [[ -n $archive ]]; then
    checksum=$(sha256sum < "$archive" | cut -d' ' -f1)
    send "$archive" "$server:$stage/backup.tar.gz"
    remote "cd '$stage' && echo '$checksum  backup.tar.gz' | sha256sum -c -"
    printf '%s\n' "$REMOTE_PASSWORD" | remote "cd '$stage' && sudo -k -S -p '' bash -e -o pipefail -c 'export PATH=/snap/bin:\$PATH; gzip -dc backup.tar.gz | docker load'"
    mode=--prebuilt
fi
printf '%s\n' "$REMOTE_PASSWORD" | remote \
    "cd '$stage' && sudo -k -S -p '' bash ./install.sh '$REMOTE_DIR/deploy' $mode"
