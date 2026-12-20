import { NotFoundException } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { getRepositoryToken } from '@nestjs/typeorm';
import { randomUUID } from 'crypto';

jest.mock('../storage/client-image-variants', () => ({
  validateClientImageVariants: jest.fn(async () => ({
    fullSha256: 'a'.repeat(64),
    thumbnailSha256: 'b'.repeat(64),
  })),
}));
import { StorageService } from '../storage/storage.service';
import { StubStorageService } from '../storage/stub-storage.service';
import { FlowerPhoto } from './flower-photo.entity';
import { FlowerPhotosService } from './flower-photos.service';
import { Flower } from './flower.entity';

class FakeFlowerRepo {
  store = new Map<string, Flower>();
  touched: { id: string; updatedAt: unknown }[] = [];
  seed(ownerId: string): Flower {
    const f = { id: randomUUID(), ownerId, imageKey: 'cover' } as Flower;
    this.store.set(f.id, f);
    return f;
  }
  async findOne(opts: { where: { id: string; ownerId: string } }) {
    const f = this.store.get(opts.where.id);
    return f && f.ownerId === opts.where.ownerId ? f : null;
  }
  async update(id: string, patch: Partial<Flower>) {
    const f = this.store.get(id);
    if (f) this.store.set(id, { ...f, ...patch });
  }
  createQueryBuilder() {
    let setPatch: Record<string, unknown> = {};
    let targetId = '';
    const qb = {
      update: () => qb,
      set: (patch: Record<string, unknown>) => {
        setPatch = patch;
        return qb;
      },
      where: (_expr: string, params: { id: string }) => {
        targetId = params.id;
        return qb;
      },
      execute: async () => {
        this.touched.push({ id: targetId, updatedAt: setPatch.updatedAt });
      },
    };
    return qb;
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
  async find(opts: {
    where: { flowerId: string };
    order?: { position: 'ASC' };
  }): Promise<FlowerPhoto[]> {
    const list = [...this.store.values()].filter(
      (p) => p.flowerId === opts.where.flowerId,
    );
    return opts.order ? list.sort((a, b) => a.position - b.position) : list;
  }
  async findOne(opts: { where: { id: string; flowerId: string } }) {
    const p = this.store.get(opts.where.id);
    return p && p.flowerId === opts.where.flowerId ? p : null;
  }
  async remove(obj: FlowerPhoto) {
    this.store.delete(obj.id);
    return obj;
  }
  async update(
    criteria: string | { flowerId: string },
    patch: Partial<FlowerPhoto>,
  ) {
    for (const [id, p] of this.store) {
      const match =
        typeof criteria === 'string'
          ? id === criteria
          : p.flowerId === criteria.flowerId;
      if (match) this.store.set(id, { ...p, ...patch });
    }
  }
}

const OWNER = 'owner-1';

describe('FlowerPhotosService', () => {
  let service: FlowerPhotosService;
  let flowers: FakeFlowerRepo;
  let photos: FakePhotoRepo;
  let deleteSpy: jest.SpyInstance;

  beforeEach(async () => {
    flowers = new FakeFlowerRepo();
    photos = new FakePhotoRepo();
    const moduleRef = await Test.createTestingModule({
      providers: [
        FlowerPhotosService,
        { provide: getRepositoryToken(Flower), useValue: flowers },
        { provide: getRepositoryToken(FlowerPhoto), useValue: photos },
        { provide: StorageService, useClass: StubStorageService },
      ],
    }).compile();
    service = moduleRef.get(FlowerPhotosService);
    deleteSpy = jest.spyOn(moduleRef.get(StorageService), 'delete');
  });

  it('ajoute une première photo (couverture) avec URL d’upload', async () => {
    const flower = flowers.seed(OWNER);
    const result = await service.add(OWNER, flower.id);

    expect(result.upload.method).toBe('PUT');
    expect(result.photo.isCover).toBe(true);
    expect(result.photo.position).toBe(0);
  });

  it('ajoute une seconde photo non-couverture, position incrémentée', async () => {
    const flower = flowers.seed(OWNER);
    await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);

    expect(second.photo.isCover).toBe(false);
    expect(second.photo.position).toBe(1);
  });

  it('signale un remplacement de photo secondaire dans le delta de la fleur avec CURRENT_TIMESTAMP', async () => {
    const flower = flowers.seed(OWNER);
    await service.add(OWNER, flower.id);
    const other = await service.add(OWNER, flower.id);
    flowers.touched = [];
    await service.uploadImage(OWNER, flower.id, other.photo.id, Buffer.from('a'), Buffer.from('b'));
    expect(flowers.touched).toHaveLength(1);
    expect(flowers.touched[0].id).toBe(flower.id);
    expect(typeof flowers.touched[0].updatedAt).toBe('function');
    expect((flowers.touched[0].updatedAt as () => string)()).toBe('CURRENT_TIMESTAMP');
    expect(flowers.store.get(flower.id)!.imageKey).toBe('cover');
  });

  it('utilise CURRENT_TIMESTAMP pour add, remove et reorder', async () => {
    const flower = flowers.seed(OWNER);
    const a = await service.add(OWNER, flower.id);
    const b = await service.add(OWNER, flower.id);
    await service.reorder(OWNER, flower.id, [b.photo.id, a.photo.id]);
    await service.remove(OWNER, flower.id, b.photo.id);

    expect(flowers.touched).toHaveLength(4);
    for (const entry of flowers.touched) {
      expect(entry.id).toBe(flower.id);
      expect(typeof entry.updatedAt).toBe('function');
      expect((entry.updatedAt as () => string)()).toBe('CURRENT_TIMESTAMP');
    }
  });

  it('change la couverture et met à jour image_key de la fleur', async () => {
    const flower = flowers.seed(OWNER);
    await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);

    const list = await service.setCover(OWNER, flower.id, second.photo.id);

    expect(list.find((p) => p.id === second.photo.id)?.isCover).toBe(true);
    expect(list.filter((p) => p.isCover)).toHaveLength(1);
    expect(flowers.store.get(flower.id)!.imageKey).toBe(
      photos.store.get(second.photo.id)!.imageKey,
    );
  });

