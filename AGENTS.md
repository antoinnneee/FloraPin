# FloraPin — Instructions pour les agents IA

## Repères

- Communiquer en français. Limiter les modifications à la demande et réutiliser
  les composants, services et conventions du projet.
- Consulter le [README](README.md) et le [guide de lancement](docs/RUNNING.md)
  pour préparer l'environnement local.
- Avant une évolution structurelle, lire la documentation du périmètre concerné
  dans [l'architecture générale](docs/ARCHITECTURE.md) et
  [l'architecture du backend](backend/ARCHITECTURE.md).
- Mettre à jour la documentation quand le comportement ou la procédure change.

## Git et protection des données

- Examiner `git status --short` et les différences existantes avant toute édition.
  Préserver le travail en cours, y compris les fichiers non suivis.
- Suivre [CONTRIBUTING.md](CONTRIBUTING.md) pour les branches, les commits en
  français et les validations. Ne créer de commit, fusionner ou pousser que
  dans le cadre de la demande ou d'une procédure de publication autorisée.
- Vérifier les changements indexés avant chaque commit. Ne jamais effacer de
  travail local ni réécrire l'historique partagé sans autorisation explicite.
- Ne jamais afficher ni versionner les secrets, les clés de signature ou les
  fichiers de configuration privés (`local.properties`, `keystore.properties`,
  `backend/.env`, `.deployEnv`).

## Compatibilité et migrations

- Lors d'une évolution de l'API, vérifier les échanges entre Android et le
  backend, y compris la synchronisation des données créées hors ligne.
- Préserver la compatibilité avec les versions Android déjà distribuées.
  Si une rupture est indispensable, prévoir une transition avant déploiement.
- Actualiser les [contrats d'API](backend/docs/API.md) et le
  [schéma de données](backend/db/schema.sql) quand ils changent.
- Tester les migrations sur des données de test représentatives et vérifier
  que les données existantes sont conservées.

## Interface Android

- Réutiliser le thème et les composants Compose existants. Préserver les
  traductions et l'accessibilité des commandes.
- Pour un changement visuel, vérifier le parcours concerné en modes clair et
  sombre sur émulateur ou appareil lorsque c'est pertinent.

## Tests et validations

- Compiler les composants modifiés et exécuter les contrôles pertinents du
  [guide de contribution](CONTRIBUTING.md). Pour une correction de bug,
  ajouter un test de régression ou documenter le scénario vérifié manuellement.
- Pour une modification purement documentaire, vérifier les liens locaux,
  les commandes citées et `git diff --check`. Aucune compilation n'est nécessaire.
- Avant fusion, vérifier les résultats de la [CI](.github/workflows/ci.yml).

## Mise à jour des changelogs

- Après chaque modification apportée à une tâche FloraPin, mettre à jour
  `CHANGELOG.md` dans la section « Non publié ».
- Si la modification est visible par l'utilisateur, mettre également à jour
  `CHANGELOG_SIMPLE.md` dans la section « En préparation ».

## Pays et régions

- **add-country-florapin**
  (`.agents/skills/add-country-florapin/SKILL.md`) décrit la méthode complète
  pour ajouter ou tester les régions administratives d'un pays.
- Pour toute demande d'ajout, de prise en charge ou de test d'un pays et de ses
  régions, lire et suivre ce skill avant de modifier l'application.
- Déclencheur explicite : `$add-country-florapin`.

## Déploiement VPS

- Déployer uniquement sur demande explicite, indépendamment de Google Play.
- Prévoir dès le lancement de `deploy/deploy.sh` un délai d'attente d'au moins
  **5 minutes** pour une durée habituelle d'environ 2 minutes. Vérifier la fin
  des migrations et la santé des services avant de conclure ou de relancer.

## Versions de test sur Pieuvre Hub

- Antoine demande de publier systématiquement les versions de test de FloraPin
  sur Pieuvre Hub, sans nouvelle confirmation. Pour Android, utiliser le skill
  `$pieuvre-hub` et la fiche « FloraPin Android » (application 14, client 7).
- Pour chaque version à remettre aux testeurs, choisir une version SemVer et
  un code Android croissant, vérifier les tests et la signature de l’APK
  universel, puis publier avec les notes en français. Relire la version sur
  le Hub et comparer le SHA-256 du fichier distant à celui de l’APK local.
- Les compilations intermédiaires de développement restent locales. Cet envoi
  est indépendant de Google Play et du déploiement VPS.

## Versions et publication Google Play

- Suivre le skill `$release-florapin` et le [guide Google Play](docs/PLAY_STORE_PUBLISHING.md).
  Une demande de préparation seule s'arrête avant le push et la publication.
- Respecter SemVer. Vérifier la concordance de `versionName`, du tag `vVERSION`,
  de `landing/src/version.json` et des journaux datés. Incrémenter `versionCode`
  une seule fois par nouvel AAB destiné à Google Play.
- À la release, synchroniser `CHANGELOG_SIMPLE.md` et `landing/src/changelog.md`.
  Vérifier la signature de l'AAB et attendre la réussite de la CI du commit ciblé.
- Indiquer explicitement la piste au [workflow officiel](.github/workflows/play-store.yml).
  Sa valeur par défaut est `internal`. Si la piste demandée est ambiguë, la clarifier.
- Antoine autorise en permanence la publication **Alpha** via ce workflow
  après les validations habituelles, sans nouvelle confirmation. Utiliser
  `track=alpha`. La bêta et la production exigent une confirmation explicite.

## Émulateur Android local

- Des AVD sont installés dans `C:\Users\Antoine\.android\avd`.
- Le profil de contrôle principal est `Medium_Phone_API_36.1`.
- Si `emulator.exe -list-avds` ne retourne rien, définir d'abord
  `ANDROID_AVD_HOME=C:\Users\Antoine\.android\avd` dans le processus courant.

## Bilan

Résumer les changements et les contrôles effectués. Signaler les échecs,
les vérifications pertinentes non exécutées et les risques éventuels.
