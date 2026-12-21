# FloraPin — Audit technique complet du 20 décembre 2026

**Décision recommandée — poursuivre le test fermé et terminer les derniers correctifs P1/P2 avant de préparer la prochaine version Play Store et de déployer le backend.**

> **Mise à jour du 21 décembre 2026 (nuit)** — Tous les **P0 techniques (P0-1, P0-2, P0-3)** et **P1 techniques (P1-2 à P1-11)** sont corrigés (P0-1..P0-3 et P1-2..P1-9 dans `6441ecc`, nettoyage Lint + `UseKtx` dans `a400466`, mise à jour complète de l’environnement dans `df0766e`, version de test **`1.32.2 (54)`** publiée sur Pieuvre Hub release `86`, puis **P1-10** et **P1-11** en local sur `chore/env-upgrades`). Restent uniquement **P0-4** (temporaire tant que Google Drive sert d’attente), l’alignement des versions **P1-1** (au moment de la release/déploiement) et les **P2**.

Ce rapport fait suite à [l’audit pré-lancement du 10 décembre](florapin-prelaunch-audit.md) et au [contre-audit du 13 décembre](florapin-audit-2026-12-13.md). Il couvre l’état réel du dépôt (`app/`, `backend/`, `desktop/`, `deploy/`, `landing/`, `.github/`, `tools/pmtiles_optimizer/`) et les contrôles HTTPS en lecture seule sur `florapin.pattounecorp.ovh` au **20 décembre 2026**.

---

## 1. Périmètre, état Git et contrôles exécutés

### État du dépôt et divergence production / Git *(actualisé le 21 décembre 2026)*

