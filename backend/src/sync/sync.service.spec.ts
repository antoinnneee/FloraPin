import { Test } from '@nestjs/testing';
import { getRepositoryToken } from '@nestjs/typeorm';
import { randomUUID } from 'crypto';
import { QueryFailedError } from 'typeorm';
import { Flower } from '../flowers/flower.entity';
import { FlowerPhoto } from '../flowers/flower-photo.entity';
import { FlowersService } from '../flowers/flowers.service';
import { FlowerLike } from '../likes/flower-like.entity';
import { FlowerComment } from '../comments/flower-comment.entity';
import { SpeciesService } from '../species/species.service';
import { StorageService } from '../storage/storage.service';
import { StubStorageService } from '../storage/stub-storage.service';
import { SyncService } from './sync.service';

class FakeFlowerRepo {
  store = new Map<string, Flower>();

  async query() {
    return [{ cursor: new Date('2026-06-22T00:00:00Z') }];
  }

  create(obj: Partial<Flower>): Flower {
    return { ...obj } as Flower;
  }

  async save(obj: Flower): Promise<Flower> {
    if (!obj.id) obj.id = randomUUID();
    obj.createdAt ??= new Date();
    obj.updatedAt = new Date();
    this.store.set(obj.id, { ...obj });
    return obj;
  }

  // Filtre par owner ; ignore les opérateurs de date (suffisant pour le test).
  async find(opts: {
    where: { ownerId: string };
    withDeleted?: boolean;
  }): Promise<Flower[]> {
    if (opts.withDeleted) return [];
    return [...this.store.values()].filter(
      (f) => f.ownerId === opts.where.ownerId,
    );
  }

  // Lookup d'idempotence (owner, clientId) du push.
  async findOne(opts: {
    where: { ownerId: string; clientId?: string; id?: string };
  }): Promise<Flower | null> {
    return (
      [...this.store.values()].find(
        (f) =>
          f.ownerId === opts.where.ownerId &&
          (opts.where.clientId === undefined ||
            f.clientId === opts.where.clientId) &&
          (opts.where.id === undefined || f.id === opts.where.id),
      ) ?? null
    );
  }
}

class FakePhotoRepo {
  store = new Map<string, FlowerPhoto>();
  create(obj: Partial<FlowerPhoto>): FlowerPhoto {
    return { ...obj } as FlowerPhoto;
  }
  async save(obj: FlowerPhoto): Promise<FlowerPhoto> {
    if (!obj.id) obj.id = randomUUID();
    this.store.set(obj.id, { ...obj });
    return obj;
  }
  async find(opts: { where: { flowerId: string } }): Promise<FlowerPhoto[]> {
    return [...this.store.values()].filter(
      (p) => p.flowerId === opts.where.flowerId,
    );
  }
}

const OWNER = 'owner-1';

