import { INestApplication, ValidationPipe } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { readFileSync } from 'fs';
import { join } from 'path';
import { Client } from 'pg';
import request from 'supertest';
import {
  GenericContainer,
  StartedTestContainer,
  Wait,
} from 'testcontainers';
import { AppModule } from '../src/app.module';
import { StorageService } from '../src/storage/storage.service';

/**
 * Tests e2e contre une vraie infra (Postgres/PostGIS + MinIO via Testcontainers).
 *
 * Nécessite un démon Docker accessible au runner. Lancer avec `npm run test:e2e`.
 * Couvre : auth (register/login/refresh), upload présigné, listing & requête de
 * sync, et partage avec masquage du GPS.
 */
jest.setTimeout(180_000);

describe('FloraPin API (e2e)', () => {
  let app: INestApplication;
  let postgres: StartedTestContainer;
  let minio: StartedTestContainer;

  beforeAll(async () => {
    postgres = await new GenericContainer('postgis/postgis:16-3.4')
      .withEnvironment({
        POSTGRES_USER: 'florapin',
        POSTGRES_PASSWORD: 'test',
        POSTGRES_DB: 'florapin',
      })
      .withExposedPorts(5432)
      .withWaitStrategy(
        Wait.forLogMessage(
          /database system is ready to accept connections/,
          2,
        ),
      )
      .start();

    minio = await new GenericContainer(
      'public.ecr.aws/y9w4h2u9/minio@sha256:14cea493d9a34af32f524e538b8346cf79f3321eff8e708c1e2960462bd8936e',
    )
      .withEnvironment({
        MINIO_ROOT_USER: 'florapin',
        MINIO_ROOT_PASSWORD: 'florapin-secret',
      })
      .withCommand(['server', '/data'])
      .withExposedPorts(9000)
      .withWaitStrategy(
        Wait.forHttp('/minio/health/ready', 9000).forStatusCode(200),
      )
      .start();

    // Applique le schéma de référence à la base fraîche.
    const client = new Client({
      host: postgres.getHost(),
      port: postgres.getMappedPort(5432),
      user: 'florapin',
      password: 'test',
      database: 'florapin',
    });
    await client.connect();
    await client.query(
      readFileSync(join(__dirname, '..', 'db', 'schema.sql'), 'utf8'),
    );
    await client.end();

    Object.assign(process.env, {
      DATABASE_HOST: postgres.getHost(),
      DATABASE_PORT: String(postgres.getMappedPort(5432)),
      DATABASE_USER: 'florapin',
      DATABASE_PASSWORD: 'test',
      DATABASE_NAME: 'florapin',
      JWT_ACCESS_SECRET: 'test-access-secret',
      JWT_REFRESH_SECRET: 'test-refresh-secret',
      JWT_ACCESS_TTL: '900s',
      JWT_REFRESH_TTL: '30d',
      STORAGE_DRIVER: 'minio',
      MINIO_ENDPOINT: minio.getHost(),
      MINIO_PORT: String(minio.getMappedPort(9000)),
      MINIO_USE_SSL: 'false',
      MINIO_ACCESS_KEY: 'florapin',
      MINIO_SECRET_KEY: 'florapin-secret',
      MINIO_BUCKET: 'florapin',
      PUSH_DRIVER: 'stub',
      // Neutralise le rate limiting pour les tests fonctionnels : ils enchaînent
      // plusieurs inscriptions depuis la même IP (localhost) et dépasseraient
      // sinon la limite anti-spam de /auth/register (3/min). Le throttler lit ce
      // flag via `skipIf`. Les seuils restent actifs en prod ; on ne teste pas le
      // throttler ici.
      DISABLE_THROTTLE: 'true',
    });

    const moduleRef = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = moduleRef.createNestApplication();
    app.setGlobalPrefix('api/v1');
    app.useGlobalPipes(
      new ValidationPipe({
        whitelist: true,
        forbidNonWhitelisted: true,
        transform: true,
      }),
    );
    await app.init();
  });

  afterAll(async () => {
    await app?.close();
    await postgres?.stop();
    await minio?.stop();
  });

  const api = () => request(app.getHttpServer());

  /** Inscrit un utilisateur et renvoie ses jetons + son id. */
  async function register(email: string) {
    const res = await api()
      .post('/api/v1/auth/register')
      .send({ email, password: 'password123', displayName: email.split('@')[0] })
      .expect(201);
    expect(res.body.accessToken).toBeDefined();
    return {
      id: res.body.user.id as string,
      email,
      access: res.body.accessToken as string,
      refresh: res.body.refreshToken as string,
    };
  }

  it('auth : register, login et refresh', async () => {
    const email = 'alice@example.com';
    const created = await register(email);

    const login = await api()
      .post('/api/v1/auth/login')
      .send({ email, password: 'password123' })
      .expect(200);
    expect(login.body.user.id).toBe(created.id);

    const refreshed = await api()
      .post('/api/v1/auth/refresh')
      .send({ refreshToken: login.body.refreshToken })
      .expect(200);
    expect(refreshed.body.accessToken).toBeDefined();
  });

  it('diagnostics : un utilisateur connecté peut envoyer ses journaux', async () => {
    const created = await register('diagnostics@example.com');
    const report = {
      appVersion: '1.20.0',
      versionCode: 35,
      deviceModel: 'Google Pixel',
      androidVersion: '15 (API 35)',
      locale: 'fr-FR',
      syncStatus: 'ERROR',
      syncError: 'timeout',
      message: 'La synchronisation reste bloquée.',
      logs: '07-24 W/FloraPin: timeout',
    };

    await api().post('/api/v1/diagnostics/logs').send(report).expect(401);
    const response = await api()
      .post('/api/v1/diagnostics/logs')
      .set('Authorization', `Bearer ${created.access}`)
      .send(report)
      .expect(201);
    expect(response.body.id).toBeDefined();
    expect(response.body.createdAt).toBeDefined();
  });

  it('auth : change-password vérifie l’ancien mdp, garde la session et coupe les autres', async () => {
    const email = 'pat@example.com';
    const created = await register(email);
    // Seconde session (autre appareil).
    const other = await api()
      .post('/api/v1/auth/login')
      .send({ email, password: 'password123' })
      .expect(200);

    // Ancien mot de passe erroné → 401.
    await api()
      .post('/api/v1/auth/change-password')
      .set('Authorization', `Bearer ${created.access}`)
      .send({ oldPassword: 'wrong-pass', newPassword: 'nouveauPass1' })
      .expect(401);

    // Changement réussi → nouvelle paire de jetons.
    const changed = await api()
      .post('/api/v1/auth/change-password')
      .set('Authorization', `Bearer ${created.access}`)
      .send({ oldPassword: 'password123', newPassword: 'nouveauPass1' })
      .expect(200);
    expect(changed.body.accessToken).toBeDefined();
    expect(changed.body.refreshToken).toBeDefined();

    // La session réémise fonctionne, l'ancienne et l'autre appareil sont coupés.
    await api()
      .post('/api/v1/auth/refresh')
      .send({ refreshToken: changed.body.refreshToken })
      .expect(200);
    await api()
      .post('/api/v1/auth/refresh')
      .send({ refreshToken: created.refresh })
      .expect(401);
    await api()
      .post('/api/v1/auth/refresh')
      .send({ refreshToken: other.body.refreshToken })
      .expect(401);

    // Le nouveau mot de passe est requis désormais.
    await api()
      .post('/api/v1/auth/login')
      .send({ email, password: 'password123' })
      .expect(401);
    await api()
      .post('/api/v1/auth/login')
      .send({ email, password: 'nouveauPass1' })
      .expect(200);
  });

  it('flowers : création (upload présigné), listing et URL image', async () => {
    const { access } = await register('bob@example.com');

    const create = await api()
      .post('/api/v1/flowers')
      .set('Authorization', `Bearer ${access}`)
      .send({
        takenAt: '2026-06-21T09:00:00.000Z',
        latitude: 48.8584,
        longitude: 2.2945,
        accuracyM: 5,
        notes: 'tour eiffel',
        species: 'Rosa',
        tags: ['paris'],
      })
      .expect(201);
    expect(create.body.flower.id).toBeDefined();
    const uploadUrl = create.body.upload.url as string;
    const photo = 'photo de test';
    const upload = await fetch(uploadUrl, {
      method: 'PUT',
      headers: { 'Content-Type': 'image/jpeg' },
      body: photo,
    });
    expect(upload.status).toBe(200);

    const flowerId = create.body.flower.id as string;

    const list = await api()
      .get('/api/v1/flowers')
      .set('Authorization', `Bearer ${access}`)
      .expect(200);
    expect(list.body.map((f: { id: string }) => f.id)).toContain(flowerId);

    const imageUrl = await api()
      .get(`/api/v1/flowers/${flowerId}/image-url`)
      .set('Authorization', `Bearer ${access}`)
      .expect(200);
    const download = await fetch(imageUrl.body.imageUrl as string);
    expect(download.status).toBe(200);
    expect(await download.text()).toBe(photo);
  });

  it('stockage : écrit, lit, liste et supprime un objet dans MinIO', async () => {
    const storage = app.get(StorageService);
    const key = 'tests/stockage/objet.txt';
    const body = Buffer.from('objet de test');

    await storage.putObject(key, body, 'text/plain');
    expect(await storage.getObject(key)).toEqual(body);
    expect(await storage.list('tests/')).toEqual([
      { key, lastModified: expect.any(Date) },
    ]);

    await storage.delete(key);
    expect(await storage.list('tests/')).toEqual([]);
  });

  it('sync : pull renvoie les fleurs de l’utilisateur', async () => {
    const { access } = await register('carol@example.com');
    await api()
      .post('/api/v1/flowers')
      .set('Authorization', `Bearer ${access}`)
      .send({ takenAt: '2026-06-21T10:00:00.000Z' })
      .expect(201);

    const pull = await api()
      .get('/api/v1/sync')
      .set('Authorization', `Bearer ${access}`)
      .expect(200);
    expect(pull.body.flowers.length).toBeGreaterThanOrEqual(1);
    expect(pull.body.serverTime).toBeDefined();
  });

  it('sync : retrouve une écriture validée après le premier delta', async () => {
    const { access } = await register('delta@example.com');
    const flowerId = await createFlower(access, '2026-06-21T11:00:00Z');
    const pull = (since?: string) =>
      api().get('/api/v1/sync').query(since ? { since } : {})
        .set('Authorization', `Bearer ${access}`).expect(200);
    const writer = new Client({
      host: postgres.getHost(), port: postgres.getMappedPort(5432),
      database: 'florapin', user: 'florapin', password: 'test',
    });
    await writer.connect();
    try {
      await writer.query('BEGIN');
      await writer.query(
        'UPDATE flowers SET notes = $1, updated_at = CURRENT_TIMESTAMP WHERE id = $2',
        ['modification concurrente', flowerId],
      );
      const before = await pull();
      expect(before.body.flowers[0].notes).not.toBe('modification concurrente');
      await writer.query('COMMIT');
      const after = await pull(before.body.serverTime);
      expect(after.body.flowers).toEqual([
        expect.objectContaining({ id: flowerId, notes: 'modification concurrente' }),
      ]);
    } finally {
      await writer.end();
    }
  });

  it('partage : un ami voit la fleur, GPS masqué', async () => {
    const owner = await register('dan@example.com');
    const friend = await register('erin@example.com');

    await api()
      .post('/api/v1/flowers')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({
        takenAt: '2026-06-21T11:00:00.000Z',
        latitude: 45.0,
        longitude: 1.0,
      })
      .expect(201);

    // Demande d'ami acceptée.
    const reqRes = await api()
      .post('/api/v1/friendships')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ email: friend.email })
      .expect(201);
    await api()
      .post(`/api/v1/friendships/${reqRes.body.id}/accept`)
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(200);

    // Partage de toutes mes fleurs sans GPS.
    await api()
      .post('/api/v1/shares')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ friendId: friend.id, scope: 'all', includeGps: false })
      .expect(201);

    const shared = await api()
      .get('/api/v1/shared')
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(200);
    expect(shared.body.length).toBeGreaterThanOrEqual(1);
    expect(shared.body[0].latitude).toBeNull();
  });

  it('partage réseau : les amis présents ET futurs voient la fleur', async () => {
    const owner = await register('frank@example.com');
    const early = await register('grace@example.com');
    const later = await register('heidi@example.com');

    await api()
      .post('/api/v1/flowers')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ takenAt: '2026-06-22T11:00:00.000Z', latitude: 45.0, longitude: 1.0 })
      .expect(201);

    // Amitié établie AVANT le partage.
    await befriend(owner, early);

    // Un seul partage réseau (audience='all_friends'), pas un par ami.
    const res = await api()
      .post('/api/v1/shares/all-friends')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ scope: 'all', includeGps: true })
      .expect(201);
    expect(res.body.id).toBeDefined();
    expect(res.body.audience).toBe('all_friends');
    expect(res.body.sharedWith).toBeNull();

    // L'ami présent au moment du partage voit la fleur.
    const earlyShared = await api()
      .get('/api/v1/shared')
      .set('Authorization', `Bearer ${early.access}`)
      .expect(200);
    expect(earlyShared.body.length).toBeGreaterThanOrEqual(1);

    // Amitié établie APRÈS le partage : l'ami doit tout de même voir la fleur.
    await befriend(owner, later);
    const laterShared = await api()
      .get('/api/v1/shared')
      .set('Authorization', `Bearer ${later.access}`)
      .expect(200);
    expect(laterShared.body.length).toBeGreaterThanOrEqual(1);
  });

  it('feed : pagination keyset descendante avec curseur `before`', async () => {
    const owner = await register('ivan@example.com');
    const viewer = await register('judy@example.com');
    await befriend(owner, viewer);

    // Trois fleurs diffusées au réseau, dates croissantes.
    const isos = [
      '2026-06-20T08:00:00.000Z',
      '2026-06-21T08:00:00.000Z',
      '2026-06-22T08:00:00.000Z',
    ];
    for (const takenAt of isos) {
      await api()
        .post('/api/v1/flowers')
        .set('Authorization', `Bearer ${owner.access}`)
        .send({ takenAt, visibility: 'friends', feedIncludeGps: true })
        .expect(201);
    }

    // Page 1 : les 2 plus récentes (tri date DESC).
    const page1 = await api()
      .get('/api/v1/feed?limit=2')
      .set('Authorization', `Bearer ${viewer.access}`)
      .expect(200);
    expect(page1.body).toHaveLength(2);
    const last = page1.body[1];

    // Page 2 : curseur = dernière fleur de la page 1 → la 3e, plus ancienne.
    const cursor = `${last.createdAt}_${last.id}`;
    const page2 = await api()
      .get(`/api/v1/feed?limit=2&before=${encodeURIComponent(cursor)}`)
      .set('Authorization', `Bearer ${viewer.access}`)
      .expect(200);
    expect(page2.body).toHaveLength(1);
    // Aucun chevauchement entre les deux pages.
    const ids1 = page1.body.map((f: { id: string }) => f.id);
    expect(ids1).not.toContain(page2.body[0].id);

    // `before` est incompatible avec le tri par cœurs.
    await api()
      .get(`/api/v1/feed?sort=likes&before=${encodeURIComponent(cursor)}`)
      .set('Authorization', `Bearer ${viewer.access}`)
      .expect(400);
  });

  /** Crée une fleur pour [access] et renvoie son id. */
  async function createFlower(access: string, takenAt: string): Promise<string> {
    const res = await api()
      .post('/api/v1/flowers')
      .set('Authorization', `Bearer ${access}`)
      .send({ takenAt })
      .expect(201);
    return res.body.flower.id as string;
  }

  it('groupes : album collaboratif — invitation, acceptation, contribution du membre', async () => {
    const owner = await register('kate@example.com');
    const friend = await register('leo@example.com');
    const stranger = await register('mona@example.com');
    await befriend(owner, friend);

    // Créer l'album crée le groupe (décision n°1).
    const created = await api()
      .post('/api/v1/albums')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ name: 'Balade en forêt', collaborative: true })
      .expect(201);
    const albumId = created.body.id as string;
    const groupId = created.body.groupId as string;
    expect(groupId).toBeTruthy();
    expect(created.body.permissionMode).toBe('open');

    // Inviter un NON-ami est refusé.
    await api()
      .post(`/api/v1/groups/${groupId}/members`)
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ userId: stranger.id })
      .expect(403);

    // Inviter l'ami : OK, puis acceptation.
    await api()
      .post(`/api/v1/groups/${groupId}/members`)
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ userId: friend.id })
      .expect(201);
    await api()
      .post(`/api/v1/groups/${groupId}/accept`)
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(201);

    // Le membre voit l'album collaboratif dans SA liste.
    const friendAlbums = await api()
      .get('/api/v1/albums')
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(200);
    expect(friendAlbums.body.map((a: { id: string }) => a.id)).toContain(albumId);

    // En mode ouvert, le membre contribue avec SA propre fleur.
    const friendFlower = await createFlower(friend.access, '2026-06-23T09:00:00.000Z');
    const withFlower = await api()
      .post(`/api/v1/albums/${albumId}/flowers`)
      .set('Authorization', `Bearer ${friend.access}`)
      .send({ flowerId: friendFlower })
      .expect(201);
    expect(withFlower.body.flowerIds).toContain(friendFlower);

    // Un étranger au groupe n'a pas accès à l'album (404, on ne le révèle pas).
    await api()
      .get(`/api/v1/albums/${albumId}`)
      .set('Authorization', `Bearer ${stranger.access}`)
      .expect(404);
  });

  it('groupes : matrice de droits open vs restricted', async () => {
    const owner = await register('nora@example.com');
    const friend = await register('omar@example.com');
    await befriend(owner, friend);

    const created = await api()
      .post('/api/v1/albums')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ name: 'Sélection', collaborative: true })
      .expect(201);
    const albumId = created.body.id as string;
    const groupId = created.body.groupId as string;

    await api()
      .post(`/api/v1/groups/${groupId}/members`)
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ userId: friend.id })
      .expect(201);
    await api()
      .post(`/api/v1/groups/${groupId}/accept`)
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(201);

    // Passage en mode restreint sans droits accordés.
    await api()
      .patch(`/api/v1/albums/${albumId}/permissions`)
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ mode: 'restricted', entries: [] })
      .expect(200);

    // Le membre voit encore l'album mais ne peut plus éditer.
    const seen = await api()
      .get(`/api/v1/albums/${albumId}`)
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(200);
    expect(seen.body.canEdit).toBe(false);

    const flower1 = await createFlower(friend.access, '2026-06-24T09:00:00.000Z');
    await api()
      .post(`/api/v1/albums/${albumId}/flowers`)
      .set('Authorization', `Bearer ${friend.access}`)
      .send({ flowerId: flower1 })
      .expect(403);

    // Un membre ne peut pas s'auto-attribuer les droits.
    await api()
      .patch(`/api/v1/albums/${albumId}/permissions`)
      .set('Authorization', `Bearer ${friend.access}`)
      .send({ mode: 'restricted', entries: [{ userId: friend.id, canEdit: true }] })
      .expect(403);

    // Le propriétaire accorde le droit d'édition au membre.
    await api()
      .patch(`/api/v1/albums/${albumId}/permissions`)
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ mode: 'restricted', entries: [{ userId: friend.id, canEdit: true }] })
      .expect(200);

    // Désormais le membre peut contribuer.
    const withFlower = await api()
      .post(`/api/v1/albums/${albumId}/flowers`)
      .set('Authorization', `Bearer ${friend.access}`)
      .send({ flowerId: flower1 })
      .expect(201);
    expect(withFlower.body.flowerIds).toContain(flower1);
  });

  /** Crée une amitié acceptée entre [owner] et [friend]. */
  async function befriend(
    owner: { access: string },
    friend: { id: string; email: string; access: string },
  ): Promise<void> {
    const reqRes = await api()
      .post('/api/v1/friendships')
      .set('Authorization', `Bearer ${owner.access}`)
      .send({ email: friend.email })
      .expect(201);
    await api()
      .post(`/api/v1/friendships/${reqRes.body.id}/accept`)
      .set('Authorization', `Bearer ${friend.access}`)
      .expect(200);
  }
});
