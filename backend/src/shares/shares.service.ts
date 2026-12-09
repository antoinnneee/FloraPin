import {
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import {
  FindOptionsWhere,
  In,
  IsNull,
  LessThan,
  Repository,
} from 'typeorm';
import { Album } from '../albums/album.entity';
import { Flower } from '../flowers/flower.entity';
import { FlowerResponse, FlowersService } from '../flowers/flowers.service';
import { FriendshipsService } from '../friendships/friendships.service';
import { NotificationsService } from '../notifications/notifications.service';
import { CreateShareDto, ShareToAllFriendsDto } from './dto/share.dto';
import { Share, ShareScope } from './share.entity';

export interface FeedCursor {
  createdAt: Date;
  id: string;
}

export interface IdentificationFlowerResponse extends FlowerResponse {
  identificationRequestedAt: Date;
}

@Injectable()
export class SharesService {
  constructor(
    @InjectRepository(Share)
    private readonly shares: Repository<Share>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    @InjectRepository(Album)
    private readonly albums: Repository<Album>,
    private readonly friendships: FriendshipsService,
    private readonly flowersService: FlowersService,
    private readonly notifications: NotificationsService,
  ) {}

  /** Crée un partage configurable vers un ami accepté. */
  async create(ownerId: string, dto: CreateShareDto): Promise<Share> {
    const friends = await this.friendships.acceptedFriendIds(ownerId);
    if (!friends.includes(dto.friendId)) {
      throw new ForbiddenException(
        'Le partage est réservé aux amis acceptés.',
      );
    }

    const { flowerId, albumId } = await this.resolveScope(ownerId, dto);
    return this.upsertShare(
      ownerId,
      dto.friendId,
      dto.scope,
      flowerId,
      albumId,
      dto.includeGps ?? true,
    );
  }

  async createForAllFriends(
    ownerId: string,
    dto: ShareToAllFriendsDto,
  ): Promise<Share> {
    const { flowerId, albumId } = await this.resolveScope(ownerId, dto);
    const includeGps = dto.includeGps ?? true;

    const existing = await this.shares.findOne({
      where: {
        ownerId,
        audience: 'all_friends',
        scope: dto.scope,
        flowerId: flowerId ?? IsNull(),
        albumId: albumId ?? IsNull(),
      },
    });
    if (existing) {
      existing.includeGps = includeGps;
      return this.shares.save(existing);
    }

    const share = await this.shares.save(
      this.shares.create({
        ownerId,
        sharedWith: null,
        audience: 'all_friends',
        scope: dto.scope,
        flowerId,
        albumId,
        includeGps,
      }),
    );

    const friendIds = await this.friendships.acceptedFriendIds(ownerId);
    for (const friendId of friendIds) {
      await this.notifications.createSafe(friendId, 'flower_shared', {
        shareId: share.id,
        fromUserId: ownerId,
        scope: share.scope,
        flowerId: share.flowerId,
        albumId: share.albumId,
      });
    }

    return share;
  }

  private async resolveScope(
    ownerId: string,
    dto: { scope: string; flowerId?: string; albumId?: string },
  ): Promise<{ flowerId: string | null; albumId: string | null }> {
    if (dto.scope === 'flower') {
      const flower = await this.flowers.findOne({
        where: { id: dto.flowerId, ownerId },
      });
      if (!flower) {
        throw new NotFoundException('Fleur introuvable.');
      }
      return { flowerId: flower.id, albumId: null };
    }
    if (dto.scope === 'album') {
      const album = await this.albums.findOne({
        where: { id: dto.albumId, ownerId },
      });
      if (!album) {
        throw new NotFoundException('Album introuvable.');
      }
      if (album.groupId) {
        throw new ForbiddenException(
          'Un album collaboratif ne peut pas être partagé en dehors du groupe.',
        );
      }
      return { flowerId: null, albumId: album.id };
    }
    return { flowerId: null, albumId: null };
  }

  private async upsertShare(
    ownerId: string,
    friendId: string,
    scope: ShareScope,
    flowerId: string | null,
    albumId: string | null,
    includeGps: boolean,
  ): Promise<Share> {
    const existing = await this.shares.findOne({
      where: {
        ownerId,
        sharedWith: friendId,
        audience: 'friend',
        scope,
        flowerId: flowerId ?? IsNull(),
        albumId: albumId ?? IsNull(),
      },
    });
    if (existing) {
      existing.includeGps = includeGps;
      return this.shares.save(existing);
    }

    const share = await this.shares.save(
      this.shares.create({
        ownerId,
        sharedWith: friendId,
        audience: 'friend',
        scope,
        flowerId,
        albumId,
        includeGps,
      }),
    );

    await this.notifications.createSafe(friendId, 'flower_shared', {
      shareId: share.id,
      fromUserId: ownerId,
      scope: share.scope,
      flowerId: share.flowerId,
      albumId: share.albumId,
    });

    return share;
  }

  listMine(ownerId: string): Promise<Share[]> {
    return this.shares.find({
      where: { ownerId },
      order: { createdAt: 'DESC' },
    });
  }

  async revoke(ownerId: string, id: string): Promise<void> {
    const share = await this.shares.findOne({ where: { id, ownerId } });
    if (!share) {
      throw new NotFoundException('Partage introuvable.');
    }
    await this.shares.remove(share);
  }

  async sharedWithMe(
    viewerId: string,
    cursor?: FeedCursor,
    limit?: number,
    ownerId?: string,
  ): Promise<FlowerResponse[]> {
    const shares = await this.sharesVisibleTo(viewerId, ownerId);

    const flowerById = new Map<string, Flower>();
    const includeGpsById = new Map<string, boolean>();
    const shareInfoById = new Map<string, { shareId: string; sharedAt: Date }>();
    for (const share of shares) {
      const flowers = await this.resolveFlowers(share, cursor, limit);
      for (const flower of flowers) {
        flowerById.set(flower.id, flower);
        includeGpsById.set(
          flower.id,
          (includeGpsById.get(flower.id) ?? false) || share.includeGps,
        );
        const prev = shareInfoById.get(flower.id);
        if (!prev || share.createdAt.getTime() > prev.sharedAt.getTime()) {
          shareInfoById.set(flower.id, {
            shareId: share.id,
            sharedAt: share.createdAt,
          });
        }
      }
    }

    const page = orderAndSlice([...flowerById.values()], cursor, limit);
    const responses = await this.flowersService.toResponseMany(page, viewerId);
    return responses.map((response) => {
      const info = shareInfoById.get(response.id);
      const tagged: FlowerResponse = info
        ? { ...response, shareId: info.shareId, sharedAt: info.sharedAt }
        : response;
      return includeGpsById.get(response.id) ? tagged : stripGps(tagged);
    });
  }

  async broadcastWithMe(
    viewerId: string,
    cursor?: FeedCursor,
    limit?: number,
    ownerId?: string,
  ): Promise<FlowerResponse[]> {
    const friendIds = await this.friendships.acceptedFriendIds(viewerId);
    const scopedOwnerIds = ownerId
      ? friendIds.filter((id) => id === ownerId)
      : friendIds;
    if (scopedOwnerIds.length === 0) return [];

    const flowers = await this.flowers.find({
      where: keysetWhere(
        { ownerId: In(scopedOwnerIds), visibility: 'friends' },
        cursor,
      ),
      order: { createdAt: 'DESC', id: 'DESC' },
      ...(limit ? { take: limit } : {}),
    });
    return this.presentFeed(flowers, viewerId);
  }

  async isVisibleTo(viewerId: string, flower: Flower): Promise<boolean> {
    if (flower.ownerId === viewerId) {
      return true;
    }
    const friendIds = await this.friendships.acceptedFriendIds(viewerId);
    if (!friendIds.includes(flower.ownerId)) {
      return false;
    }
    if (flower.visibility === 'friends') {
      return true;
    }
    const shares = await this.sharesVisibleTo(viewerId, flower.ownerId);
    for (const share of shares) {
      if (share.scope === 'all') {
        return true;
      }
      if (share.scope === 'flower' && share.flowerId === flower.id) {
        return true;
      }
      if (
        share.scope === 'album' &&
        share.albumId &&
        (await this.albumContainsFlower(share.albumId, flower.id))
      ) {
        return true;
      }
    }
    return false;
  }

  private async albumContainsFlower(
    albumId: string,
    flowerId: string,
  ): Promise<boolean> {
    if (typeof this.albums.createQueryBuilder === 'function') {
      const match = await this.albums
        .createQueryBuilder('album')
        .innerJoin('album.flowers', 'flower', 'flower.id = :flowerId', {
          flowerId,
        })
        .where('album.id = :albumId', { albumId })
        .select('album.id')
        .getOne();
      return match !== null;
    }
    const album = await this.albums.findOne({
      where: { id: albumId },
      relations: { flowers: true },
    });
    return album?.flowers?.some((f) => f.id === flowerId) ?? false;
  }

  private async sharesVisibleTo(
    viewerId: string,
    ownerId?: string,
  ): Promise<Share[]> {
    const friendIds = await this.friendships.acceptedFriendIds(viewerId);
    const scopedOwnerIds = ownerId
      ? friendIds.filter((id) => id === ownerId)
      : friendIds;
    if (scopedOwnerIds.length === 0) return [];
    return this.shares.find({
      where: [
        { sharedWith: viewerId, ownerId: In(scopedOwnerIds) },
        { ownerId: In(scopedOwnerIds), audience: 'all_friends' },
      ],
    });
  }

  async needsIdentificationFromFriends(
    viewerId: string,
  ): Promise<IdentificationFlowerResponse[]> {
    const friendIds = await this.friendships.acceptedFriendIds(viewerId);
    if (friendIds.length === 0) return [];

    const flowers = (
      await this.flowers.find({
        where: { ownerId: In(friendIds), needsIdentification: true },
        order: { lastRemindedAt: 'DESC', id: 'DESC' },
      })
    ).sort(compareIdentificationRequestsNewestFirst);
    const responses = await this.presentFeed(flowers, viewerId);
    const requestedAtByFlower = new Map(
      flowers.map((flower) => [
        flower.id,
        flower.lastRemindedAt ?? flower.updatedAt,
      ]),
    );
    return responses.map((flower) => ({
      ...flower,
      identificationRequestedAt:
        requestedAtByFlower.get(flower.id) ?? flower.updatedAt,
    }));
  }

  async needsIdentificationVisibleTo(
    viewerId: string,
    flower: Flower,
  ): Promise<boolean> {
    if (!flower.needsIdentification) {
      return false;
    }
    const friendIds = await this.friendships.acceptedFriendIds(viewerId);
    return friendIds.includes(flower.ownerId);
  }

  private async presentFeed(
    flowers: Flower[],
    viewerId: string,
  ): Promise<FlowerResponse[]> {
    const responses = await this.flowersService.toResponseMany(
      flowers,
      viewerId,
    );
    const gpsByFlower = new Map(flowers.map((f) => [f.id, f.feedIncludeGps]));
    return responses.map((response) =>
      gpsByFlower.get(response.id) ? response : stripGps(response),
    );
  }

  private async resolveFlowers(
    share: Share,
    cursor?: FeedCursor,
    limit?: number,
  ): Promise<Flower[]> {
    switch (share.scope) {
      case 'all':
        return this.resolveAllOwnerFlowers(share.ownerId, cursor, limit);
      case 'album':
        return this.resolveAlbum(share.albumId);
      default:
        return this.resolveSingle(share.flowerId);
    }
  }

  private resolveAllOwnerFlowers(
    ownerId: string,
    cursor?: FeedCursor,
    limit?: number,
  ): Promise<Flower[]> {
    return this.flowers.find({
      where: keysetWhere({ ownerId }, cursor),
      order: { createdAt: 'DESC', id: 'DESC' },
      ...(limit ? { take: limit } : {}),
    });
  }

  private async resolveSingle(flowerId: string | null): Promise<Flower[]> {
    if (!flowerId) return [];
    const flower = await this.flowers.findOne({ where: { id: flowerId } });
    return flower ? [flower] : [];
  }

  private async resolveAlbum(albumId: string | null): Promise<Flower[]> {
    if (!albumId) return [];
    const album = await this.albums.findOne({
      where: { id: albumId },
      relations: { flowers: true },
    });
    return album?.flowers ?? [];
  }
}

function compareIdentificationRequestsNewestFirst(a: Flower, b: Flower): number {
  const aTime = (a.lastRemindedAt ?? a.updatedAt).getTime();
  const bTime = (b.lastRemindedAt ?? b.updatedAt).getTime();
  return bTime - aTime || b.id.localeCompare(a.id);
}

function stripGps(flower: FlowerResponse): FlowerResponse {
  return {
    ...flower,
    latitude: null,
    longitude: null,
    accuracyM: null,
    encryptedGps: null,
    wrappedGpsKey: null,
  };
}

function keysetWhere(
  base: FindOptionsWhere<Flower>,
  cursor?: FeedCursor,
): FindOptionsWhere<Flower> | FindOptionsWhere<Flower>[] {
  if (!cursor) return base;
  return [
    { ...base, createdAt: LessThan(cursor.createdAt) },
    { ...base, createdAt: cursor.createdAt, id: LessThan(cursor.id) },
  ];
}

function isBeforeCursor(flower: Flower, cursor: FeedCursor): boolean {
  const delta = flower.createdAt.getTime() - cursor.createdAt.getTime();
  if (delta !== 0) return delta < 0;
  return flower.id < cursor.id;
}

function byCreatedThenId(a: Flower, b: Flower): number {
  const delta = b.createdAt.getTime() - a.createdAt.getTime();
  if (delta !== 0) return delta;
  return a.id < b.id ? 1 : a.id > b.id ? -1 : 0;
}

function orderAndSlice(
  flowers: Flower[],
  cursor?: FeedCursor,
  limit?: number,
): Flower[] {
  const filtered = cursor
    ? flowers.filter((f) => isBeforeCursor(f, cursor))
    : flowers;
  filtered.sort(byCreatedThenId);
  return limit ? filtered.slice(0, limit) : filtered;
}