describe('SyncService', () => {
  let sync: SyncService;
  let repo: FakeFlowerRepo;

  beforeEach(async () => {
    repo = new FakeFlowerRepo();
    const moduleRef = await Test.createTestingModule({
      providers: [
        SyncService,
        FlowersService,
        { provide: getRepositoryToken(Flower), useValue: repo },
        { provide: getRepositoryToken(FlowerPhoto), useClass: FakePhotoRepo },
        {
          provide: getRepositoryToken(FlowerLike),
          useValue: { count: async () => 0, find: async () => [] },
        },
        {
          provide: getRepositoryToken(FlowerComment),
          useValue: {
            count: async () => 0,
            createQueryBuilder: () => ({
              select: () => ({
                addSelect: () => ({
                  where: () => ({
                    groupBy: () => ({ getRawMany: async () => [] }),
                  }),
                }),
              }),
            }),
          },
        },
        { provide: StorageService, useClass: StubStorageService },
        // FlowersService résout l'espèce au référentiel à l'écriture ; ces
        // suites ne testent pas ce rattachement, un double inerte suffit.
        {
          provide: SpeciesService,
          useValue: { resolveOrCreateByName: async () => null },
        },
      ],
    }).compile();
    sync = moduleRef.get(SyncService);
  });

  it('pousse un lot de captures et renvoie le mapping localId', async () => {
    const results = await sync.push(OWNER, [
      { localId: 'L1', takenAt: '2026-06-21T09:00:00Z' },
      {
        localId: 'L2',
        takenAt: '2026-06-21T09:05:00Z',
        latitude: 48.85,
        longitude: 2.29,
      },
    ]);

    expect(results.map((r) => r.localId)).toEqual(['L1', 'L2']);
    expect(results[0].upload.method).toBe('PUT');
    expect(results[1].flower.latitude).toBe(48.85);
    expect(repo.store.size).toBe(2);
  });

  it('est idempotent : re-pousser le même localId ne crée pas de doublon', async () => {
    const first = await sync.push(OWNER, [
      { localId: 'L1', takenAt: '2026-06-21T09:00:00Z' },
    ]);
    // Retry client (réponse précédente perdue) : même localId réémis.
    const retry = await sync.push(OWNER, [
      { localId: 'L1', takenAt: '2026-06-21T09:00:00Z' },
    ]);

    expect(repo.store.size).toBe(1);
    // Le mapping renvoyé pointe sur la même fleur serveur.
    expect(retry[0].localId).toBe('L1');
    expect(retry[0].flower.id).toBe(first[0].flower.id);
    // Une nouvelle URL d'upload est tout de même fournie (le binaire a pu
    // manquer au premier essai).
    expect(retry[0].upload.method).toBe('PUT');
  });

  it('isole deux anciennes captures du même compte avec le même numéro Room', async () => {
    const a = { localId: '1', takenAt: '2026-06-21T09:00:00Z' };
    const b = { ...a, takenAt: '2026-06-21T09:00:01Z' };
    const [first, second, retry] = await sync.push(OWNER, [a, b, b]);
    expect(first.flower.id).not.toBe(second.flower.id);
    expect(second.localId).toBe('1');
    expect(retry.flower.id).toBe(second.flower.id);
    expect(repo.store.size).toBe(2);
    expect((await sync.pull(OWNER)).flowers.map((f) => f.clientId)).toEqual(['1', '1']);
  });

  it('lit la borne SQL avant les deltas et inclut les égalités', async () => {
    const bound = jest.spyOn(repo, 'query');
    const find = jest.spyOn(repo, 'find');
    const since = new Date('2026-06-21T09:00:00Z');
    const result = await sync.pull(OWNER, since);
    expect(result.serverTime).toBe('2026-06-22T00:00:00.000Z');
    expect(bound.mock.invocationCallOrder[0]).toBeLessThan(find.mock.invocationCallOrder[0]);
    const inclusive = { type: 'moreThanOrEqual', value: since };
    expect(find.mock.calls[0][0].where).toMatchObject({ updatedAt: inclusive });
    expect(find.mock.calls[1][0].where).toMatchObject({ deletedAt: inclusive });
  });

  it('ne bloque pas un lot push si une capture est déjà soft-deleted côté serveur', async () => {
    const deletedId = randomUUID();
    repo.store.set(deletedId, {
      id: deletedId,
      ownerId: OWNER,
      clientId: 'deleted-client-id',
      imageKey: 'flowers/owner-1/deleted.webp',
      takenAt: new Date('2026-06-21T09:00:00Z'),
      deletedAt: new Date('2026-06-21T10:00:00Z'),
      createdAt: new Date('2026-06-21T09:00:00Z'),
      updatedAt: new Date('2026-06-21T10:00:00Z'),
    } as Flower);

    const results = await sync.push(OWNER, [
      { localId: 'before', takenAt: '2026-06-21T09:01:00Z' },
      { localId: 'deleted-client-id', takenAt: '2026-06-21T09:00:00Z' },
      { localId: 'after', takenAt: '2026-06-21T09:02:00Z' },
    ]);

    expect(results.map((r) => r.localId)).toEqual([
      'before',
      'deleted-client-id',
      'after',
    ]);
    expect(results[0].deleted).toBeUndefined();
    expect(results[1].deleted).toBe(true);
    expect(results[1].flower.id).toBe(deletedId);
    expect(results[2].deleted).toBeUndefined();
    expect(repo.store.size).toBe(3);
  });

  it('gère une violation unique 23505 (race TOCTOU) de manière idempotente', async () => {
    const existingId = randomUUID();
    const existing = {
      id: existingId,
      ownerId: OWNER,
      clientId: 'race-id',
      imageKey: 'flowers/owner-1/existing.webp',
      takenAt: new Date('2026-06-21T09:00:00Z'),
      createdAt: new Date('2026-06-21T09:00:00Z'),
      updatedAt: new Date('2026-06-21T09:00:00Z'),
    } as Flower;
    const findOneSpy = jest
      .spyOn(repo, 'findOne')
      .mockResolvedValueOnce(null)
      .mockResolvedValueOnce(existing);
    const saveSpy = jest.spyOn(repo, 'save').mockRejectedValueOnce(
      new QueryFailedError(
        'INSERT INTO flowers',
        [],
        Object.assign(new Error('duplicate key value violates unique constraint'), {
          code: '23505',
        }),
      ),
    );

    const results = await sync.push(OWNER, [
      { localId: 'race-id', takenAt: '2026-06-21T09:00:00Z' },
    ]);

    expect(findOneSpy).toHaveBeenCalledTimes(2);
    expect(saveSpy).toHaveBeenCalledTimes(1);
    expect(results).toHaveLength(1);
    expect(results[0].flower.id).toBe(existingId);
    expect(results[0].localId).toBe('race-id');
  });

  it('tire toutes les fleurs au premier pull (sans since)', async () => {
    await sync.push(OWNER, [{ localId: 'L1', takenAt: '2026-06-21T09:00:00Z' }]);

    const result = await sync.pull(OWNER);
    expect(result.flowers).toHaveLength(1);
    expect(result.flowers[0].clientId).toBe('L1');
    expect(result.deletedIds).toEqual([]);
    expect(typeof result.serverTime).toBe('string');
  });
});
