import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  NotFoundException,
  Optional,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { randomUUID } from 'crypto';
import { Repository } from 'typeorm';
import { CryptoService } from '../crypto/crypto.service';
import { NotificationsService } from '../notifications/notifications.service';
import { Share } from '../shares/share.entity';
import { UsersService } from '../users/users.service';
import { Friendship } from './friendship.entity';

export interface FriendshipResponse {
  id: string;
  status: string;
  direction: 'incoming' | 'outgoing';
  user: {
    id: string;
    displayName: string;
    email: string;
    avatarUrl: string | null;
  };
  createdAt: Date;
}

export interface BlockedUserResponse {
  userId: string;
  displayName: string;
  avatarUrl: string | null;
  blockedAt: Date;
}

@Injectable()
export class FriendshipsService {
  constructor(
    @InjectRepository(Friendship)
    private readonly friendships: Repository<Friendship>,
    private readonly users: UsersService,
    private readonly notifications: NotificationsService,
    @Optional()
    @InjectRepository(Share)
    private readonly shares?: Repository<Share>,
    @Optional() private readonly crypto?: CryptoService,
  ) {}

  /** Invite par email : résout l'utilisateur puis délègue à request(). */
  async requestByEmail(
    requesterId: string,
    email: string,
  ): Promise<FriendshipResponse> {
    const addressee = await this.users.findByEmail(email);
    if (!addressee || (await this.isBlockedBetween(requesterId, addressee.id))) {
      return {
        id: randomUUID(),
        status: 'pending',
        direction: 'outgoing',
        user: {
          id: randomUUID(),
          displayName: '',
          email: email.trim(),
          avatarUrl: null,
        },
        createdAt: new Date(),
      };
    }
    return this.request(requesterId, addressee.id);
  }

  /**
   * Ajout d'ami par QR code (TÂCHE 4.5) : refuse si bloqué dans un sens ou l'autre.
   */
  async requestById(
    requesterId: string,
    addresseeId: string,
  ): Promise<FriendshipResponse> {
    if (requesterId === addresseeId) {
      throw new BadRequestException('Impossible de s’ajouter soi-même.');
    }
    const addressee = await this.users.findById(addresseeId);
    if (!addressee) {
      throw new NotFoundException('Utilisateur introuvable.');
    }

    const existing = await this.findBetween(requesterId, addresseeId);
    if (existing) {
      if (existing.status === 'blocked') {
        throw new ForbiddenException('Relation bloquée.');
      }
      if (
        existing.status === 'accepted' ||
        existing.requesterId === requesterId
      ) {
        return this.toResponse(existing, requesterId);
      }
      existing.status = 'accepted';
      const saved = await this.friendships.save(existing);
      await this.notifications.createSafe(
        existing.requesterId,
        'friend_accepted',
        { friendshipId: saved.id, byUserId: requesterId },
      );
      return this.toResponse(saved, requesterId);
    }

    const saved = await this.friendships.save(
      this.friendships.create({ requesterId, addresseeId, status: 'pending' }),
    );
    await this.notifications.createSafe(addresseeId, 'friend_request', {
      friendshipId: saved.id,
      fromUserId: requesterId,
    });
    return this.toResponse(saved, requesterId);
  }

  /** Crée une demande d'amitié (statut pending). */
  async request(
    requesterId: string,
    addresseeId: string,
  ): Promise<FriendshipResponse> {
    if (requesterId === addresseeId) {
      throw new BadRequestException('Impossible de s’ajouter soi-même.');
    }
    const addressee = await this.users.findById(addresseeId);
    if (!addressee) {
      throw new NotFoundException('Utilisateur introuvable.');
    }
    const existing = await this.findBetween(requesterId, addresseeId);
    if (existing) {
      if (existing.status === 'blocked') {
        throw new ForbiddenException('Relation bloquée.');
      }
      throw new ConflictException('Une relation existe déjà.');
    }

    const saved = await this.friendships.save(
      this.friendships.create({ requesterId, addresseeId, status: 'pending' }),
    );
    await this.notifications.createSafe(addresseeId, 'friend_request', {
      friendshipId: saved.id,
      fromUserId: requesterId,
    });
    return this.toResponse(saved, requesterId);
  }

  /** Le destinataire accepte une demande reçue. */
  async accept(userId: string, id: string): Promise<FriendshipResponse> {
    const friendship = await this.friendships.findOne({ where: { id } });
    if (!friendship) {
      throw new NotFoundException('Demande introuvable.');
    }
    if (friendship.addresseeId !== userId) {
      throw new ForbiddenException('Seul le destinataire peut accepter.');
    }
    if (friendship.status !== 'pending') {
      throw new ConflictException('La demande n’est pas en attente.');
    }
    friendship.status = 'accepted';
    const saved = await this.friendships.save(friendship);
    await this.notifications.createSafe(
      friendship.requesterId,
      'friend_accepted',
      { friendshipId: saved.id, byUserId: userId },
    );
    return this.toResponse(saved, userId);
  }

  /** Refuse / annule / supprime une relation et révoque partages + clés E2EE. */
  async remove(userId: string, id: string): Promise<void> {
    const friendship = await this.friendships.findOne({ where: { id } });
    if (!friendship) {
      throw new NotFoundException('Relation introuvable.');
    }
    if (
      friendship.requesterId !== userId &&
      friendship.addresseeId !== userId
    ) {
      throw new ForbiddenException('Relation non autorisée.');
    }
    const otherId =
      friendship.requesterId === userId
        ? friendship.addresseeId
        : friendship.requesterId;
    await this.friendships.remove(friendship);
    await this.purgeBetween(userId, otherId);
  }

