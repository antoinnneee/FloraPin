"""Une seule archive en flux vers Restic. Aucun fichier de données sur le VPS."""
import json
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

import boto3
import psycopg2
from botocore.config import Config


def storage():
    return boto3.client(
        "s3", endpoint_url=os.environ["S3_ENDPOINT"],
        region_name="us-east-1",
        config=Config(signature_version="s3v4", s3={"addressing_style": "path"}),
    )


def entry(archive, name):
    # Date fixe et contenu non recompressé pour permettre la déduplication Restic.
    return archive.open(zipfile.ZipInfo(name), "w", force_zip64=True)


def dump(archive):
    connection = psycopg2.connect("")
    try:
        connection.set_session(isolation_level="REPEATABLE READ", readonly=True)
        with connection.cursor() as cursor:
            cursor.execute("SELECT pg_export_snapshot()")
            snapshot = cursor.fetchone()[0]
            cursor.execute("""
                SELECT image_key FROM flowers WHERE deleted_at IS NULL
                UNION SELECT thumbnail_key FROM flowers WHERE deleted_at IS NULL
                UNION SELECT p.image_key FROM flower_photos p
                    JOIN flowers f ON f.id = p.flower_id WHERE f.deleted_at IS NULL
                UNION SELECT p.thumbnail_key FROM flower_photos p
                    JOIN flowers f ON f.id = p.flower_id WHERE f.deleted_at IS NULL
                UNION SELECT avatar_key FROM users
            """)
            expected = {key for key, in cursor if key}
        command = ["pg_dump", "--format=custom", "--compress=0", "--no-owner",
                   "--no-privileges", "--snapshot", snapshot]
        with entry(archive, "database.dump") as destination:
            with subprocess.Popen(command, stdout=subprocess.PIPE) as pg:
                shutil.copyfileobj(pg.stdout, destination, 1024 * 1024)
                if pg.wait():
                    raise RuntimeError("Échec du dump PostgreSQL")
        return expected
    finally:
        connection.close()


def export():
    bucket = os.environ["S3_BUCKET"]
    client = storage()
    count = size = 0
    with zipfile.ZipFile(sys.stdout.buffer, "w", allowZip64=True) as archive:
        expected = dump(archive)
        pages = client.get_paginator("list_objects_v2").paginate(Bucket=bucket)
        for page in pages:
            for obj in page.get("Contents", []):
                key = obj["Key"]
                if "\\" in key or any(part in ("", ".", "..") for part in key.split("/")):
                    raise ValueError("Nom d'objet incompatible avec la restauration")
                # Une modification entre la liste et la lecture fait échouer le flux.
                data = client.get_object(Bucket=bucket, Key=key, IfMatch=obj["ETag"])
                with data["Body"] as source, entry(archive, "minio/" + key) as destination:
                    shutil.copyfileobj(source, destination, 1024 * 1024)
                if archive.getinfo("minio/" + key).file_size != obj["Size"]:
                    raise ValueError("Objet incomplet")
                expected.discard(key)
                count += 1
                size += obj["Size"]
        manifest = {"format": 1, "objects": count, "bytes": size,
                    "missing_references": sorted(expected)}
        with entry(archive, "manifest.json") as destination:
            destination.write(json.dumps(manifest).encode())
    if expected:
        # Conserver le dump même si un envoi mobile est resté incomplet.
        incomplete_path = Path(os.environ.get("INCOMPLETE_FILE", "/tmp/incomplete"))
        incomplete_path.write_text(str(len(expected)))


if __name__ == "__main__":
    try:
        export()
    except Exception as error:
        # Les messages des SDK peuvent contenir des identifiants et des chemins.
        print("Échec de l'export", type(error).__name__, file=sys.stderr)
        sys.exit(1)
