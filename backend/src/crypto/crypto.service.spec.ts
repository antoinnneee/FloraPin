import {
  ConflictException,
  ForbiddenException,
  NotFoundException,
} from '@nestjs/common';
import { Album } from '../albums/album.entity';
import { Flower } from '../flowers/flower.entity';
import { Friendship } from '../friendships/friendship.entity';
import { GroupMember } from '../groups/group-member.entity';
import { Share } from '../shares/share.entity';
import { CryptoService } from './crypto.service';
import { FlowerKey } from './flower-key.entity';
import { UserKey } from './user-key.entity';

function matchesWhere<T extends object>(row: T, clause: unknown): boolean {
  if (!clause || typeof clause !== 'object') return true;
  if (Array.isArray(clause)) {
    return clause.some((c) => matchesWhere(row, c));
  }
  const rec = row as Record<string, unknown>;
  for (const [key, val] of Object.entries(clause as Record<string, unknown>)) {
    if (val && typeof val === 'object' && '_type' in val && 'value' in val) {
      const findOp = val as { _type: string; value: unknown[] };
      if (findOp._type === 'in') {
        if (!findOp.value.includes(rec[key])) return false;
        continue;
      }
    }
    if (rec[key] !== val) return false;
  }
  return true;
}

class InMemoryRepo<T extends object> {
  items: T[] = [];

  create(partial: Partial<T>): T {
    return { ...partial } as T;
  }

  async save(entity: T | T[]): Promise<T | T[]> {
    if (Array.isArray(entity)) {
      return Promise.all(entity.map((e) => this.saveOne(e)));
    }
    return this.saveOne(entity);
  }

  private async saveOne(entity: T): Promise<T> {
    const idx = this.items.findIndex((i) => i === entity);
    if (idx >= 0) {
      this.items[idx] = entity;
    } else {
      this.items.push(entity);
    }
    return entity;
  }

  async findOne(opts?: { where?: unknown }): Promise<T | null> {
    return this.items.find((r) => matchesWhere(r, opts?.where)) ?? null;
  }

  async find(opts?: { where?: unknown }): Promise<T[]> {
    return this.items.filter((r) => matchesWhere(r, opts?.where));
  }

  async delete(criteria: unknown): Promise<void> {
    this.items = this.items.filter((r) => !matchesWhere(r, criteria));
  }

  createQueryBuilder() {
    const chain = {
      innerJoinAndSelect: () => chain,
      where: () => chain,
      getMany: async () => [] as T[],
    };
    return chain;
  }
}