  /** Bloque un utilisateur : supprime amitié, partages et clés E2EE dans les deux sens. */
  async block(blockerId: string, targetUserId: string): Promise<void> {
    if (blockerId === targetUserId) {
      throw new BadRequestException('Impossible de se bloquer soi-même.');
    }
    const target = await this.users.findById(targetUserId);
    if (!target) {
      throw new NotFoundException('Utilisateur introuvable.');
    }

    const existingAll = await this.friendships.find({
      where: [
        { requesterId: blockerId, addresseeId: targetUserId },
        { requesterId: targetUserId, addresseeId: blockerId },
      ],
    });
    for (const rel of existingAll) {
      if (rel.requesterId !== blockerId || rel.status !== 'blocked') {
        await this.friendships.remove(rel);
      }
    }
    const alreadyBlocked = existingAll.find(
      (r) => r.requesterId === blockerId && r.status === 'blocked',
    );
    if (!alreadyBlocked) {
      await this.friendships.save(
        this.friendships.create({
          requesterId: blockerId,
          addresseeId: targetUserId,
          status: 'blocked',
        }),
      );
    }

    await this.purgeBetween(blockerId, targetUserId);
  }

  /** Débloque un utilisateur précédemment bloqué par [blockerId]. */
  async unblock(blockerId: string, targetUserId: string): Promise<void> {
    const existing = await this.friendships.findOne({
      where: {
        requesterId: blockerId,
        addresseeId: targetUserId,
        status: 'blocked',
      },
    });
    if (existing) {
      await this.friendships.remove(existing);
    }
  }

  /** Liste les utilisateurs bloqués par [userId]. */
  async listBlocked(userId: string): Promise<BlockedUserResponse[]> {
    const rows = await this.friendships.find({
      where: { requesterId: userId, status: 'blocked' },
      order: { updatedAt: 'DESC' },
    });
    return Promise.all(
      rows.map(async (r) => {
        const other = await this.users.findById(r.addresseeId);
        return {
          userId: r.addresseeId,
          displayName: other?.displayName ?? '',
          avatarUrl: other ? await this.users.avatarUrl(other) : null,
          blockedAt: r.updatedAt ?? r.createdAt,
        };
      }),
    );
  }

  async isBlockedBetween(a: string, b: string): Promise<boolean> {
    if (a === b) return false;
    const rows = await this.friendships.find({
      where: [
        { requesterId: a, addresseeId: b, status: 'blocked' },
        { requesterId: b, addresseeId: a, status: 'blocked' },
      ],
    });
    return rows.length > 0;
  }

  /** Liste tous les ids bloqués dans un sens ou dans l'autre vis-à-vis de [userId]. */
  async blockedUserIds(userId: string): Promise<string[]> {
    const rows = await this.friendships.find({
      where: [
        { requesterId: userId, status: 'blocked' },
        { addresseeId: userId, status: 'blocked' },
      ],
    });
    return [
      ...new Set(
        rows.map((r) =>
          r.requesterId === userId ? r.addresseeId : r.requesterId,
        ),
      ),
    ];
  }

  /** Liste les relations d'amitié (entrantes et sortantes, hors blocages). */
  async list(userId: string): Promise<FriendshipResponse[]> {
    const relations = await this.friendships.find({
      where: [{ requesterId: userId }, { addresseeId: userId }],
      order: { createdAt: 'DESC' },
    });
    return Promise.all(
      relations
        .filter((r) => r.status !== 'blocked')
        .map((r) => this.toResponse(r, userId)),
    );
  }

  /** Ids des amis acceptés de l'utilisateur (pour le partage — NODE-20). */
  async acceptedFriendIds(userId: string): Promise<string[]> {
    const relations = await this.friendships.find({
      where: [
        { requesterId: userId, status: 'accepted' },
        { addresseeId: userId, status: 'accepted' },
      ],
    });
    return relations.map((r) =>
      r.requesterId === userId ? r.addresseeId : r.requesterId,
    );
  }

  acceptedBetween(a: string, b: string): Promise<Friendship | null> {
    return this.friendships.findOne({
      where: [
        { requesterId: a, addresseeId: b, status: 'accepted' },
        { requesterId: b, addresseeId: a, status: 'accepted' },
      ],
    });
  }

  private async purgeBetween(userA: string, userB: string): Promise<void> {
    if (this.shares) {
      await this.shares.delete({ ownerId: userA, sharedWith: userB });
      await this.shares.delete({ ownerId: userB, sharedWith: userA });
    }
    if (this.crypto) {
      await this.crypto.revokeKeysBetween(userA, userB);
    }
  }

  private findBetween(a: string, b: string): Promise<Friendship | null> {
    return this.friendships.findOne({
      where: [
        { requesterId: a, addresseeId: b },
        { requesterId: b, addresseeId: a },
      ],
    });
  }

  private async toResponse(
    friendship: Friendship,
    viewerId: string,
  ): Promise<FriendshipResponse> {
    const isOutgoing = friendship.requesterId === viewerId;
    const otherId = isOutgoing
      ? friendship.addresseeId
      : friendship.requesterId;
    const other = await this.users.findById(otherId);
    return {
      id: friendship.id,
      status: friendship.status,
      direction: isOutgoing ? 'outgoing' : 'incoming',
      user: {
        id: otherId,
        displayName: other?.displayName ?? '',
        // Masquer l'adresse email tant que la relation n'est pas acceptée
        // (évite toute fuite d'email lors d'une demande par QR code / UUID).
        email: friendship.status === 'accepted' ? (other?.email ?? '') : '',
        avatarUrl: other ? await this.users.avatarUrl(other) : null,
      },
      createdAt: friendship.createdAt,
    };
  }
}
