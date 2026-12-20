"""Recette isolée de bout en bout (rclone local et dépôt répertoire) avec deux bases distinctes."""
import json
import os
import secrets
import subprocess
import zipfile
from pathlib import Path

import psycopg2
from export import storage


def run(*args, env=None, check=True, **kwargs):
    return subprocess.run(["bash", "backup.sh", *args], env=env, check=check, **kwargs)


def snapshots(env):
    return json.loads(subprocess.check_output(["restic", "snapshots", "--json"], env=env))


def verify_mode(cursor, s3, payload, keys, repo_dir, env, suffix, incomplete_file):
    run("init", env=env)
    run("about", env=env)
    run("backup", env=env)
    run("check", env=env)
    first, = snapshots(env)
    secret_markers = (payload, b"database.dump", b"manifest.json", b"flowers/petale.enc", b"avatars/avatar.webp")
    repo_files = [f for f in Path(repo_dir).rglob("*") if f.is_file()]
    assert repo_files
    for repo_file in repo_files:
        raw = repo_file.read_bytes()
        assert not any(marker in raw for marker in secret_markers), f"Donnée en clair dans {repo_file}"
    assert subprocess.run(["restic", "snapshots"], env={**env,
        "RESTIC_PASSWORD_FILE": "/tmp/rclone.conf"}, capture_output=True).returncode != 0
    archive_path = Path(f"/tmp/archive-{suffix}.zip")
    with archive_path.open("wb") as out:
        run("dump", first["id"], env=env, stdout=out)
    db_name = f"restored_{suffix}"
    bucket_name = f"restored-{suffix}"
    cursor.execute(f"CREATE DATABASE {db_name}")
    s3.create_bucket(Bucket=bucket_name)
    with zipfile.ZipFile(archive_path) as archive:
        assert archive.testzip() is None
        manifest = json.loads(archive.read("manifest.json"))
        assert manifest["objects"] == 4 and not manifest["missing_references"]
        subprocess.run(["pg_restore", "-d", db_name, "--exit-on-error"],
                       input=archive.read("database.dump"), check=True)
        for name in archive.namelist():
            if name.startswith("minio/"):
                s3.put_object(Bucket=bucket_name, Key=name[6:], Body=archive.read(name))
    with psycopg2.connect(dbname=db_name) as restored:
        with restored.cursor() as cur:
            cur.execute("""SELECT avatar_key, f.image_key, f.thumbnail_key, p.image_key
                           FROM users, flowers f JOIN flower_photos p ON f.id = p.flower_id""")
            assert list(cur.fetchone()) == keys
    for key in keys:
        assert s3.get_object(Bucket=bucket_name, Key=key)["Body"].read() == payload + key.encode()
    cursor.execute("UPDATE users SET avatar_key = 'absent'")
    assert run("backup", env=env, check=False).returncode == 3
    assert Path(incomplete_file).read_text() == "1"
    assert len(snapshots(env)) == 2
    cursor.execute("UPDATE users SET avatar_key = 'avatars/avatar.webp'")


assert os.environ["RESTIC_REPOSITORY"] == "rclone:florapin:/tmp/repo"
os.umask(0o077)
Path("/tmp/password").write_text(secrets.token_hex(32))
Path("/tmp/rclone.conf").write_text("[florapin]\ntype = local\n")
db = psycopg2.connect("", connect_timeout=10)
db.autocommit = True
cursor = db.cursor()
cursor.execute("""
    CREATE TABLE users(avatar_key text);
    CREATE TABLE flowers(id integer primary key, image_key text, thumbnail_key text, deleted_at timestamp);
    CREATE TABLE flower_photos(flower_id integer, image_key text, thumbnail_key text);
    INSERT INTO users VALUES ('avatars/avatar.webp');
    INSERT INTO flowers VALUES (1, 'flowers/petale.enc', 'flowers/thumb.enc', NULL);
    INSERT INTO flower_photos VALUES (1, 'flowers/secondaire.enc', NULL);
""")
s3 = storage()
s3.create_bucket(Bucket="fixture")
payload = b"FloraPin-test-confidentiel-3429"
keys = ["avatars/avatar.webp", "flowers/petale.enc", "flowers/thumb.enc", "flowers/secondaire.enc"]
for key in keys:
    s3.put_object(Bucket="fixture", Key=key, Body=payload + key.encode())

# Mode 1 : rclone local (compatibilité).
rclone_env = os.environ.copy()
verify_mode(cursor, s3, payload, keys, "/tmp/repo", rclone_env, "rclone", "/tmp/incomplete")

# Mode 2 : répertoire local + INCOMPLETE_FILE personnalisé (équivalent montage hôte /data/googleDrive/florapin).
state_dir = Path("/tmp/state")
state_dir.mkdir(mode=0o700, exist_ok=True)
local_repo = Path("/tmp/local-repo")
local_repo.mkdir(mode=0o700, exist_ok=True)
local_incomplete = str(state_dir / "incomplete")
local_env = {**os.environ, "RESTIC_REPOSITORY": str(local_repo), "INCOMPLETE_FILE": local_incomplete}
verify_mode(cursor, s3, payload, keys, local_repo, local_env, "local", local_incomplete)

# Un flux interrompu ne crée aucun nouvel instantané dans les deux modes.
cursor.execute("DROP TABLE flower_photos")
assert run("backup", env=rclone_env, check=False).returncode != 0
assert len(snapshots(rclone_env)) == 2
assert run("backup", env=local_env, check=False).returncode != 0
assert len(snapshots(local_env)) == 2
print("OK : chiffrement (contenu et métadonnées), restauration PostgreSQL/MinIO, alerte et refus du flux interrompu (rclone + dépôt local).")
