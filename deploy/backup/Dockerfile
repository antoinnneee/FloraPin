FROM restic/restic:0.18.1@sha256:39d9072fb5651c80d75c7a811612eb60b4c06b32ffe87c2e9f3c7222e1797e76 AS restic
FROM rclone/rclone@sha256:62dae32d3bf7a5d665b6bdb184ae8a154f94a4ef3481de0172d9f25768166134 AS rclone
FROM python:3.13-slim-trixie@sha256:168d3a5d10f2152f8e8d77b6843ac82c22a846cfefeef7afdf9aa630404e82a7 AS tools
COPY requirements.txt /packages/
COPY . /tmp/ctx/
RUN if cp /tmp/ctx/wheels/*.whl /packages/ 2>/dev/null; then export PIP_NO_INDEX=1; fi \
    && rm -rf /tmp/ctx \
    && pip install --no-cache-dir --require-hashes --only-binary=:all: \
        --find-links=/packages -r /packages/requirements.txt

FROM postgres:16-trixie@sha256:ce81150802644ddfac1db4da9e63be6f2a3818aa6ee98a7a28838aeea65dc37a
COPY --from=tools /usr/local /usr/local
COPY --from=restic /usr/bin/restic /usr/local/bin/restic
COPY --from=rclone /usr/local/bin/rclone /usr/local/bin/rclone
RUN ldconfig && python3 -c 'import boto3, psycopg2, zipfile' && restic version && rclone version && pg_dump --version
WORKDIR /opt/backup
COPY export.py backup.sh ./
ENV RESTIC_PASSWORD_FILE=/config/password RCLONE_CONFIG=/config/rclone.conf \
    RESTIC_REPOSITORY=rclone:florapin:FloraPin/Backups RESTIC_CACHE_DIR=/cache
ENTRYPOINT ["/bin/bash", "/opt/backup/backup.sh"]