  it('promeut une nouvelle couverture quand on supprime la couverture', async () => {
    const flower = flowers.seed(OWNER);
    const first = await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);

    await service.remove(OWNER, flower.id, first.photo.id);

    const list = await service.list(flower.id);
    expect(list).toHaveLength(1);
    expect(list[0].id).toBe(second.photo.id);
    expect(list[0].isCover).toBe(true);
  });

  it('réordonne les photos', async () => {
    const flower = flowers.seed(OWNER);
    const a = await service.add(OWNER, flower.id);
    const b = await service.add(OWNER, flower.id);

    const list = await service.reorder(OWNER, flower.id, [b.photo.id, a.photo.id]);

    expect(list.map((p) => p.id)).toEqual([b.photo.id, a.photo.id]);
    expect(list.map((p) => p.position)).toEqual([0, 1]);
  });

  it("refuse d'agir sur la fleur d'un autre propriétaire", async () => {
    const flower = flowers.seed(OWNER);
    await expect(service.add('autre', flower.id)).rejects.toBeInstanceOf(
      NotFoundException,
    );
  });

  it('diffère la suppression MinIO pour protéger les objets dédupliqués', async () => {
    const flower = flowers.seed(OWNER);
    // La première photo n'existe que pour créer le doublon de clé à protéger.
    await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);
    // Simule un réencodage : la photo à supprimer a une image + une miniature.
    const stored = photos.store.get(second.photo.id)!;
    stored.imageKey = 'flowers/o/img.webp';
    stored.thumbnailKey = 'flowers/o/thumb.webp';

    deleteSpy.mockClear();
    await service.remove(OWNER, flower.id, second.photo.id);

    expect(deleteSpy).not.toHaveBeenCalled();
  });

  it('stocke un ré-upload sous ses clés SHA-256 sans supprimer trop tôt', async () => {
    const flower = flowers.seed(OWNER);
    const added = await service.add(OWNER, flower.id);
    const stored = photos.store.get(added.photo.id)!;
    stored.imageKey = 'flowers/o/old.webp';
    stored.thumbnailKey = 'flowers/o/old-thumb.webp';

    deleteSpy.mockClear();
    await service.uploadImage(
      OWNER,
      flower.id,
      added.photo.id,
      Buffer.from('full'),
      Buffer.from('thumb'),
    );

    expect(deleteSpy).not.toHaveBeenCalled();
    expect(stored.imageKey).toContain('a'.repeat(64));
    expect(stored.thumbnailKey).toContain('b'.repeat(64));
  });

  it('setCover synchronise image_key ET thumbnail_key de la fleur', async () => {
    const flower = flowers.seed(OWNER);
    await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);
    const stored = photos.store.get(second.photo.id)!;
    stored.imageKey = 'flowers/o/cover.webp';
    stored.thumbnailKey = 'flowers/o/cover-thumb.webp';

    await service.setCover(OWNER, flower.id, second.photo.id);

    const f = flowers.store.get(flower.id)!;
    expect(f.imageKey).toBe('flowers/o/cover.webp');
    expect(f.thumbnailKey).toBe('flowers/o/cover-thumb.webp');
  });

  it('promeut la miniature de la nouvelle couverture après suppression', async () => {
    const flower = flowers.seed(OWNER);
    const first = await service.add(OWNER, flower.id);
    const second = await service.add(OWNER, flower.id);
    const promoted = photos.store.get(second.photo.id)!;
    promoted.imageKey = 'flowers/o/next.webp';
    promoted.thumbnailKey = 'flowers/o/next-thumb.webp';

    await service.remove(OWNER, flower.id, first.photo.id);

    const f = flowers.store.get(flower.id)!;
    expect(f.imageKey).toBe('flowers/o/next.webp');
    expect(f.thumbnailKey).toBe('flowers/o/next-thumb.webp');
  });
});
