import { Injectable, Logger, NotFoundException, Optional } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { IsNull, Repository } from 'typeorm';
import { CryptoService } from '../crypto/crypto.service';
import { Flower } from '../flowers/flower.entity';
import { Friendship } from '../friendships/friendship.entity';
import { DeviceTokensService } from '../push/device-tokens.service';
import { PushSender } from '../push/push.sender';
import { StorageService } from '../storage/storage.service';
import { UsersService } from '../users/users.service';
import { Notification, NotificationType } from './notification.entity';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);

  constructor(
    @InjectRepository(Notification)
    private readonly notifications: Repository<Notification>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    private readonly push: PushSender,
    private readonly devices: DeviceTokensService,
    private readonly users: UsersService,
    private readonly storage: StorageService,
    @Optional() private readonly crypto?: CryptoService,
    @Optional()
    @InjectRepository(Friendship)
    private readonly friendships?: Repository<Friendship>,
  ) {}

  async create(
    userId: string,
    type: NotificationType,
    data: Record<string, unknown> = {},
  ): Promise<Notification> {
    const saved = await this.notifications.save(
      this.notifications.create({ userId, type, data, readAt: null }),
    );
    await this.dispatchPush(userId, type, data);
    return saved;
  }

  async createSafe(
    userId: string,
    type: NotificationType,
    data: Record<string, unknown> = {},
  ): Promise<void> {
    try {
      await this.create(userId, type, data);
    } catch (error) {
      this.logger.warn(
        `Échec de la notification « ${type} » pour ${userId} : ${String(error)}`,
      );
    }
  }

  private async dispatchPush(
    userId: string,
    type: NotificationType,
    data: Record<string, unknown>,
  ): Promise<void> {
    const tokens = await this.devices.tokensFor(userId);
    if (tokens.length === 0) return;
    try {
      const enriched = await this.enrichForPush(data, userId);
      await this.push.send(tokens, { type, data: enriched });
    } catch (error) {
      this.logger.warn(`Échec d'envoi du push « ${type} » : ${String(error)}`);
    }
  }

  private async enrichForPush(
    data: Record<string, unknown>,
    recipientUserId?: string,
  ): Promise<Record<string, unknown>> {
    const enriched: Record<string, unknown> = { ...data };

    const actorId = data.byUserId ?? data.fromUserId;
    if (typeof actorId === 'string' && actorId) {
      const actor = await this.users.findById(actorId);
      if (actor?.displayName) {
        enriched.byUserName = actor.displayName;
      }
    }

    const flowerId = data.flowerId;
    if (typeof flowerId === 'string' && flowerId) {
      const flower = await this.flowers.findOne({ where: { id: flowerId } });
      if (flower) {
        const isE2ee = (flower.encryptionVersion ?? 0) === 1;
        if (!isE2ee && enriched.species == null && flower.species) {
          enriched.species = flower.species;
        }
        if (flower.thumbnailKey) {
          enriched.thumbnailUrl = await this.storage.presignDownload(
            flower.thumbnailKey,
          );
          if (isE2ee) {
            enriched.encrypted = '1';
            if (recipientUserId && this.crypto) {
              const key = await this.crypto.getKeyForViewer(
                flower.id,
                recipientUserId,
              );
              if (key?.wrappedContentKey) {
                enriched.wrappedContentKey = key.wrappedContentKey;
              }
            }
          }
        }
      }
    }

    return enriched;
  }

  async list(userId: string): Promise<Notification[]> {
    const notifications = await this.notifications.find({
      where: { userId },
      order: { createdAt: 'DESC' },
      take: 100,
    });

    const acceptedFriends = await this.acceptedFriendIdSet(userId);
    const flowerCache = new Map<string, Flower | null>();

    return Promise.all(
      notifications.map(async (notification) => {
        if (notification.type !== 'identification_requested') {
          return notification;
        }
        const flowerId = notification.data.flowerId;
        if (typeof flowerId !== 'string' || !flowerId) {
          return notification;
        }
        try {
          let flower = flowerCache.get(flowerId);
          if (flower === undefined) {
            flower = await this.flowers.findOne({ where: { id: flowerId } });
            flowerCache.set(flowerId, flower);
          }
          if (!flower?.thumbnailKey) {
            return notification;
          }
          // Ne jamais re-présigner la miniature d'une fleur qui n'est plus
          // demandée à l'identification ou dont l'auteur n'est plus ami.
          if (flower.needsIdentification === false) {
            return notification;
          }
          if (
            acceptedFriends !== null &&
            flower.ownerId &&
            flower.ownerId !== userId &&
            !acceptedFriends.has(flower.ownerId)
          ) {
            return notification;
          }
          const isE2ee = (flower.encryptionVersion ?? 0) === 1;
          const wrappedContentKey =
            isE2ee && this.crypto
              ? (await this.crypto.getKeyForViewer(flower.id, userId))
                  ?.wrappedContentKey
              : undefined;
          return {
            ...notification,
            data: {
              ...notification.data,
              thumbnailUrl: await this.storage.presignDownload(
                flower.thumbnailKey,
              ),
              ...(isE2ee ? { encrypted: '1' } : {}),
              ...(wrappedContentKey ? { wrappedContentKey } : {}),
            },
          };
        } catch (error) {
          this.logger.warn(
            `Échec de la miniature de notification pour ${flowerId} : ${String(error)}`,
          );
          return notification;
        }
      }),
    );
  }

  private async acceptedFriendIdSet(userId: string): Promise<Set<string> | null> {
    if (!this.friendships) return null;
    const relations = await this.friendships.find({
      where: [
        { requesterId: userId, status: 'accepted' },
        { addresseeId: userId, status: 'accepted' },
      ],
    });
    return new Set(
      relations.map((r) =>
        r.requesterId === userId ? r.addresseeId : r.requesterId,
      ),
    );
  }

  unreadCount(userId: string): Promise<number> {
    return this.notifications.count({
      where: { userId, readAt: IsNull() },
    });
  }

  async markAllRead(userId: string): Promise<number> {
    const result = await this.notifications.update(
      { userId, readAt: IsNull() },
      { readAt: new Date() },
    );
    return result.affected ?? 0;
  }

  async markRead(userId: string, id: string): Promise<Notification> {
    const notification = await this.notifications.findOne({
      where: { id, userId },
    });
    if (!notification) {
      throw new NotFoundException('Notification introuvable.');
    }
    notification.readAt ??= new Date();
    return this.notifications.save(notification);
  }

  async remove(userId: string, id: string): Promise<void> {
    const result = await this.notifications.delete({ id, userId });
    if (!result.affected) {
      throw new NotFoundException('Notification introuvable.');
    }
  }
}
