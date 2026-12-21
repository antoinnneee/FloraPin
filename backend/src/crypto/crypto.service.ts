import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { In, Repository } from 'typeorm';
import { Album } from '../albums/album.entity';
import { Flower } from '../flowers/flower.entity';
import { Friendship } from '../friendships/friendship.entity';
import { GroupMember } from '../groups/group-member.entity';
import { Share } from '../shares/share.entity';
import {
  FlowerKeyGrantDto,
  UpdateVaultPasswordDto,
  UpsertVaultDto,
} from './dto/crypto.dto';
import { FlowerKey } from './flower-key.entity';
import { UserKey } from './user-key.entity';

export interface VaultResponse {
  userId: string;
  keyVersion: number;
  publicKey: string;
  encryptedPrivateKeyByPassword: string;
  passwordSalt: string;
  passwordKdfIterations: number;
  encryptedPrivateKeyByRecovery: string;
  recoverySalt: string;
  recoveryKdfIterations: number;
}

export interface PublicKeyEntry {
  userId: string;
  publicKey: string;
  keyVersion: number;
}

export interface PendingKeyGrant {
  flowerId: string;
  recipientUserId: string;
  recipientPublicKey: string;
  includeGps: boolean;
  ownerWrappedContentKey: string;
  ownerWrappedGpsKey: string | null;
}

const MAX_PENDING_GRANTS = 200;

@Injectable()
export class CryptoService {
  constructor(
    @InjectRepository(UserKey)
    private readonly userKeys: Repository<UserKey>,
    @InjectRepository(FlowerKey)
    private readonly flowerKeys: Repository<FlowerKey>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    @InjectRepository(Friendship)
    private readonly friendships: Repository<Friendship>,
    @InjectRepository(Share)
    private readonly shares: Repository<Share>,
    @InjectRepository(Album)
    private readonly albums: Repository<Album>,
    @InjectRepository(GroupMember)
    private readonly groupMembers: Repository<GroupMember>,
  ) {}

  async getVault(userId: string): Promise<VaultResponse> {
    const vault = await this.userKeys.findOne({ where: { userId } });
    if (!vault) {
      throw new NotFoundException('Coffre E2EE non initialisé.');
    }
    return toVaultResponse(vault);
  }

  async upsertVault(
    userId: string,
    dto: UpsertVaultDto,
  ): Promise<VaultResponse> {
    const existing = await this.userKeys.findOne({ where: { userId } });
    if (existing && !dto.force) {
      throw new ConflictException('Le coffre E2EE existe déjà.');
    }
    const entity = this.userKeys.create({
      userId,
      keyVersion: dto.keyVersion ?? 1,
      publicKey: dto.publicKey,
      encryptedPrivateKeyByPassword: dto.encryptedPrivateKeyByPassword,
      passwordSalt: dto.passwordSalt,
      passwordKdfIterations: dto.passwordKdfIterations,
      encryptedPrivateKeyByRecovery: dto.encryptedPrivateKeyByRecovery,
      recoverySalt: dto.recoverySalt,
      recoveryKdfIterations: dto.recoveryKdfIterations,
    });
    const saved = await this.userKeys.save(entity);
    return toVaultResponse(saved);
  }

  async updateVaultPassword(
    userId: string,
    dto: UpdateVaultPasswordDto,
  ): Promise<VaultResponse> {
    const existing = await this.userKeys.findOne({ where: { userId } });
    if (!existing) {
      throw new NotFoundException('Coffre E2EE non initialisé.');
    }
    existing.encryptedPrivateKeyByPassword = dto.encryptedPrivateKeyByPassword;
    existing.passwordSalt = dto.passwordSalt;
    existing.passwordKdfIterations = dto.passwordKdfIterations;
    const saved = await this.userKeys.save(existing);
    return toVaultResponse(saved);
  }

  /**
   * Renvoie les clés publiques des utilisateurs autorisés : soi-même, ses
   * amis acceptés ou co-membres d'un groupe accepté (jamais d'inconnus).
   */
  async lookupPublicKeys(
    callerId: string,
    requestedIds: string[],
  ): Promise<PublicKeyEntry[]> {
    const uniqueIds = [...new Set(requestedIds)];
    if (uniqueIds.length === 0) return [];

    const allowedIds = await this.visiblePeerIds(callerId);
    allowedIds.add(callerId);

    const allowedRequested = uniqueIds.filter((id) => allowedIds.has(id));
    if (allowedRequested.length === 0) return [];

    const rows = await this.userKeys.find({
      where: { userId: In(allowedRequested) },
    });
    return rows.map((row) => ({
      userId: row.userId,
      publicKey: row.publicKey,
      keyVersion: row.keyVersion,
    }));
  }

