# Sauvegarde chiffrée de FloraPin dans Google Drive

Ce service est indépendant de l’API. Il ne lance pas `deploy.sh`. L’installation seule ne démarre ni minuteur ni transfert. Le code tourne dans une image Linux amd64 isolée, sur le VPS Docker Snap de FloraPin.

## Périmètre

- Une tâche quotidienne est prévue à 03 h 30, heure de Paris, avec un décalage aléatoire de dix minutes au maximum. Une exécution manquée est rattrapée au prochain démarrage si le minuteur est activé.
- [L’export](export.py) lit les références actives et utilise le [même instantané PostgreSQL](https://www.postgresql.org/docs/16/app-pgdump.html) pour `pg_dump`. Il exporte ensuite les objets courants du bucket MinIO, y compris les miniatures et avatars. Les deux systèmes ne forment pas une transaction unique. Un remplacement pendant la lecture peut interrompre la passe.
- Un ZIP64 est envoyé en flux à [Restic](https://restic.readthedocs.io/en/stable/040_backup.html) (sans fichier en clair sur le disque). Restic déduplique et chiffre **tout** côté serveur (données, noms de fichiers, structure des snapshots et métadonnées, AES-256-CTR + Poly1305-AES, dérivation scrypt) avant d’écrire dans le montage Google Drive privé `/data/googleDrive-florapin` (dossier distant `gdrive:meow-server/florapin`, service utilisateur `rclone-gdrive-florapin.service`). La tâche relit le bucket complet à chaque passage. Surveiller le disque du VPS (`/` et `/data`, ainsi que `/data/.rclone-cache-florapin`) et le quota Drive partagé avec les autres usages du compte.
- **Isolation de `florapin` vis-à-vis des autres comptes Linux.** Le montage partagé `/data/googleDrive` (`rclone-gdrive.service`, utilisé notamment pour `valou`) exclut explicitement `/florapin` via `--filter "- /florapin/**" --filter "- /florapin"`. Le dossier `gdrive:meow-server/florapin` est monté séparément sur `/data/googleDrive-florapin` en `0700 meow-server:meow-server` avec `--allow-other --default-permissions --umask 077` (l’option `--allow-root` n’est plus supportée en amont par rclone/bazil-fuse) et son propre cache `/data/.rclone-cache-florapin` (`0700`). Le noyau autorise uniquement `meow-server` et `root` et refuse les autres comptes (`valou`, `leo`, `paco`, `camera-tapo`).
- **Contrainte Docker Snap constatée sur le VPS.** Le démon Docker Snap isole son espace de montage : un bind mount de `/data/googleDrive-florapin` dans un conteneur voit un `tmpfs` vide au lieu du montage `fuse.rclone`. Le script `run.sh` exécute donc le binaire Restic figé (extrait de l’image `florapin-drive-backup:1` dans `bin/restic`) directement sur l’hôte, tout en laissant `export.py` isolé dans le conteneur (qui n’a accès ni à la clé Restic ni au dépôt chiffré).
- **Garde-fou de montage et de permissions.** Avant toute commande Restic, `run.sh` vérifie avec `findmnt` et `stat` que la cible enregistrée dans `repo-dir` réside bien sur un montage `fuse.rclone` (et non sur `/` ou `/data`) **et** n’accorde aucun droit groupe/autres (`mode & 077 == 0`). Si Google Drive est démonté ou mal permissionné, la sauvegarde échoue explicitement (code 1) au lieu de remplir le disque local ou d’écrire dans un dossier partagé.
- **Cache asynchrone.** `rclone-gdrive-florapin.service` monte `gdrive:meow-server/florapin` avec `--vfs-cache-mode writes --vfs-write-back 5s --vfs-cache-max-size 1G`. Seuls des blocs déjà chiffrés passent dans `/data/.rclone-cache-florapin`, mais l’envoi vers Drive se termine quelques secondes après la fermeture des fichiers : ne pas couper `rclone-gdrive-florapin.service` immédiatement après une passe, et vérifier l’apparition effective des fichiers sur Google Drive.
- Les secrets d’exploitation, la configuration du serveur, les anciens fichiers supprimés de MinIO, les données jamais synchronisées des téléphones et les clés personnelles de récupération des utilisateurs ne font pas partie de cette sauvegarde. Conserver séparément les secrets nécessaires au redémarrage du service.
- Un export interrompu échoue sans créer de nouvel instantané. Quand une fiche référence un objet absent dès le départ, l’archive est conservée et la tâche échoue avec le code 3. Examiner alors `missing_references` dans le manifeste restauré. Ne jamais communiquer publiquement ces identifiants.

## Installer sans modifier les conteneurs en service

Sur le réseau local, définir `FLORAPIN_BACKUP_IP` avec l’adresse IPv4 du serveur avant de lancer `install-vps.sh`. SSH et rsync vérifient toujours la clé du nom de domaine habituel du VPS. Aucune modification du DNS ou du fichier privé de déploiement n’est nécessaire.

L’installation teste le démarrage du conteneur dans sa configuration réelle sans lancer d’export. Sur le VPS Docker Snap, `no-new-privileges` provoque un refus de démarrage. La tâche conserve une racine en lecture seule et retire toutes les capacités Linux. Le dépôt cible par défaut est `/data/googleDrive-florapin` (surchargeable avec `FLORAPIN_BACKUP_REPO_DIR`).

Depuis la racine du dépôt, sous Linux ou WSL avec les prérequis SSH du [guide de déploiement](../README.md), utiliser `bash deploy/backup/install-vps.sh`. Le serveur doit déjà être connu de SSH. Le script construit l’image sur le VPS. Pour une installation sans téléchargements depuis le VPS, fournir une archive de l’image construite et contrôlée au préalable sur le poste.

```bash
docker build -t florapin-drive-backup:1 deploy/backup
set -o pipefail
docker save florapin-drive-backup:1 | gzip > /tmp/florapin-drive-backup.tar.gz
bash deploy/backup/install-vps.sh /tmp/florapin-drive-backup.tar.gz
```

Le transfert vérifie le SHA-256. Les fichiers installés résident dans `/var/snap/docker/common/florapin-backup`, hors du dépôt et des synchronisations de l’application. Le service extrait `bin/restic` (`0700`) depuis l’image figée. Le conteneur `export.py` utilise le réseau existant de l’API et lit les variables PostgreSQL et MinIO via Compose ; il ne monte ni `config/`, ni `cache/`, ni les volumes source, ni le socket Docker (seulement `state/` pour le compteur de références manquantes). Le mot de passe Restic reste dans `config/password`, accessible à root uniquement (`0600`).

Pour construire l’image sans accès Internet depuis Docker, télécharger d’abord
les roues Python dans un dossier `wheels/` du contexte de construction avec
`python -m pip download --only-binary=:all: --platform manylinux2014_x86_64 --python-version 3.13 --implementation cp --abi cp313 --require-hashes -r requirements.txt -d wheels`.
Les images de base référencées par leur empreinte doivent déjà être présentes.

## Configurer le mot de passe et vérifier le premier envoi

Avant un envoi réel, confirmer les conditions de l’abonnement pour ces données, la confidentialité du dossier, la durée de conservation et l’information des utilisateurs. La politique de confidentialité existante et les déclarations Play doivent être revues pour cet usage. Ne pas promettre que les copies Drive restent en France.

1. Sur le serveur (dans une session SSH privée — ne jamais recopier un mot de passe dans un chat), vérifier que le montage `/data/googleDrive-florapin` est actif et que `rclone-gdrive-florapin.service` tourne. Définir `B=/var/snap/docker/common/florapin-backup/src/run.sh`, puis contrôler `sudo "$B" about` (affiche le type `fuse.rclone`, l’espace Drive et la taille de `/data/.rclone-cache-florapin`). Aucun `rclone.conf` séparé n’est nécessaire.
2. Générer dans un gestionnaire de mots de passe une valeur aléatoire unique d’au moins 32 caractères. En conserver une copie indépendante du VPS et de ce Drive. La saisir deux fois avec `sudo "$B" password`. Sans cette valeur, une perte du serveur rend les sauvegardes définitivement inutilisables.
3. Uniquement pour un nouveau dépôt, exécuter `sudo "$B" init`. Pour un dépôt existant, utiliser `sudo "$B" snapshots` avec le mot de passe d’origine.
4. Lancer `sudo "$B" backup`, attendre la vidange du cache rclone (`--vfs-write-back 5s`, vérifier que `/data/.rclone-cache-florapin` ne grossit plus et que les sous-dossiers `config`, `data`, `index`, `keys`, `snapshots` apparaissent bien dans `florapin` sur l’interface web Google Drive), puis lancer `sudo "$B" snapshots` et `sudo "$B" check`. Le dernier contrôle [relit tous les blocs](https://restic.readthedocs.io/en/stable/045_working_with_repos.html). Le contrôle quotidien vérifie la structure du dépôt. Effectuer un essai de restauration avant d’activer le minuteur.
5. Vérifier dans l’interface web Google Drive qu’aucun nom de fichier métier ni contenu lisible (`database.dump`, `manifest.json`, `.webp`) n’apparaît : seuls des fichiers Restic chiffrés doivent s’y trouver.

### Proposition pour la politique de confidentialité

Texte à finaliser avant la première sauvegarde réelle, selon les conditions
du compte et les durées effectivement choisies. Dans la [politique du site](../../landing/src/pages/politique-de-confidentialite.astro),
adapter aussi les passages sur le prestataire unique et la suppression immédiate.

> Les données actives de FloraPin sont hébergées en France. Pour pouvoir les
> restaurer en cas de panne, nous conservons aussi une copie de la base de
> données et des médias sur Google Drive. Nous chiffrons cette copie sur notre
> serveur et conservons la clé séparément. Google peut notamment connaître
> les dates et les volumes des transferts. Les sauvegardes peuvent contenir
> temporairement des données retirées de l’application. Lors d’une reprise,
> nous réappliquons les suppressions avant de rouvrir le service.

Insérer la durée de conservation des instantanés, les modalités de purge et
les informations vérifiées sur les lieux de traitement et les éventuels transferts
de données. Ne pas publier ce brouillon tel quel.

## Restauration de contrôle

Utiliser une machine isolée et un disque chiffré disposant de l’espace suffisant. La commande `dump` fonctionne sans le serveur d’origine (sur une autre machine, pointer `RESTIC_REPOSITORY` vers la copie locale du dossier `florapin` téléchargé depuis Google Drive et utiliser `restic --password-file ... dump "$ID" /florapin.zip`). Utiliser un identifiant précis obtenu avec `snapshots`. Les fichiers produits ici sont déchiffrés.

```bash
set -euo pipefail
umask 077
B=/var/snap/docker/common/florapin-backup/src/run.sh
mkdir -m 700 restauration-florapin
cd restauration-florapin
sudo "$B" dump "$ID" > sauvegarde.zip
python3 -m zipfile -t sauvegarde.zip
python3 -m zipfile -e sauvegarde.zip contenu
pg_restore --exit-on-error --no-owner --no-acl --dbname="$BASE_VIERGE" contenu/database.dump
mc cp --recursive contenu/minio/ "$BUCKET_VIERGE/"
```

Préparer au préalable PostgreSQL avec PostGIS et une cible MinIO vide dans `mc`. Si le bucket source était vide, sauter la copie. Comparer les totaux de `manifest.json`, les liens des photos, les miniatures et un déchiffrement avec un compte de test. Avant une éventuelle reprise réelle, réappliquer les suppressions et révocations postérieures au point choisi. Ne jamais restaurer directement sur les données actives.

## Exploitation

Après validation du compte, de la restauration et de la politique de conservation, activer explicitement avec `sudo systemctl enable --now florapin-backup.timer`. Contrôler `systemctl list-timers florapin-backup.timer` et `sudo journalctl -u florapin-backup.service`. Arrêter les prochains passages avec `sudo systemctl disable --now florapin-backup.timer`.

Aucune suppression automatique des anciennes sauvegardes n’est activée. Définir une rotation et tester son résultat avant exploitation durable. La corbeille du compte peut encore occuper de l’espace. Ne pas vider globalement la corbeille pour gérer ce dépôt. Si le serveur ou son compte root est compromis, le chiffrement ne protège pas contre l’utilisation des accès présents sur ce serveur.

## Test isolé

Depuis la racine, avec l’image déjà construite, exécuter dans un terminal Bash le test suivant. Le projet porte un nom unique et son réseau est interne. Les volumes supprimés à la fin appartiennent uniquement à ce test.

```bash
set -e
projet="florapin-test-$(date +%s)-$$"
compose=(docker compose -p "$projet" -f deploy/backup/test.yml)
trap '"${compose[@]}" down -v' EXIT
"${compose[@]}" up -d --wait db minio
"${compose[@]}" run --rm --no-deps -T test
```

[Le test](test.py) vérifie une restauration réelle sur une nouvelle base et un autre bucket avec quatre objets fictifs, l’absence du contenu et des noms métier en clair dans le dépôt, un mauvais mot de passe, un objet manquant (code 3 et compteur `INCOMPLETE_FILE`) et un export interrompu, à la fois en mode `rclone` local et en mode dépôt répertoire (équivalent au montage hôte `/data/googleDrive/florapin`). Il ne contacte pas Google.
