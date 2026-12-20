# Déploiement FloraPin (POC auto-hébergé)

Stack de déploiement sur un VPS via Docker Compose : **API NestJS** +
**PostgreSQL/PostGIS** + **MinIO** + **Caddy** (reverse-proxy, sert vitrine + API).

> **TLS** : sur le déploiement de référence (`florapin.pattounecorp.ovh`), le HTTPS
> public est terminé par le **nginx de l'hôte** qui proxifie vers Caddy en HTTP — voir
> [`DEPLOYMENT.md`](DEPLOYMENT.md). Caddy peut aussi gérer l'auto-HTTPS lui-même
> (Let's Encrypt) si les ports 80/443 publics atteignent directement la machine ;
> il faut alors rétablir le bloc `{$DOMAIN}` dans le `Caddyfile` et publier le 443.

## Prérequis

- Un VPS (Linux) avec Docker + Docker Compose.
- Un nom de domaine dont l'enregistrement A pointe vers l'IP du VPS
  (nécessaire pour le certificat HTTPS Let's Encrypt de Caddy).
- Ports 80 et 443 ouverts.

## Mise en route

```bash
cd deploy
cp .env.example .env        # renseigner DOMAIN + secrets (DB, JWT, MinIO) + ports
docker compose up -d --build
```

- L'API est servie sous `/api` (base `/api/v1`, doc Swagger sur `/api/docs`) et la
  vitrine à la racine, derrière Caddy.
- Le dashboard de supervision est disponible sur `/api/v1/admin/dashboard` une
  fois `ADMIN_DASHBOARD_TOKEN` renseigné dans `deploy/.env`. Il inventorie les
  données et images ; son jeton ne doit être communiqué qu'aux administrateurs.
- **Ports** (configurables dans `.env`, défauts entre parenthèses) :
  `HTTP_PORT` (80) publie Caddy sur `127.0.0.1`. Utiliser le port `8088` avec
  le vhost nginx fourni, cf. `DEPLOYMENT.md`.
  `API_PORT` (3000) port interne de l'API ; et `DB_HOST_PORT`/`MINIO_HOST_PORT`/
  `MINIO_CONSOLE_HOST_PORT` (5432/9000/9001) publiés sur l'hôte **en dev seulement**.
- Le schéma SQL (`backend/db/schema.sql`) est appliqué **au premier démarrage**
  d'une base vide (volume `db-data`), suivi du seed du catalogue d'espèces
  (`backend/db/seed-species.sql`, idempotent) qui alimente l'autocomplétion.

## Déploiement automatisé (`deploy.sh`)

Le déploiement utilise GitHub CLI (`gh`, ou `gh.exe` depuis WSL) connecté au dépôt
avec accès en lecture aux actions et aux sources. Depuis la racine, contrôler la
version sans connexion au VPS avec `bash deploy/deploy.sh --check-version`.
Les tests hors ligne se lancent avec `bash deploy/test-play-version.sh`.

Depuis une machine de dev, `deploy/deploy.sh` pousse tout sur le VPS via SSH
(un seul prompt de mot de passe, multiplexing `sshpass`) :

```bash
cd deploy
./deploy.sh        # 1er lancement : crée .deployEnv (à remplir) puis s'arrête
```

Le script, de bout en bout :

1. **synchronise** (`rsync`) les sources `backend/`, `landing/` et `deploy/`
   vers le VPS (en excluant `node_modules/` et `dist/`) ;
2. **build la vitrine sur le VPS dans un conteneur** `node:22-alpine`
   (`npm ci && npm run build` → `landing/dist`, monté dans Caddy) ;
3. lance `docker compose up -d --build` côté serveur — ce qui **installe et
   compile le backend dans l'image** (npm ci + nest build) puis (re)démarre
   db + minio + api + proxy.

Prérequis : `sshpass` et `rsync` en local ; **Docker seul** sur le VPS (rien
n'est buildé en local — ni Node ni npm requis sur le poste, ce qui évite les
soucis de build sur un FS Windows monté dans WSL) ; et `deploy/.env` déjà
présent côté VPS (les secrets ne sont jamais copiés). La cible SSH est définie
dans `deploy/.deployEnv` (gitignoré).
- Le bucket MinIO est créé automatiquement par l'API au démarrage.

## Bootstrap serveur (`install-service.sh`)

À lancer **une seule fois** sur le VPS (dans `deploy/`) pour préparer l'hôte :

```bash
cd deploy
./install-service.sh
```

Il (1) installe Docker + le plugin compose si absents, (2) crée `.env` depuis
`.env.example` (à éditer puis relancer), et (3) installe une **unité systemd
`florapin`** qui pilote la stack (`docker compose`) : démarrage automatique au
boot et contrôle via `systemctl start|stop|restart florapin`.

Ensuite, les mises à jour se font depuis le poste de dev avec `deploy.sh`
(`docker compose up -d --build` ne recrée que les conteneurs modifiés — downtime
minimal, sans couper la base).

## Services & volumes

| Service | Rôle | Volume persistant |
|---------|------|-------------------|
| `db`    | PostgreSQL + PostGIS | `db-data` |
| `minio` | Stockage objet (images) | `minio-data` |
| `api`   | API NestJS (build local) | — |
| `proxy` | Caddy (TLS + reverse-proxy) | `caddy-data`, `caddy-config` |

## Exploitation

```bash
docker compose ps              # état
docker compose logs -f api     # logs API
docker compose pull && docker compose up -d --build   # mise à jour
docker compose down            # arrêt (les volumes sont conservés)
```

## Vitrine (site landing)

Le même domaine sert la **vitrine statique** (à la racine) et l'**API** (sous
`/api/*`) — voir `Caddyfile`. Caddy sert le build Astro monté depuis
`../landing/dist`.

```bash
# 1. Construire la vitrine (génère landing/dist)
npm --prefix ../landing ci
npm --prefix ../landing run build

# 2. (Re)démarrer le proxy pour servir le nouveau build
docker compose up -d proxy
```

- Vitrine : `https://<DOMAIN>/`
- API : `https://<DOMAIN>/api/v1` · Swagger : `https://<DOMAIN>/api/docs`
- DNS : un seul enregistrement A `<DOMAIN>` → IP du VPS (déjà requis pour l'API).
- `landing/dist` est gitignoré : il faut **builder sur le VPS** (ou copier le
  build) avant `up`. `astro.config.mjs` fixe `site: https://florapin.pattounecorp.ovh` — adapter
  si le domaine diffère (impacte les URLs Open Graph/canoniques).

> Alternatives sans VPS : Vercel/Netlify (déploiement Git + CDN) ou GitHub Pages
> (domaine custom + HTTPS). Dans ce cas, la vitrine est indépendante de cette
> stack et l'API garde son domaine.

### Distribution de l'app (bêta)

La vitrine **ne sert plus d'APK** : l'app se distribue uniquement par le **test
fermé Google Play**. Les deux liens du parcours d'inscription (groupe de testeurs
puis opt-in) vivent dans `landing/src/config.ts`.

- [Le sélecteur](play-version.sh) prend la dernière exécution réussie du
  [workflow Play](../.github/workflows/play-store.yml) portant le titre
  `Play <piste> completed <tag>`. La piste par défaut est `alpha`. Pour un
  changement de public, définir `PLAY_TRACK=beta` ou `PLAY_TRACK=production`
  dans l’environnement et adapter le parcours d’installation. La publication
  Alpha 1.26.0 a été vérifiée manuellement avant l’ajout de ce titre.
- Le script contrôle le nom et le code dans le fichier Gradle du **tag**.
  Une erreur GitHub ou une version non vérifiable arrête le déploiement avant
  SSH. Les manifestes du site et de l’API sont générés sur le VPS. Après
  migration, une divergence de l’API signale un échec sans annuler les étapes
  déjà effectuées. Vérifier les surcharges de version avant de relancer.
- Le statut `completed` indique l’envoi à Google. Si une validation ou une
  publication gérée reste en attente, attendre la disponibilité dans Play
  Console avant de déployer. Le contrôle automatique ne consulte pas la console.
- Passage au Play Store public (NODE-147) : remplacer le parcours en deux étapes
  par le badge officiel.

## Sauvegarde hors site

Le [service de sauvegarde chiffrée](backup/README.md) réunit PostgreSQL et
les objets MinIO dans un instantané Restic transmis à Google Drive. Il se
déploie séparément. `deploy.sh` ne l’installe pas et ne change pas sa configuration.
Vérifier le dernier instantané et sa restauration avant une migration risquée.

## Sécurité

- Secrets uniquement via `deploy/.env` (jamais commité).
- HTTPS assuré en façade (nginx hôte sur le déploiement de référence, ou Caddy en
  auto-HTTPS en standalone) ; l'API n'est jamais exposée en direct, tout passe par
  le proxy.
- Images servies via URLs MinIO présignées (jamais publiques).