  /** Enregistre ou met à jour les enveloppes E2EE pour des fleurs appartenant à [ownerId]. */
  async upsertFlowerKeys(
    ownerId: string,
    grants: FlowerKeyGrantDto[],
  ): Promise<{ saved: number }> {
    if (grants.length === 0) return { saved: 0 };

    const flowerIds = [...new Set(grants.map((g) => g.flowerId))];
    const owned = await this.flowers.find({
      where: { id: In(flowerIds), ownerId },
      select: { id: true },
    });
    const ownedSet = new Set(owned.map((f) => f.id));
    for (const id of flowerIds) {
      if (!ownedSet.has(id)) {
        throw new ForbiddenException(
          'Vous ne pouvez distribuer des clés que pour vos propres fleurs.',
        );
      }
    }

    const recipientIds = [...new Set(grants.map((g) => g.recipientUserId))];
    const knownKeys = await this.userKeys.find({
      where: { userId: In(recipientIds) },
      select: { userId: true },
    });
    const knownSet = new Set(knownKeys.map((k) => k.userId));
    for (const recipientId of recipientIds) {
      if (!knownSet.has(recipientId)) {
        throw new BadRequestException(
          'Destinataire introuvable ou dépourvu de clé publique.',
        );
      }
    }

    const entities = grants.map((g) =>
      this.flowerKeys.create({
        flowerId: g.flowerId,
        recipientUserId: g.recipientUserId,
        wrappedContentKey: g.wrappedContentKey,
        wrappedGpsKey: g.wrappedGpsKey ?? null,
        keyVersion: g.keyVersion ?? 1,
      }),
    );
    await this.flowerKeys.save(entities);
    return { saved: entities.length };
  }

  async upsertOwnerKey(
    flowerId: string,
    ownerId: string,
    wrappedContentKey: string,
    wrappedGpsKey?: string | null,
  ): Promise<void> {
    await this.flowerKeys.save(
      this.flowerKeys.create({
        flowerId,
        recipientUserId: ownerId,
        wrappedContentKey,
        wrappedGpsKey: wrappedGpsKey ?? null,
        keyVersion: 1,
      }),
    );
  }

  /**
   * Met à jour uniquement la clé GPS du propriétaire (ajout/suppression GPS
   * après création), sans écraser `wrappedContentKey`.
   */
  async updateOwnerGpsKey(
    flowerId: string,
    ownerId: string,
    wrappedGpsKey: string | null,
  ): Promise<void> {
    const existing = await this.flowerKeys.findOne({
      where: { flowerId, recipientUserId: ownerId },
    });
    if (!existing) return;
    existing.wrappedGpsKey = wrappedGpsKey;
    await this.flowerKeys.save(existing);
  }

  async getKeysForViewer(
    flowerIds: string[],
    viewerId: string,
  ): Promise<Map<string, FlowerKey>> {
    const map = new Map<string, FlowerKey>();
    if (flowerIds.length === 0) return map;
    const rows = await this.flowerKeys.find({
      where: { flowerId: In(flowerIds), recipientUserId: viewerId },
    });
    for (const row of rows) {
      map.set(row.flowerId, row);
    }
    return map;
  }

  async getKeyForViewer(
    flowerId: string,
    viewerId: string,
  ): Promise<FlowerKey | null> {
    return this.flowerKeys.findOne({
      where: { flowerId, recipientUserId: viewerId },
    });
  }

  /** Supprime toutes les clés de fleurs échangées entre deux utilisateurs. */
  async revokeKeysBetween(userA: string, userB: string): Promise<void> {
    const [flowersA, flowersB] = await Promise.all([
      this.flowers.find({ where: { ownerId: userA }, select: { id: true }, withDeleted: true }),
      this.flowers.find({ where: { ownerId: userB }, select: { id: true }, withDeleted: true }),
    ]);
    const idsA = flowersA.map((f) => f.id);
    const idsB = flowersB.map((f) => f.id);
    if (idsA.length > 0) {
      await this.flowerKeys.delete({
        flowerId: In(idsA),
        recipientUserId: userB,
      });
    }
    if (idsB.length > 0) {
      await this.flowerKeys.delete({
        flowerId: In(idsB),
        recipientUserId: userA,
      });
    }
  }