describe('CryptoService', () => {
  let service: CryptoService;
  let userKeys: InMemoryRepo<UserKey>;
  let flowerKeys: InMemoryRepo<FlowerKey>;
  let flowers: InMemoryRepo<Flower>;
  let friendships: InMemoryRepo<Friendship>;
  let shares: InMemoryRepo<Share>;
  let albums: InMemoryRepo<Album>;
  let groupMembers: InMemoryRepo<GroupMember>;

  const sampleVaultDto = {
    publicKey: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestkey000001',
    encryptedPrivateKeyByPassword: 'FPE1:pwd-cipher-blob',
    passwordSalt: 'c2FsdDEyMzQ1Njc4',
    passwordKdfIterations: 200_000,
    encryptedPrivateKeyByRecovery: 'FPE1:rec-cipher-blob',
    recoverySalt: 'cmVjMTIzNDU2Nzg=',
    recoveryKdfIterations: 200_000,
  };

  beforeEach(() => {
    userKeys = new InMemoryRepo<UserKey>();
    flowerKeys = new InMemoryRepo<FlowerKey>();
    flowers = new InMemoryRepo<Flower>();
    friendships = new InMemoryRepo<Friendship>();
    shares = new InMemoryRepo<Share>();
    albums = new InMemoryRepo<Album>();
    groupMembers = new InMemoryRepo<GroupMember>();

    service = new CryptoService(
      userKeys as never,
      flowerKeys as never,
      flowers as never,
      friendships as never,
      shares as never,
      albums as never,
      groupMembers as never,
    );
  });

  it('upsertVault rejette le doublon sans force, autorise force=true et met à jour le mot de passe', async () => {
    await expect(service.getVault('u-1')).rejects.toBeInstanceOf(
      NotFoundException,
    );

    await service.upsertVault('u-1', sampleVaultDto);
    await expect(
      service.upsertVault('u-1', sampleVaultDto),
    ).rejects.toBeInstanceOf(ConflictException);

    const updated = await service.upsertVault('u-1', {
      ...sampleVaultDto,
      force: true,
      publicKey: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAErotated000002',
    });
    expect(updated.publicKey).toContain('rotated');

    const pwdUpdated = await service.updateVaultPassword('u-1', {
      encryptedPrivateKeyByPassword: 'FPE1:new-pwd-cipher',
      passwordSalt: 'bmV3c2FsdDEyMzQ=',
      passwordKdfIterations: 200_000,
    });
    expect(pwdUpdated.encryptedPrivateKeyByPassword).toBe('FPE1:new-pwd-cipher');
  });

  it('lookupPublicKeys ne renvoie que les amis acceptés et soi-même, jamais les inconnus', async () => {
    await service.upsertVault('alice', sampleVaultDto);
    await service.upsertVault('bob', {
      ...sampleVaultDto,
      publicKey: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEbobpubkey0000',
    });
    await service.upsertVault('stranger', {
      ...sampleVaultDto,
      publicKey: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEstranger00000',
    });

    await friendships.save(
      friendships.create({
        id: 'fr-1',
        requesterId: 'alice',
        addresseeId: 'bob',
        status: 'accepted',
      }),
    );

    const visible = await service.lookupPublicKeys('alice', [
      'alice',
      'bob',
      'stranger',
    ]);
    expect(visible.map((k) => k.userId).sort()).toEqual(['alice', 'bob']);
  });

  it('upsertFlowerKeys refuse un non-propriétaire et pendingKeyGrants calcule les enveloppes manquantes', async () => {
    await service.upsertVault('alice', sampleVaultDto);
    await service.upsertVault('bob', {
      ...sampleVaultDto,
      publicKey: 'MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEbobpubkey0000',
    });
    await friendships.save(
      friendships.create({
        id: 'fr-1',
        requesterId: 'alice',
        addresseeId: 'bob',
        status: 'accepted',
      }),
    );
    await flowers.save(
      flowers.create({
        id: 'fl-1',
        ownerId: 'alice',
        visibility: 'friends',
        feedIncludeGps: false,
        needsIdentification: false,
        encryptionVersion: 1,
        encryptedGps: 'FPE1:gps',
      }),
    );
    await service.upsertOwnerKey(
      'fl-1',
      'alice',
      'W1:eph:owner-content',
      'W1:eph:owner-gps',
    );

    await expect(
      service.upsertFlowerKeys('bob', [
        {
          flowerId: 'fl-1',
          recipientUserId: 'bob',
          wrappedContentKey: 'W1:eph:bob',
        },
      ]),
    ).rejects.toBeInstanceOf(ForbiddenException);

    const pending = await service.pendingKeyGrants('alice');
    expect(pending).toHaveLength(1);
    expect(pending[0]).toMatchObject({
      flowerId: 'fl-1',
      recipientUserId: 'bob',
      includeGps: false,
      ownerWrappedContentKey: 'W1:eph:owner-content',
      ownerWrappedGpsKey: null,
    });

    await service.upsertFlowerKeys('alice', [
      {
        flowerId: 'fl-1',
        recipientUserId: 'bob',
        wrappedContentKey: 'W1:eph:bob-content',
      },
    ]);
    expect(await service.pendingKeyGrants('alice')).toEqual([]);
  });
});