- **Branche active** : `chore/env-upgrades` (`df0766e`, basée sur `main` à `a400466`), avec modifications locales non commitées (`1.32.2 (54)`, 2 correctifs `androidTest`, `CHANGELOG.md`, et variante `preview` en attente).
- **Écarts de versions restants (P1-1)** : `app/build.gradle.kts` et Pieuvre Hub (release `86`) sont en **`1.32.2 (54)`** ; `CHANGELOG.md` / `CHANGELOG_SIMPLE.md` sont en `1.32.1` (+ `Non publié`) ; `landing/src/version.json` et `landing/src/changelog.md` sont en `1.32.0` ; `backend/app-version.json` est en `1.26.0 (44)` ; l’API publique `/api/v1/app-version/android` renvoie `1.31.0 (51)` (au 21 décembre).
- **Constats production HTTPS (`2026-12-20`)** :
  - `GET /api/v1/health` → `200` (`{"status":"ok","database":"up","uptimeSeconds":155303}` — démarré le 18 décembre vers 23 h 29 UTC).
  - `GET /api/v1/app-version/android` → `200` (`latestVersionName: "1.31.0"`, `latestVersionCode: 51`, `storeUrl: "https://play.google.com/store/apps/details?id=com.florapin.app"`).
  - La fiche Google Play publique (`https://play.google.com/store/apps/details?id=com.florapin.app`) renvoie toujours **HTTP 404** (application en test fermé).
  - Les pages `/reset/`, `/verify/`, `/cgu/`, `/mentions-legales/`, `/politique-de-confidentialite/`, `/suppression-compte/` et `/changelog/` répondent toutes **HTTP 200** avec leurs contenus distincts et l’adresse `pattounecorp@gmail.com` (**W1 du 13 décembre résolu en production** ; redirection `308` sans slash final).
  - `/.well-known/assetlinks.json` → `200` pour `com.florapin.app`. Certificat Let’s Encrypt valide jusqu’au **8 mars 2027**.
  - **En-têtes de sécurité HTTP** : présents sur `/api/*` (Helmet), mais **tous absents** sur la vitrine `/` (`Strict-Transport-Security`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Content-Security-Policy` vides ; `Server: nginx/1.24.0 (Ubuntu)` exposé).
  - **Risque de traçabilité** : **✅ levé le 21 décembre 2026** (les modifications sont désormais commitées sur `main` au commit `6441ecc`). Le VPS n’a pas encore été redéployé avec ce commit.

### Contrôles automatisés exécutés localement *(actualisés le 21 décembre 2026)*

| Périmètre | Commande | Résultat |
|---|---|---|
| Android debug (tests + lint) | `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug --no-daemon` | **449 / 449 tests** (76 suites, 0 échec). Lint : **0 erreur, 14 avertissements** *(contre 125 avertissements et 1 suggestion le 20 déc. : `0 Aligned16KB`, `0 UseKtx`, `0 GradleDependency`, `0 AndroidGradlePluginVersion`)*. Détail des 14 : `7× ModifierParameter`, `3× LocalContextResourcesRead`, `1× InsecureBaseConfiguration`, `1× EmptySuperCall`, `1× OldTargetApi` (`targetSdk = 36` avec `compileSdk = 37.2`), `1× NewerVersionAvailable` (`zxing:core 3.6.0`). |
| Android instrumentés (`API 36.1`) | `am instrument -w` (`Medium_Phone_API_36.1`, 10 Go) | **75 / 75 tests**, 0 échec (inclut `FENetTest`, `MigrationTest`, `FlowerDaoTest`, `FlowerMapTest`, `CameraScreenTest`, `CaptureFlowTest`, `ShareFlowerSheetTest`, `SyncWorkerTest`). |
| Android release (`1.32.2`, build `54`) | `.\gradlew.bat :app:assembleRelease --no-daemon` + `apksigner verify` | APK universel signé V2 (`212 905 159` octets / 203,04 Mo, hausse vs 141,3 Mo en `1.32.1`). Alignement ELF 16 Ko (`0x4000`) vérifié sur `arm64-v8a` et `x86_64` (dont `libmaplibre.so 13.8.0` et `libonnxruntime.so 1.32.0`). Publié sur Pieuvre Hub (release `86`, SHA-256 vérifié). *Sous AGP 9.5, `:app:testReleaseUnitTest` n’est plus créé par défaut.* |
| Compagnon Windows | `.\gradlew.bat :desktop:test --no-daemon` | **45 / 45 tests** (6 suites, 0 échec, inclut `extensionFor` `.enc` → `.webp`). |
| Vitrine (`landing/`) | `npm run build` + `npm audit` | Astro `7.5.2` — **8 pages générées** en 2,18 s (Node `v22.24.0`). **0 vulnérabilité**. |
| Backend (`backend/`) | `npm run lint`, `npm run build`, `npm test -- --runInBand`, `npm audit` | NestJS `12` / TypeORM `1.1.4` / TS `6.0.3` / ESLint `10` : lint **0 erreur**, build **0 erreur**, smoke-check `require('./dist/app.module')` **OK**, **41 / 41 suites (329 / 329 tests, 0 échec, inclut `RetentionCleanupService`)**. **0 vulnérabilité en production** ; 3 vulnérabilités `dev` (2 faibles, 1 modérée). |
| Outil PMTiles | `python -m unittest discover -s tools/pmtiles_optimizer -p "test_*.py" -v` | **11 / 11 tests** réussis (4 cœur + 7 sécurité CSRF/`Host`/`Origin`/taille/`.pmtiles`). |
| Script version Play | `bash deploy/test-play-version.sh` & `bash -n` | **Réussi** (`Sélection Play OK`) ; syntaxe `deploy.sh` et `backup/run.sh` OK ; `py_compile` sur `deploy/backup/*.py` OK. |
| Secrets Git | `git ls-files` | **Propre** (aucun `.env`, `.jks`, `keystore.properties`, `local.properties`, `.deployEnv`, `google-services.json`). |

*Hors périmètre direct de cette passe* : `npm run test:e2e` backend (PostGIS/MinIO via Docker), parcours manuel authentifié sur appareil physique (caméra réelle / thème sombre complet), accès SSH au VPS, contenu des brouillons Play Console et première exécution CI GitHub après `df0766e`.

---

## 2. Constats P0 — Bloquants (sécurité, intégrité des données, conformité)

### P0-1 · Modération backend — `suspend_user` sur un commentaire détruit la fleur et les photos d’un autre utilisateur (la victime) — ✅ Corrigé (`6441ecc`)

- **Suivi du 21 décembre 2026** : corrigé et commité dans `backend/src/admin/admin.service.ts` (restriction à `targetType === 'flower' && flowerOwnerId === targetUserId`, garde SQL `AND owner_id = $2 RETURNING id`, inclusion des photos secondaires et vérification des références actives avant suppression MinIO) ; 7 tests unitaires dans `backend/src/admin/admin.service.spec.ts`. À déployer sur le VPS.

- **Emplacements** : [reports.service.ts](../backend/src/reports/reports.service.ts#L84-L86), [admin.service.ts](../backend/src/admin/admin.service.ts#L406-L417).
- **Constat** : Lorsqu’un commentaire est signalé (`targetType === 'comment'`), le signalement enregistre `targetUserId = comment.authoredBy` **et** `flowerId = flower.id` (la fleur supportant le commentaire, qui appartient généralement au propriétaire/signaleur et non à l’auteur du commentaire). Dans `AdminService.resolveReport`, la condition `if (report.flowerId && (report.targetType === 'flower' || action === 'suspend_user'))` passe `deleted_at = now()` sur `report.flowerId` et **supprime immédiatement `imageKey` et `thumbnailKey` sur MinIO sans vérifier `owner_id = report.targetUserId`**.
- **Impact** : Si Alice signale un commentaire injurieux de Bob sur sa propre fleur et que l’administrateur suspend Bob, la fleur d’Alice est supprimée et ses images MinIO sont détruites de façon irréversible.
- **Correctif** : Ne supprimer la fleur que si `report.targetType === 'flower'` (ou en ajoutant `AND owner_id = $2` avec `report.targetUserId`), et déléguer la suppression MinIO au ramasse-miettes (`StorageCleanupService`) afin de ne pas casser la déduplication SHA-256 entre fiches du même compte. Ajouter un test unitaire dédié.

### P0-2 · Android E2EE / RGPD — Google Auto Backup exporte les clés E2EE, la base Room en clair et les photos déchiffrées — ✅ Corrigé (`6441ecc`)

- **Suivi du 21 décembre 2026** : corrigé et commité (`android:allowBackup="false"` dans `app/src/main/AndroidManifest.xml` et exclusion complète des domaines `root`, `file`, `database`, `sharedpref` et `external` dans `backup_rules.xml` et `data_extraction_rules.xml`). À livrer dans la prochaine version Play Store.

- **Emplacements** : [AndroidManifest.xml](../app/src/main/AndroidManifest.xml#L24-L26), [backup_rules.xml](../app/src/main/res/xml/backup_rules.xml#L5-L9), [data_extraction_rules.xml](../app/src/main/res/xml/data_extraction_rules.xml#L4-L15), [FlowerEntity.kt](../app/src/main/java/com/florapin/app/data/FlowerEntity.kt#L114-L120).
- **Constat** : `android:allowBackup="true"` est activé et seules les préférences `florapin_auth.xml` sont exclues. Android Auto Backup (et Device Transfer) sauvegarde donc vers Google Drive les bases Room (`databases/florapin.db*` par compte — contenant en clair les notes, espèces, coordonnées GPS et **les clés AES-256 `contentKeyB64` et `gpsKeyB64` de chaque fleur E2EE**) ainsi que les photos déchiffrées (`files/photos/`, `files/account_photos/...`).
- **Impact** : Contredit directement le chiffrement de bout en bout et l’engagement « zéro dépendance / transfert Google » de la politique de confidentialité.
- **Correctif** : Passer `android:allowBackup="false"` (FloraPin dispose déjà de sa propre synchronisation E2EE et de son export ZIP chiffrable/local) ou exclure explicitement `domain="database"`, `domain="file"` et toutes les `sharedpref` sensibles dans `backup_rules.xml` et `data_extraction_rules.xml`.

### P0-3 · Play Store / Android 15–16 — `libmaplibre.so` non alignée sur des pages ELF de 16 Ko — ✅ Corrigé (`6441ecc`)

- **Suivi du 21 décembre 2026** : corrigé et commité (`org.maplibre.gl:android-sdk` mis à jour de `11.5.2` vers `11.13.5` dans `gradle/libs.versions.toml`). `lintDebug` remonte **0 avertissement `Aligned16KB`** et les segments `PT_LOAD` de `arm64-v8a` et `x86_64` sont alignés à `0x4000` (16 Ko). À livrer dans la prochaine version Play Store.

- **Emplacements** : [libs.versions.toml](../gradle/libs.versions.toml#L33), [libs.versions.toml](../gradle/libs.versions.toml#L88) (`org.maplibre.gl:android-sdk:11.5.2`), [app/build.gradle.kts](../app/build.gradle.kts#L80) (`targetSdk = 36`).
- **Constat** : Android Lint remonte **3 avertissements `Aligned16KB`** sur `arm64-v8a/libmaplibre.so` embarqué par MapLibre `11.5.2`. Or Google Play impose l’alignement ELF 16 Ko pour les applications ciblant Android 15+ (`targetSdk >= 35`), et les téléphones Android 15/16 à pages 16 Ko peuvent refuser de charger la bibliothèque native (crash immédiat à l’ouverture de la carte).
- **Correctif** : Mettre à jour `org.maplibre.gl:android-sdk` vers une version alignée 16 Ko (11.8.x / 11.x ou 12.x récente), vérifier la disparition des avertissements `Aligned16KB` dans `lint` et tester la carte sur émulateur/appareil 16 Ko.

### P0-4 · Conformité RGPD (bloquant avant activation du minuteur `florapin-backup.timer`) — Politique de confidentialité en contradiction avec la sauvegarde Google Drive

- **Note du 20 décembre 2026** : solution Google Drive **temporaire** en attendant l’ajout d’un stockage dédié. Le minuteur `florapin-backup.timer` reste à garder désactivé d’ici là (ou, s’il devait être activé sur Drive entre-temps, ajouter `restic forget --prune` et actualiser les pages légales / Play Console).

- **Emplacements** : [politique-de-confidentialite.astro](../landing/src/pages/politique-de-confidentialite.astro#L131-L174), [suppression-compte.astro](../landing/src/pages/suppression-compte.astro#L79-L93), [deploy/backup/README.md](../deploy/backup/README.md#L41-L65), [deploy/backup/run.sh](../deploy/backup/run.sh#L87-L106).
- **Constat** : Les pages légales publiées affirment *« Aucun hébergeur cloud tiers n’accède à vos données »*, *« Seul prestataire technique externe sollicité en ligne : MapTiler AG »* et *« supprimées immédiatement / aucune donnée conservée après suppression »*. Or `deploy/backup/` (déjà installé sur le VPS, minuteur encore désactivé) est conçu pour stocker les instantanés Restic chiffrés de PostgreSQL et MinIO sur **Google Drive**, **sans aucune commande de purge/rétention (`restic forget --prune`)**.
- **Impact** : Toute activation des sauvegardes sans mise à jour légale et sans durée de rétention bornée mettrait le service en non-conformité RGPD (transparence, sous-traitant/transfert hors UE, limitation de conservation / droit à l’effacement).
- **Correctif** : Avant la première sauvegarde réelle : (1) ajouter une rétention bornée (`restic forget --keep-daily 14 --keep-weekly 4 --prune`) dans `deploy/backup/run.sh`, (2) mettre à jour `/politique-de-confidentialite`, `/suppression-compte` et la déclaration Play Console « Sécurité des données ».

---

## 3. Suivi des correctifs S1–S6 (depuis le 13 décembre)

| Point | État au 21 décembre | Écarts et régressions relevés |
|---|---|---|
| **S1** (UUID `clientId`, migration 19→20, clés legacy) | ✅ **Corrigé (`6441ecc`)** | `POST /sync/flowers` renvoie `deleted: true` au lieu d’avorter le lot en 409 et gère la race unique `23505` (`flowers.service.ts`). Côté Android, `SyncEngine` isole les conflits (`markFailed` / régénération UUID sur collision legacy), purge les items `deleted: true` et replie un lot en envois unitaires sur 409 d’un ancien serveur (**P1-2**). |
| **S2** (suppression par date) | ✅ **Corrigé** | Aucune suppression automatique par date ne subsiste côté Android ; `clientId` n’est renvoyé que dans le delta propriétaire. |
| **S3** (curseur SQL inclusif avant lecture) | ✅ **Corrigé (`6441ecc`)** | `FlowerPhotosService` utilise désormais `CURRENT_TIMESTAMP` via `QueryBuilder` sur `add`, `uploadImage` (non-cover), `remove` et `reorder` (**P1-3**). |
| **S4** (file `mediaPendingDownload`, reprise URL) | ✅ **Corrigé (`6441ecc`)** *(hors bandeau retry)* | Les échecs `404`/`403` et les clés E2EE absentes ne provoquent plus de boucle infinie dans `SyncWorker` (**P1-5**) et l’export/import ZIP préserve/rearme `mediaPendingDownload` (**P1-9**). Reste le bandeau de restauration sur relance (**P2**). |
| **S5** (remplacement d’image multi-appareils) | ✅ **Corrigé (`6441ecc`)** | Les URLs distantes sont persistées après upload (`updateRemoteMediaUrls`), `mediaPendingDownload` est réinitialisé à l’édition locale et les anciens fichiers remplacés/supprimés sont nettoyés en toute sécurité via `photoFileReferencesDao` (**P1-4**). |
| **S6** (tags vides vs non déchiffrables) | ✅ **Corrigé pour tags/notes** *(gap `species`)* | `FlowerDto.metadataDecrypted` distingue bien les tags vidés d’un échec de déchiffrement. En revanche, `species`/`speciesId` utilisent encore `?: local.species*` (`FlowerMappers.kt:177-180`), empêchant la propagation d’un effacement d’espèce (**P2**). |

---

## 4. Constats P1 — Défauts fonctionnels, sécurité et exploitation à traiter avant ouverture

| # | Périmètre | Constat vérifié et emplacements | Action attendue |
|---|---|---|---|
| **P1-1** | **Release & Prod** | ⚠️ **Partiel (21 déc.) — Git propre, alignement des versions restant.** L’arbre Git est propre sur `main` (`6441ecc`, synchronisé avec `origin/main`). Restent des écarts de versions : `app/build.gradle.kts` / `CHANGELOG*.md` en `1.32.1 (53)`, `landing/src/version.json` & `landing/src/changelog.md` en `1.32.0`, `backend/app-version.json` en `1.26.0 (44)` et API publique en `1.31.0 (51)` (fiche Play publique toujours en 404). | Aligner les manifestes et changelogs lors de la prochaine release Play Store ; caler l’API publique sur la version réellement installable par les testeurs. |
| **P1-2** | **Sync (S1)** | ✅ **Corrigé (`6441ecc`)** — `POST /sync/flowers` renvoie `deleted: true` sur capture déjà supprimée sans avorter le lot et gère `23505` (`flowers.service.ts`, `sync.service.ts`). Côté Android, `SyncEngine` isole les conflits/collisions (`markFailed` / régénération UUID legacy), purge les items `deleted: true` et replie un lot en envois unitaires sur 409 d’un ancien serveur. | Tests de régression dans `sync.service.spec.ts` et `SyncEngineTest.kt`. À déployer/livrer. |
| **P1-3** | **Sync (S3/S5)** | ✅ **Corrigé (`6441ecc`)** — `FlowerPhotosService.touchFlower` utilise `CURRENT_TIMESTAMP` SQL via `QueryBuilder` sur `add`, `uploadImage` (non-cover), `remove` et `reorder`. | Testé dans `flower-photos.service.spec.ts`. À déployer. |
| **P1-4** | **Sync (S5)** | ✅ **Corrigé (`6441ecc`)** — Persistance des URLs distantes après upload (`updateRemoteMediaUrls`), `mediaPendingDownload = false` à l’édition locale et nettoyage sécurisé des anciens fichiers remplacés ou supprimés (`SyncEngine`, `PhotoSyncEngine`, `FlowerDao.softDeleteByServerId`, `SyncEngineFactory`). | Testé dans `SyncEngineTest.kt` et `PhotoSyncEngineTest.kt`. À livrer. |
| **P1-5** | **Sync (S4)** | ✅ **Corrigé (`6441ecc`)** — `ImageCacher.cacheResult` distingue `PermanentlyUnavailable` (`404`/`410`/clé E2EE absente) de `TransientFailure` (`403`, réseau, `5xx`), et `SyncEngine.pull` gère `404`/`403` lors des reprises `flowersApi.get(id)`. | Couvert par `SyncEngineTest.kt` et `PhotoSyncEngineTest.kt`. À livrer. |
| **P1-6** | **Backend / Express** | ✅ **Corrigé (`6441ecc`)** — `app.useBodyParser('json', { limit: '2mb' })` et `urlencoded` configurés dans `backend/src/main.ts`. | À déployer. |
| **P1-7** | **Android Carte** | ✅ **Corrigé (`6441ecc`)** — `MapViewModel.loadFriendMarkers()` déchiffre désormais les `FlowerDto` via `FlowerCryptoMapper.decryptFlower(dto, keyPair)` (en réutilisant `EncryptedTokenStore`). | Testé dans `MapFixesTest.kt`. À livrer. |
| **P1-8** | **Android Carte** | ✅ **Corrigé (`6441ecc`)** — `FlowerMarker.photoIcon` ignore la query string des URLs présignées ; `BindPhotoPins` vérifie `map.style === style && style.isFullyLoaded` avant `addImage`/`removeImage` et borne le cache GPU via `StyleImageCache` (LRU 160 + retrait des entrées obsolètes). | Testé dans `MapFixesTest.kt`. À livrer. |
| **P1-9** | **Android Backup ZIP** | ✅ **Corrigé (`6441ecc`)** — `BackupFlower` préserve `encryptionVersion`, `contentKeyB64`, `gpsKeyB64`, `clientId` et `mediaPendingDownload` avec valeurs par défaut rétrocompatibles v1 ; à l’import, toute fleur synchronisée sans fichier local est réarmée `mediaPendingDownload = true`. | Testé dans `BackupRoundTripTest.kt`. À livrer. |
| **P1-10** | **Infra, Déploiement & RGPD** | ✅ **Corrigé en local** *(hors test restauration backup sur vrai `schema.sql` PostGIS)* — `server_tokens off;` + HSTS dans [nginx-florapin.conf](../deploy/nginx-florapin.conf) ; `nosniff`, `CSP: sandbox` sur MinIO `/{bucket}/*` et `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `CSP` sur la vitrine dans [Caddyfile](../deploy/Caddyfile) ; `--exclude '.astro/'` et démarrage/migration `db` (`schema.sql` + `seed-species.sql`) **avant** `compose up` de la nouvelle `api` dans [deploy.sh](../deploy/deploy.sh) ; purges RGPD périodiques quotidiennes dans `backend/src/retention/retention-cleanup.service.ts` (`client_logs` 90 j, `abuse_reports` clôturés 365 j, `refresh_tokens` expirés/révoqués 30 j, jetons reset/email expirés — 3 tests unitaires) ; note explicite sur le cache VFS rclone dans `deploy/backup/run.sh`. | Déployer sur le VPS et exécuter une recette de restauration sur le vrai schéma PostGIS lors de l’activation du stockage dédié (**P0-4**). |
| **P1-11** | **Desktop, PMTiles & CI** | ✅ **Corrigé en local** — (1) `ExportNaming.extensionFor` exporte les photos E2EE déchiffrées en `.webp` au lieu de `.enc` ([PhotoExporter.kt](../desktop/src/main/kotlin/com/florapin/desktop/export/PhotoExporter.kt), testé dans `ExportNamingTest.kt` : 45/45 tests Desktop) et `clearSpecies` permet d’effacer l’espèce en E2EE et en clair ([LibraryScreen.kt](../desktop/src/main/kotlin/com/florapin/desktop/screens/LibraryScreen.kt), [AppModel.kt](../desktop/src/main/kotlin/com/florapin/desktop/app/AppModel.kt), `flowers.service.ts`) ; (2) [server.py](../tools/pmtiles_optimizer/server.py) et [index.html](../tools/pmtiles_optimizer/index.html) imposent un jeton CSRF `X-FloraPin-Token` par démarrage, le contrôle `Host`/`Origin` loopback, `Content-Type: application/json`, une limite JSON `1 Mio` et l’extension `.pmtiles` (11/11 tests Python OK) ; (3) [ci.yml](../.github/workflows/ci.yml) ajoute le job `scripts` (`bash -n`, `test-play-version.sh`, `py_compile` sur `deploy/backup/*.py`, tests unitaires PMTiles). | Commit et validation de la CI GitHub. |

---

## 5. Constats P2 — Qualité, performances, durcissement et dette ouverte

### Nouveaux constats P2 relevés le 20 décembre

- **Android — Indicateur de restauration Galerie (retour client du 11 déc.)** : `SyncWorker.kt:71` masque `activeRestore` dès que `lastSyncStore` est posé (`SyncEngine.kt:214`), donc sur toute relance après coupure partielle ; le pull-to-refresh (`GalleryViewModel.kt:201-213`) n’attend pas `SyncWorker`.
- **Android — Pic mémoire FENet + `PhotoRendition`** : ~~`FENet.kt:54` fige `pixelBudget = 32M px` sans réduire sur `isLowRamDevice`~~ ✅ corrigé (plafond 12M px sur `isLowRamDevice`, borné par `maxMemory() / 4`).
- **Android — Effacement d’espèce non propagé (S6)** : `FlowerMappers.kt:177-180` conserve `local.species*` quand le serveur renvoie `null` *(comportement verrouillé par `FlowerMappersTest.applyTo_updatesResolvedSpeciesAndKeepsCacheWhenAbsent` ; nécessitera un indicateur explicite côté DTO pour distinguer `null` explicite d’une omission)*.
- **Android — Fuites de fichiers et ressources** : ~~fichiers photo non supprimés lors d’un `softDeleteByServerId` ou `PhotoSyncEngine.hardDelete`~~ ✅ corrigé (`6441ecc`, P1-4) ; ~~`statusStore.flow()` recréé à chaque recomposition~~ ✅ corrigé (`6441ecc`) ; ~~nouvel `OkHttpClient` instancié à chaque notification image (`ImageCacher.kt:96`)~~ ✅ corrigé (`sharedNotificationClient`) ; ~~`ActivityNotFoundException` non attrapée sur les liens CGU/Confidentialité (`ProfileScreen.kt`)~~ ✅ corrigé ; ~~`android.media.ExifInterface` au lieu d’`androidx.exifinterface` (`ImageCompressionEngine.kt:6`, signalé par Lint)~~ ✅ corrigé (`a400466`) ; ~~typos sans accents (`MapScreen.kt:399` `"Espece non identifiee"`, `SharedFeedScreen.kt:707` `"Lieu partage"`)~~ ✅ corrigé.
- **Backend — Concurrence et intégrité** : ~~race TOCTOU `23505` non gérée sur `idx_flowers_owner_client`~~ ✅ corrigé (`6441ecc`, P1-2) ; ~~`AdminService.resolveReport` appelle `storage.delete` directement et omet `flower_photos`~~ ✅ corrigé (`6441ecc`, P0-1) ; curseur `pg_stat_activity` freiné pendant un `pg_dump` sous le même rôle DB + index manquant `flowers(owner_id, deleted_at)` ; ~~`upsertFlowerKeys` ne vérifie pas l’existence de `recipientUserId` (FK 500, `crypto.service.ts:164`)~~ ✅ corrigé (`BadRequestException` si absent de `user_keys`) ; `MAIL_FROM` par défaut `pattounecorp@gmail.com` à risque SPF/DMARC si un relais SMTP non-Gmail est activé (`mail.module.ts:23`).
- **Desktop — Sécurité & E2EE** : `requestIdentification` ne déclenche pas `syncPendingGrants()` (`AppModel.kt:404`) ; `proposeSpecies` peut basculer en clair si la clé média manque (`AppModel.kt:417`) ; `session.properties` (refresh token + clé privée E2EE) stocké sans DPAPI avec ACL posée uniquement à la création (`FileTokenStore.kt:68`) ; cache images déchiffrées sans ACL (`ImageStore.kt:64`) ; `ViewerOverlay.kt:81` ne rafraîchit pas ses photos après F5.
- **Infra, Vitrine & CI** :
  - ~~`suppression-compte.astro:38` mentionne encore un « onglet Configuration » (remplacé par la roue dentée en haut de `Profil`).~~ ✅ corrigé.
  - ~~`reset.astro:12` pointe vers `PLAY_STORE_URL` même quand `CLOSED_BETA === true`, sans bouton « Copier » ni état sans `?token=`~~ ✅ corrigé ; les jetons `?token=` figurent toujours dans les logs d’accès nginx.
  - `deploy.sh` sans `set -euo pipefail`, modifie `landing/src/changelog.md` dans l’arbre local, pas de `StrictHostKeyChecking=yes` ; `postgis`, `caddy` et `node` sur tags mutables ; `nginx` avec `proxy_read_timeout 600s` ; ~~`depends_on: minio` en `service_started` au lieu de `service_healthy`~~ ✅ corrigé ; ~~`deploy/backup/run.sh:46` cite encore `rclone-gdrive.service`~~ ✅ corrigé (`rclone-gdrive-florapin.service`) ; `install-vps.sh` ne relaie pas `FLORAPIN_BACKUP_REPO_DIR`.
  - ~~`.gitignore` n’ignore pas `/.codex-attachments/`~~ ✅ déjà ignoré (ligne 28) ; ~~actions non épinglées par SHA dans `ci.yml`~~ ✅ corrigé (`df0766e`) ; un seul environnement `play-store` pour toutes les pistes dans `play-store.yml` ; surcharge majeure `css-what: 8.1.0` dans `landing/package.json` à retirer dès mise à jour amont.

### Suivi des points Section 4 de l’audit du 10 décembre encore ouverts

- **Corrigés depuis le 10 décembre** : fuite d’email sur QR `pending` (`friendships.service.ts:362`), validation UUID sur `parseCursor` (`feed.service.ts:95`), 4 index SQL ajoutés (`schema.sql`), `--exclude '.env'` dans `deploy.sh`, MinIO épinglé par SHA-256, visibilité revérifiée dans `NotificationsService.list` (le N+1 reste présent).
- **Toujours ouverts (P2)** : contournement du cooldown d’identification via `DELETE` + `POST` (`identification-requests.service.ts:70-88`), pollution du catalogue global `species` (`species.service.ts:119-147`), résolution `@[uuid]` hors amis (`comments.service.ts:186-194`), soft-deletes MinIO jamais purgés (`storage-cleanup.service.ts:60`), `@Throttle` dédié manquant (`DELETE /users/me`, `PATCH /users/me/email`, uploads, `POST /friendships/by-id`), oracle temporel sur `login` et `bcryptjs` JS (`auth.service.ts:91`), ~~`speciesId` inexistant → FK 500 (`flowers.service.ts`)~~ ✅ corrigé (`NotFoundException`), ~~`notifications.create` au lieu de `createSafe` dans `likes.service.ts:63`~~ ✅ corrigé, ~~pool `pg` non borné (`app.module.ts:42`)~~ ✅ corrigé (`DATABASE_POOL_MAX`, défaut `20`).

---

## 6. Points solides confirmés

- **FENet Nano V9.1 Early-Exit** : `onnxruntime-android` `1.32.0` (aligné 16 Ko ; attention : taille de l’APK universel passée de 141,3 Mo à 203,0 Mo en `1.32.2` à surveiller), compatible opset 17 / `If`, `noCompress += "onnx"` et règle ProGuard en place, arithmétique de tuilage `MARGIN = 32` avec réflexion symétrique saine, gestion propre des sessions ORT (`Mutex`, `.use`, annulation, survie à la rotation, nettoyage `enhance-*`), et **−7,65 Mo** sur l’APK grâce au retrait de `large-v8.1.onnx`.
- **Schéma DB & migrations** : **23/23 entités TypeORM** (24 tables) strictement alignées avec `backend/db/schema.sql`, toutes les colonnes post-V0 couvertes par `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`.
- **Sécurité réseau & sessions Android** : `cleartextTrafficPermitted="false"` en release, `HttpLoggingInterceptor` coupé, résilience Keystore OEM (`EncryptedTokenStore`), isolation multi-compte (`AccountStorage` + `SessionManager.storageLock`), `OfflinePlaceIndex` hors ligne fonctionnel.
- **Isolation du service de sauvegarde** : `umask 077`, `flock`, images de backup épinglées `@sha256`, dépendances Python `--require-hashes`, garde-fou `findmnt` (`fuse.rclone`) + contrôle `mode & 077 == 0`, conteneur `export.py` en `read_only: true` sans accès à la clé Restic.
- **Chaîne Play Store** : OIDC Workload Identity (zéro clé JSON statique), actions épinglées par SHA dans `play-store.yml`, `jarsigner -verify`, upload du `mapping.txt`.

---

## 7. Ordre de traitement recommandé *(actualisé le 21 décembre 2026)*

1. ~~**Bloqueurs P0 techniques**~~ — ✅ **P0-1, P0-2 et P0-3 corrigés et commités (`6441ecc`).**
2. ~~**Synchronisation, Carte, Express & Backup ZIP**~~ — ✅ **P1-2 à P1-9 corrigés et commités (`6441ecc`).**
3. ~~**Correctifs P1 techniques**~~ — ✅ **P1-2 à P1-11 corrigés** *(hors recette de restauration backup sur le vrai `schema.sql` PostGIS)*.
4. **À faire à la release / déploiement** :
   - **P1-1** : aligner `app/build.gradle.kts`, `landing/src/version.json`, `landing/src/changelog.md`, `backend/app-version.json` et l’API publique, puis déployer le backend avant de diffuser la nouvelle version Android.
5. **Temporaire / post-stockage** : **P0-4** (garder `florapin-backup.timer` désactivé tant que Google Drive sert de stockage temporaire, ou ajouter `restic forget --prune` + mise à jour RGPD/Play Console avant activation).