  /** Révoque les clés d'un utilisateur pour un lot de fleurs donné. */
  async revokeKeysForFlowers(
    flowerIds: string[],
    recipientUserId: string,
  ): Promise<void> {
    if (flowerIds.length === 0) return;
    await this.flowerKeys.delete({
      flowerId: In(flowerIds),
      recipientUserId,
    });
  }

  /**
   * Calcule les enveloppes manquantes (ou dont `wrappedGpsKey` doit être ajoutée)
   * pour les fleurs E2EE de [ownerId] visibles par des amis ou membres de groupe.
   */
  async pendingKeyGrants(ownerId: string): Promise<PendingKeyGrant[]> {
    const myFlowers = await this.flowers.find({
      where: { ownerId, encryptionVersion: 1 },
    });
    if (myFlowers.length === 0) return [];

    const flowerIds = myFlowers.map((f) => f.id);
    const [existingKeys, myShares, friendIds, blockedIds, collabAlbums] =
      await Promise.all([
        this.flowerKeys.find({ where: { flowerId: In(flowerIds) } }),
        this.shares.find({ where: { ownerId } }),
        this.acceptedFriendIds(ownerId),
        this.blockedUserIds(ownerId),
        this.collaborativeAlbumsForFlowers(flowerIds),
      ]);

    const friendSet = new Set(friendIds.filter((id) => !blockedIds.has(id)));
    const keyMap = new Map<string, FlowerKey>();
    for (const k of existingKeys) {
      keyMap.set(`${k.flowerId}:${k.recipientUserId}`, k);
    }

    // Membres acceptés des groupes liés aux albums collaboratifs.
    const groupIds = [
      ...new Set(
        collabAlbums.map((a) => a.groupId).filter((g): g is string => g != null),
      ),
    ];
    const groupMembersByGroup = new Map<string, Set<string>>();
    if (groupIds.length > 0) {
      const members = await this.groupMembers.find({
        where: { groupId: In(groupIds), status: 'accepted' },
      });
      for (const m of members) {
        if (blockedIds.has(m.userId) || m.userId === ownerId) continue;
        const set = groupMembersByGroup.get(m.groupId) ?? new Set<string>();
        set.add(m.userId);
        groupMembersByGroup.set(m.groupId, set);
      }
    }

    // Pré-indexe les fleurs par album pour les partages scope='album' et groupes.
    const allAlbums = await this.albums.find({
      where: { ownerId },
      relations: { flowers: true },
    });
    const albumFlowerIds = new Map<string, Set<string>>();
    for (const a of allAlbums) {
      albumFlowerIds.set(a.id, new Set((a.flowers ?? []).map((f) => f.id)));
    }
    const collabMembersByFlower = new Map<string, Set<string>>();
    for (const album of collabAlbums) {
      if (!album.groupId) continue;
      const members = groupMembersByGroup.get(album.groupId);
      if (!members || members.size === 0) continue;
      for (const f of album.flowers ?? []) {
        const target = collabMembersByFlower.get(f.id) ?? new Set<string>();
        for (const uid of members) target.add(uid);
        collabMembersByFlower.set(f.id, target);
      }
    }

    // Calcule pour chaque (flowerId, recipientUserId) si l'accès est dû et si le GPS est inclus.
    const desired = new Map<string, boolean>(); // key: `${flowerId}:${recipientId}` -> includeGps
    const markDesired = (
      flowerId: string,
      recipientId: string,
      includeGps: boolean,
    ) => {
      if (recipientId === ownerId || blockedIds.has(recipientId)) return;
      const k = `${flowerId}:${recipientId}`;
      desired.set(k, (desired.get(k) ?? false) || includeGps);
    };

    for (const flower of myFlowers) {
      if (flower.visibility === 'friends' || flower.needsIdentification) {
        for (const fid of friendSet) {
          markDesired(flower.id, fid, Boolean(flower.feedIncludeGps));
        }
      }
      const groupRecipients = collabMembersByFlower.get(flower.id);
      if (groupRecipients) {
        for (const uid of groupRecipients) {
          markDesired(flower.id, uid, Boolean(flower.feedIncludeGps));
        }
      }
    }

    for (const share of myShares) {
      const recipients =
        share.audience === 'all_friends'
          ? [...friendSet]
          : share.sharedWith && friendSet.has(share.sharedWith)
            ? [share.sharedWith]
            : [];
      if (recipients.length === 0) continue;

      let targetFlowers: Flower[] = [];
      if (share.scope === 'all') {
        targetFlowers = myFlowers;
      } else if (share.scope === 'flower' && share.flowerId) {
        const match = myFlowers.find((f) => f.id === share.flowerId);
        if (match) targetFlowers = [match];
      } else if (share.scope === 'album' && share.albumId) {
        const fIds = albumFlowerIds.get(share.albumId);
        if (fIds) targetFlowers = myFlowers.filter((f) => fIds.has(f.id));
      }
      for (const f of targetFlowers) {
        for (const uid of recipients) {
          markDesired(f.id, uid, Boolean(share.includeGps));
        }
      }
    }

    if (desired.size === 0) return [];

    // Charge les clés publiques de tous les destinataires potentiels.
    const recipientIds = [
      ...new Set([...desired.keys()].map((k) => k.split(':')[1])),
    ];
    const pubKeys = await this.userKeys.find({
      where: { userId: In(recipientIds) },
    });
    const pubByUser = new Map(pubKeys.map((p) => [p.userId, p.publicKey]));
    const flowerById = new Map(myFlowers.map((f) => [f.id, f]));

    const pending: PendingKeyGrant[] = [];
    for (const [pairKey, includeGps] of desired.entries()) {
      const [flowerId, recipientUserId] = pairKey.split(':');
      const recipientPublicKey = pubByUser.get(recipientUserId);
      if (!recipientPublicKey) continue;

      const ownerKey = keyMap.get(`${flowerId}:${ownerId}`);
      if (!ownerKey) continue;

      const flower = flowerById.get(flowerId);
      if (!flower) continue;

      const hasGps = Boolean(flower.encryptedGps && ownerKey.wrappedGpsKey);
      const wantGps = includeGps && hasGps;

      const existing = keyMap.get(pairKey);
      const needsContent = !existing;
      const needsGps = wantGps && !existing?.wrappedGpsKey;
      if (!needsContent && !needsGps) continue;

      pending.push({
        flowerId,
        recipientUserId,
        recipientPublicKey,
        includeGps: wantGps,
        ownerWrappedContentKey: ownerKey.wrappedContentKey,
        ownerWrappedGpsKey: wantGps ? ownerKey.wrappedGpsKey : null,
      });
      if (pending.length >= MAX_PENDING_GRANTS) break;
    }

    return pending;
  }

