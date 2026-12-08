import {
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { In, Repository } from 'typeorm';
import { Flower } from '../flowers/flower.entity';
import {
  FlowerResponse,
  FlowersService,
} from '../flowers/flowers.service';
import { GroupsService } from '../groups/groups.service';
import { AlbumPermission } from './album-permission.entity';
import { Album, AlbumPermissionMode } from './album.entity';
import {
  CreateAlbumDto,
  SetAlbumPermissionsDto,
  UpdateAlbumDto,
} from './dto/album.dto';

export interface AlbumPermissionEntry {
  userId: string;
  canEdit: boolean;
}

export interface AlbumResponse {
  id: string;
  ownerId: string;
  name: string;
  clientId: string | null;
  groupId: string | null;
  permissionMode: AlbumPermissionMode;
  flowerIds: string[];
  flowers: FlowerResponse[];
  coverFlowerId: string | null;
  canEdit: boolean;
  permissions?: AlbumPermissionEntry[];
  createdAt: Date;
}

@Injectable()
export class AlbumsService {
  constructor(
    @InjectRepository(Album)
    private readonly albums: Repository<Album>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    @InjectRepository(AlbumPermission)
    private readonly albumPermissions: Repository<AlbumPermission>,
    private readonly groups: GroupsService,
    private readonly flowersService: FlowersService,
  ) {}

  async create(userId: string, dto: CreateAlbumDto): Promise<AlbumResponse> {
    if (dto.clientId) {
      const existing = await this.albums.findOne({
        where: { ownerId: userId, clientId: dto.clientId },
        relations: { flowers: true },
      });
      if (existing) {
        return this.toResponse(existing, userId);
      }
    }

    let groupId = dto.groupId ?? null;
    const permissionMode: AlbumPermissionMode = dto.permissionMode ?? 'open';
    if (groupId) {
      await this.groups.requireAcceptedMember(userId, groupId);
    } else if (dto.collaborative) {
      const group = await this.groups.create(userId, { name: dto.name });
      groupId = group.id;
    }

    const album = this.albums.create({
      ownerId: userId,
      name: dto.name,
      clientId: dto.clientId ?? null,
      groupId,
      permissionMode: groupId ? permissionMode : 'open',
      flowers: [],
      coverFlowerId: null,
    });
    const saved = await this.albums.save(album);
    return this.toResponse(saved, userId);
  }

  async list(userId: string): Promise<AlbumResponse[]> {
    const own = await this.albums.find({
      where: { ownerId: userId },
      relations: { flowers: true },
      order: { createdAt: 'DESC' },
    });
    const groupResponses = await this.groups.list(userId);
    const acceptedGroupIds = groupResponses
      .filter((g) => g.status === 'accepted')
      .map((g) => g.id);
    let groupAlbums: Album[] = [];
    if (acceptedGroupIds.length > 0) {
      groupAlbums = await this.albums.find({
        where: { groupId: In(acceptedGroupIds) },
        relations: { flowers: true },
        order: { createdAt: 'DESC' },
      });
    }
    const byId = new Map<string, Album>();
    for (const a of [...own, ...groupAlbums]) byId.set(a.id, a);
    const all = [...byId.values()].sort(
      (a, b) => b.createdAt.getTime() - a.createdAt.getTime(),
    );
    return Promise.all(all.map((a) => this.toResponse(a, userId)));
  }

  async getById(userId: string, id: string): Promise<AlbumResponse> {
    const album = await this.requireVisibleAlbum(userId, id);
    return this.toResponse(album, userId);
  }

  async rename(
    userId: string,
    id: string,
    dto: UpdateAlbumDto,
  ): Promise<AlbumResponse> {
    const album = await this.requireEditableAlbum(userId, id);
    album.name = dto.name;
    const saved = await this.albums.save(album);
    return this.toResponse(saved, userId);
  }

  async remove(userId: string, id: string): Promise<void> {
    const album = await this.requireAlbum(id);
    if (album.ownerId !== userId) {
      throw new ForbiddenException('Seul le propriétaire supprime l’album.');
    }
    await this.albumPermissions.delete({ albumId: album.id });
    await this.albums.remove(album);
  }

  async setGroup(
    userId: string,
    albumId: string,
    groupId: string | null,
    permissionMode?: AlbumPermissionMode,
  ): Promise<AlbumResponse> {
    const album = await this.requireAlbum(albumId);
    if (album.ownerId !== userId) {
      throw new ForbiddenException('Seul le propriétaire rattache l’album.');
    }
    if (groupId) {
      await this.groups.requireAcceptedMember(userId, groupId);
      album.groupId = groupId;
      album.permissionMode = permissionMode ?? album.permissionMode ?? 'open';
    } else {
      album.groupId = null;
      album.permissionMode = 'open';
      await this.albumPermissions.delete({ albumId: album.id });
    }
    const saved = await this.albums.save(album);
    return this.toResponse(saved, userId);
  }

  async setPermissions(
    userId: string,
    albumId: string,
    dto: SetAlbumPermissionsDto,
  ): Promise<AlbumResponse> {
    const album = await this.requireAlbum(albumId);
    if (album.ownerId !== userId) {
      throw new ForbiddenException('Seul le propriétaire règle les droits.');
    }
    if (!album.groupId) {
      throw new ForbiddenException('Album non collaboratif (aucun groupe).');
    }
    album.permissionMode = dto.mode;
    await this.albums.save(album);
    await this.albumPermissions.delete({ albumId: album.id });
    if (dto.mode === 'restricted' && dto.entries?.length) {
      const acceptedIds = new Set(
        await this.groups.acceptedMemberIds(album.groupId),
      );
      const rows = dto.entries
        .filter((e) => acceptedIds.has(e.userId) && e.userId !== album.ownerId)
        .map((e) =>
          this.albumPermissions.create({
            albumId: album.id,
            userId: e.userId,
            canEdit: e.canEdit,
          }),
        );
      if (rows.length) await this.albumPermissions.save(rows);
    }
    const reloaded = await this.requireAlbum(albumId);
    return this.toResponse(reloaded, userId);
  }

  async addFlower(
    userId: string,
    albumId: string,
    flowerId: string,
  ): Promise<AlbumResponse> {
    const album = await this.requireEditableAlbum(userId, albumId);
    const flower = await this.flowers.findOne({
      where: { id: flowerId, ownerId: userId },
    });
    if (!flower) {
      throw new NotFoundException('Fleur introuvable.');
    }
    if (!album.flowers.some((f) => f.id === flowerId)) {
      album.flowers.push(flower);
      await this.albums.save(album);
    }
    return this.toResponse(album, userId);
  }

  async removeFlower(
    userId: string,
    albumId: string,
    flowerId: string,
  ): Promise<AlbumResponse> {
    const album = await this.requireEditableAlbum(userId, albumId);
    album.flowers = album.flowers.filter((f) => f.id !== flowerId);
    if (album.coverFlowerId === flowerId) {
      album.coverFlowerId = null;
    }
    await this.albums.save(album);
    return this.toResponse(album, userId);
  }

  async setCover(
    userId: string,
    albumId: string,
    flowerId: string | null,
  ): Promise<AlbumResponse> {
    const album = await this.requireEditableAlbum(userId, albumId);
    if (flowerId && !album.flowers.some((flower) => flower.id === flowerId)) {
      throw new NotFoundException('Cette fleur ne figure pas dans l’album.');
    }
    album.coverFlowerId = flowerId;
    const saved = await this.albums.save(album);
    return this.toResponse(saved, userId);
  }

  private async requireAlbum(id: string): Promise<Album> {
    const album = await this.albums.findOne({
      where: { id },
      relations: { flowers: true },
    });
    if (!album) {
      throw new NotFoundException('Album introuvable.');
    }
    return album;
  }

  private async requireVisibleAlbum(
    userId: string,
    id: string,
  ): Promise<Album> {
    const album = await this.requireAlbum(id);
    if (album.ownerId === userId) return album;
    if (album.groupId && (await this.groups.isAcceptedMember(userId, album.groupId))) {
      return album;
    }
    throw new NotFoundException('Album introuvable.');
  }

  private async requireEditableAlbum(
    userId: string,
    id: string,
  ): Promise<Album> {
    const album = await this.requireVisibleAlbum(userId, id);
    if (await this.canEdit(userId, album)) return album;
    throw new ForbiddenException('Droits d’édition insuffisants sur cet album.');
  }

  private async canEdit(userId: string, album: Album): Promise<boolean> {
    if (album.ownerId === userId) return true;
    if (!album.groupId) return false;
    if (!(await this.groups.isAcceptedMember(userId, album.groupId))) {
      return false;
    }
    if (album.permissionMode === 'open') return true;
    const grant = await this.albumPermissions.findOne({
      where: { albumId: album.id, userId },
    });
    return grant?.canEdit === true;
  }

  private async toResponse(
    album: Album,
    viewerId: string,
  ): Promise<AlbumResponse> {
    const flowerResponses = await this.flowersService.toResponseMany(
      album.flowers ?? [],
      viewerId,
    );
    const sanitizedFlowers = flowerResponses.map((f) =>
      f.ownerId !== viewerId && !f.feedIncludeGps
        ? {
            ...f,
            latitude: null,
            longitude: null,
            accuracyM: null,
            encryptedGps: null,
            wrappedGpsKey: null,
          }
        : f,
    );
    const response: AlbumResponse = {
      id: album.id,
      ownerId: album.ownerId,
      name: album.name,
      clientId: album.clientId ?? null,
      groupId: album.groupId ?? null,
      permissionMode: album.permissionMode ?? 'open',
      flowerIds: (album.flowers ?? []).map((f) => f.id),
      flowers: sanitizedFlowers,
      coverFlowerId: album.coverFlowerId ?? null,
      canEdit: await this.canEdit(viewerId, album),
      createdAt: album.createdAt,
    };
    if (album.groupId) {
      const perms = await this.albumPermissions.find({
        where: { albumId: album.id },
      });
      response.permissions = perms.map((p) => ({
        userId: p.userId,
        canEdit: p.canEdit,
      }));
    }
    return response;
  }
}
