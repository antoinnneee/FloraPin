# Guide du contributeur — FloraPin

Merci de contribuer à FloraPin ! Ce guide résume l'organisation du travail et
les conventions.

## Mise en route

Voir le [README](README.md) pour les prérequis et le lancement local de l'app
Android et du backend.

## Organisation des branches

1. Utiliser la branche de travail prévue ou créer une branche descriptive
   depuis `main` à jour, par exemple `fix/synchronisation-photos`.
2. Modifier le code, les tests et la documentation concernés.
3. Vérifier localement les composants touchés avant de pousser la branche.
4. Attendre la réussite de la [CI](.github/workflows/ci.yml) avant de fusionner
   dans `main`. Pour une fusion locale, conserver `git merge --no-ff`.

## Vérifications avant de pousser

**App Android**

```bash
./gradlew lint testDebugUnitTest assembleDebugAndroidTest assembleDebug
```

Sous PowerShell, utiliser `.\gradlew.bat`. La tâche `assembleDebugAndroidTest`
compile les tests instrumentés sans les exécuter. Vérifier les parcours
visuels modifiés sur émulateur ou appareil.

**Backend** (Docker requis pour les tests de bout en bout)

```bash
cd backend
npm ci
npm run lint
npm run build
npm test
npm run test:e2e
```

**Site** — Depuis `landing/`, exécuter `npm ci` puis `npm run build`.

**Documentation seule** — Vérifier les liens et commandes concernés.
Dans tous les cas, contrôler les différences avec `git diff --check`.

## Conventions

- **Kotlin** : style officiel Kotlin (`kotlin.code.style=official`), composables
  par fonctionnalité dans un package dédié, ViewModels pour l'état d'écran.
- **TypeScript / NestJS** : un module par domaine (controller + service + entité
  + DTO), validation des entrées via `class-validator`, secrets via variables
  d'environnement (jamais commités).
- **Tests** : privilégier des tests unitaires de service avec dépôts factices
  (pas de dépendance à une base réelle).
- **Commits** — Rédiger en français à l'infinitif avec un préfixe adapté
  (`feat`, `fix`, `refactor`, `chore`, `docs`, `test`) et un périmètre facultatif.
  Exemple pratique `fix(sync): éviter le renvoi des photos déjà transférées`.
  Expliquer la raison dans le corps du message si nécessaire.
- **Secrets** : `local.properties` (Android) et `backend/.env` ne sont jamais
  commités.

## Structure du code

Voir la section « Structure du dépôt » du [README](README.md) et
[`backend/ARCHITECTURE.md`](backend/ARCHITECTURE.md) pour l'architecture backend.

## Documentation

Consigner chaque changement sous « Non publié » dans [CHANGELOG.md](CHANGELOG.md).
Pour les changements visibles, ajouter aussi un résumé sans jargon sous
« En préparation » dans [CHANGELOG_SIMPLE.md](CHANGELOG_SIMPLE.md).

- Contrats d'API : [`backend/docs/API.md`](backend/docs/API.md)
- Schéma de données : [`backend/db/schema.sql`](backend/db/schema.sql)
- Swagger (au runtime) : `http://localhost:3000/api/docs`