  private async collaborativeAlbumsForFlowers(
    flowerIds: string[],
  ): Promise<Album[]> {
    if (flowerIds.length === 0) return [];
    return this.albums
      .createQueryBuilder('album')
      .innerJoinAndSelect('album.flowers', 'flower', 'flower.id IN (:...flowerIds)', {
        flowerIds,
      })
      .where('album.groupId IS NOT NULL')
      .getMany();
  }

  private async acceptedFriendIds(userId: string): Promise<string[]> {
    const rows = await this.friendships.find({
      where: [
        { requesterId: userId, status: 'accepted' },
        { addresseeId: userId, status: 'accepted' },
      ],
    });
    return rows.map((r) =>
      r.requesterId === userId ? r.addresseeId : r.requesterId,
    );
  }

  private async blockedUserIds(userId: string): Promise<Set<string>> {
    const rows = await this.friendships.find({
      where: [
        { requesterId: userId, status: 'blocked' },
        { addresseeId: userId, status: 'blocked' },
      ],
    });
    return new Set(
      rows.map((r) => (r.requesterId === userId ? r.addresseeId : r.requesterId)),
    );
  }

  private async visiblePeerIds(userId: string): Promise<Set<string>> {
    const blocked = await this.blockedUserIds(userId);
    const friends = await this.acceptedFriendIds(userId);
    const result = new Set<string>();
    for (const f of friends) {
      if (!blocked.has(f)) result.add(f);
    }

    const myMemberships = await this.groupMembers.find({
      where: { userId, status: 'accepted' },
    });
    const groupIds = myMemberships.map((m) => m.groupId);
    if (groupIds.length > 0) {
      const peers = await this.groupMembers.find({
        where: { groupId: In(groupIds), status: 'accepted' },
      });
      for (const p of peers) {
        if (!blocked.has(p.userId)) result.add(p.userId);
      }
    }
    return result;
  }
}

function toVaultResponse(v: UserKey): VaultResponse {
  return {
    userId: v.userId,
    keyVersion: v.keyVersion,
    publicKey: v.publicKey,
    encryptedPrivateKeyByPassword: v.encryptedPrivateKeyByPassword,
    passwordSalt: v.passwordSalt,
    passwordKdfIterations: v.passwordKdfIterations,
    encryptedPrivateKeyByRecovery: v.encryptedPrivateKeyByRecovery,
    recoverySalt: v.recoverySalt,
    recoveryKdfIterations: v.recoveryKdfIterations,
  };
}
