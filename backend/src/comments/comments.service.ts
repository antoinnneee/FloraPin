import {
  BadRequestException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { Flower } from '../flowers/flower.entity';
import { FriendshipsService } from '../friendships/friendships.service';
import { NotificationsService } from '../notifications/notifications.service';
import { SharesService } from '../shares/shares.service';
import { UsersService } from '../users/users.service';
import { FlowerComment } from './flower-comment.entity';

const MENTION_PATTERN =
  /@\[([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\]/gi;

/** Ids mentionnés dans un corps, dédupliqués et dans l'ordre d'apparition. */
export function parseMentionIds(body: string): string[] {
  const ids: string[] = [];
  for (const match of body.matchAll(MENTION_PATTERN)) {
    const id = match[1].toLowerCase();
    if (!ids.includes(id)) ids.push(id);
  }
  return ids;
}

/** Mention résolue : id encodé dans le corps + nom d'affichage COURANT. */
export interface CommentMention {
  userId: string;
  displayName: string;
}

/** Commentaire enrichi du nom d'affichage de son auteur et des droits du lecteur. */
export interface CommentResponse {
  id: string;
  flowerId: string;
  authoredBy: string;
  /** Nom d'affichage de l'auteur (vide si introuvable). */
  authorName: string;
  body: string;
  /** Le lecteur courant peut-il supprimer ce commentaire ? (auteur ou propriétaire). */
  canDelete: boolean;
  /** Le lecteur courant peut-il éditer ce commentaire ? (auteur uniquement). */
  canEdit: boolean;
  createdAt: Date;
  /** Dernière édition par l'auteur, `null` si jamais modifié. */
  editedAt: Date | null;
  /** Réponse citée : id du commentaire racine visé, `null` au premier niveau. */
  replyToId: string | null;
  /** Nom d'affichage de l'auteur du commentaire cité (`null` si sans réponse). */
  replyToAuthorName: string | null;
  /** Texte du commentaire cité (`null` si sans réponse). */
  replyToBody: string | null;
  mentions: CommentMention[];
  encryptionVersion: number;
  encryptedBody: string | null;
  replyToEncryptionVersion: number | null;
  replyToEncryptedBody: string | null;
}

export interface CommentE2eeInput {
  encryptionVersion?: number;
  encryptedBody?: string;
  mentionedUserIds?: string[];
}

/**
 * Fil de discussion sur une fleur : toute personne qui voit la fleur peut
 * commenter et lire les commentaires. L'auteur supprime les siens ; le
 * propriétaire de la fleur peut supprimer n'importe quel commentaire.
 */
@Injectable()
export class CommentsService {
  constructor(
    @InjectRepository(FlowerComment)
    private readonly comments: Repository<FlowerComment>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    private readonly shares: SharesService,
    private readonly notifications: NotificationsService,
    private readonly users: UsersService,
    private readonly friendships: FriendshipsService,
  ) {}

  async post(
    authorId: string,
    flowerId: string,
    body: string,
    replyToId?: string,
    e2ee?: CommentE2eeInput,
  ): Promise<CommentResponse> {
    const isE2ee = e2ee?.encryptionVersion === 1;
    const encryptedBody = e2ee?.encryptedBody?.trim() ?? '';
    if (isE2ee) {
      if (!encryptedBody) {
        throw new BadRequestException('Commentaire chiffré vide.');
      }
    } else if (!body || body.length < 1) {
      throw new BadRequestException('Le commentaire ne peut pas être vide.');
    }

    const flower = await this.visibleFlowerOrThrow(authorId, flowerId);
    if (await this.isBlockedBetween(authorId, flower.ownerId)) {
      throw new ForbiddenException('Interaction impossible avec cet utilisateur.');
    }

    let parent: FlowerComment | null = null;
    if (replyToId) {
      parent = await this.rootParentOrThrow(flowerId, replyToId);
    }

    const saved = await this.comments.save(
      this.comments.create({
        flowerId,
        authoredBy: authorId,
        body: isE2ee ? '' : body,
        encryptionVersion: isE2ee ? 1 : 0,
        encryptedBody: isE2ee ? encryptedBody : null,
        replyToId: parent?.id ?? null,
      }),
    );

    if (flower.ownerId !== authorId) {
      await this.notifications.createSafe(flower.ownerId, 'flower_commented', {
        flowerId,
        commentId: saved.id,
        byUserId: authorId,
      });
    }

    const mentionIds = isE2ee
      ? [...new Set((e2ee?.mentionedUserIds ?? []).map((id) => id.toLowerCase()))]
      : parseMentionIds(body);
    await this.notifyMentions(authorId, flower, saved.id, mentionIds, []);

    const authorName = (await this.users.findById(authorId))?.displayName ?? '';
    const replyToAuthorName = parent
      ? ((await this.users.findById(parent.authoredBy))?.displayName ?? '')
      : null;
    const mentions = await this.resolveMentions(mentionIds);
    return this.buildResponse(
      saved,
      authorId,
      flower.ownerId,
      authorName,
      parent
        ? {
            authorName: replyToAuthorName,
            body: parent.body,
            encryptionVersion: parent.encryptionVersion ?? 0,
            encryptedBody: parent.encryptedBody ?? null,
          }
        : null,
      mentions,
    );
  }

  private async notifyMentions(
    authorId: string,
    flower: Flower,
    commentId: string,
    mentionIds: string[],
    previousIds: string[],
  ): Promise<void> {
    const fresh = mentionIds.filter(
      (id) =>
        !previousIds.includes(id) &&
        id !== authorId &&
        id !== flower.ownerId,
    );
    if (fresh.length === 0) return;
    const friendIds = await this.friendships.acceptedFriendIds(authorId);
    for (const id of fresh) {
      if (!friendIds.includes(id)) continue;
      if (!(await this.canParticipateInFlower(id, flower))) continue;
      await this.notifications.createSafe(id, 'comment_mention', {
        flowerId: flower.id,
        commentId,
        byUserId: authorId,
      });
    }
  }

  private async resolveMentions(ids: string[]): Promise<CommentMention[]> {
    if (ids.length === 0) return [];
    const users = await this.users.findByIds(ids);
    const nameById = new Map(users.map((u) => [u.id, u.displayName]));
    return ids.map((id) => ({
      userId: id,
      displayName: nameById.get(id) ?? '',
    }));
  }

  private async rootParentOrThrow(
    flowerId: string,
    targetId: string,
  ): Promise<FlowerComment> {
    const target = await this.comments.findOne({
      where: { id: targetId, flowerId },
    });
    if (!target) {
      throw new NotFoundException('Commentaire cité introuvable.');
    }
    if (!target.replyToId) {
      return target;
    }
    const root = await this.comments.findOne({
      where: { id: target.replyToId, flowerId },
    });
    return root ?? target;
  }

  /** Liste les commentaires d'une fleur visible, du plus ancien au plus récent. */
  async listForFlower(
    viewerId: string,
    flowerId: string,
  ): Promise<CommentResponse[]> {
    const flower = await this.visibleFlowerOrThrow(viewerId, flowerId);
    const blocked = await this.blockedSet(viewerId);
    const allComments = await this.comments.find({
      where: { flowerId },
      order: { createdAt: 'ASC' },
    });
    const comments = allComments.filter((c) => !blocked.has(c.authoredBy));

    const mentionIdsByComment = new Map(
      comments.map((c) => [c.id, parseMentionIds(c.body)]),
    );
    const userIds = [
      ...new Set([
        ...comments.map((c) => c.authoredBy),
        ...[...mentionIdsByComment.values()].flat(),
      ]),
    ];
    const users = await this.users.findByIds(userIds);
    const nameById = new Map(users.map((u) => [u.id, u.displayName]));
    const byId = new Map(comments.map((c) => [c.id, c]));
    return comments.map((c) => {
      const parent = c.replyToId ? byId.get(c.replyToId) : undefined;
      const mentions = (mentionIdsByComment.get(c.id) ?? []).map((id) => ({
        userId: id,
        displayName: nameById.get(id) ?? '',
      }));
      return this.buildResponse(
        c,
        viewerId,
        flower.ownerId,
        nameById.get(c.authoredBy) ?? '',
        parent
          ? {
              authorName: nameById.get(parent.authoredBy) ?? '',
              body: parent.body,
              encryptionVersion: parent.encryptionVersion ?? 0,
              encryptedBody: parent.encryptedBody ?? null,
            }
          : null,
        mentions,
      );
    });
  }

  /** Édite un commentaire : réservé à son auteur. Marque `editedAt`. */
  async update(
    viewerId: string,
    flowerId: string,
    commentId: string,
    body: string,
    e2ee?: CommentE2eeInput,
  ): Promise<CommentResponse> {
    const isE2ee = e2ee?.encryptionVersion === 1;
    const encryptedBody = e2ee?.encryptedBody?.trim() ?? '';
    if (isE2ee) {
      if (!encryptedBody) {
        throw new BadRequestException('Commentaire chiffré vide.');
      }
    } else if (!body || body.length < 1) {
      throw new BadRequestException('Le commentaire ne peut pas être vide.');
    }

    const flower = await this.visibleFlowerOrThrow(viewerId, flowerId);
    const comment = await this.comments.findOne({
      where: { id: commentId, flowerId },
    });
    if (!comment) {
      throw new NotFoundException('Commentaire introuvable.');
    }
    if (comment.authoredBy !== viewerId) {
      throw new ForbiddenException('Édition non autorisée.');
    }
    const previousMentionIds = parseMentionIds(comment.body);
    if (isE2ee) {
      comment.body = '';
      comment.encryptionVersion = 1;
      comment.encryptedBody = encryptedBody;
    } else {
      comment.body = body;
      comment.encryptionVersion = 0;
      comment.encryptedBody = null;
    }
    comment.editedAt = new Date();
    const saved = await this.comments.save(comment);

    const mentionIds = isE2ee
      ? [...new Set((e2ee?.mentionedUserIds ?? []).map((id) => id.toLowerCase()))]
      : parseMentionIds(body);
    await this.notifyMentions(
      viewerId,
      flower,
      comment.id,
      mentionIds,
      previousMentionIds,
    );

    const authorName =
      (await this.users.findById(comment.authoredBy))?.displayName ?? '';
    const parent = saved.replyToId
      ? await this.comments.findOne({
          where: { id: saved.replyToId, flowerId },
        })
      : null;
    const replyTo = parent
      ? {
          authorName:
            (await this.users.findById(parent.authoredBy))?.displayName ?? '',
          body: parent.body,
          encryptionVersion: parent.encryptionVersion ?? 0,
          encryptedBody: parent.encryptedBody ?? null,
        }
      : null;
    const mentions = await this.resolveMentions(mentionIds);
    return this.buildResponse(
      saved,
      viewerId,
      flower.ownerId,
      authorName,
      replyTo,
      mentions,
    );
  }

  /** Supprime un commentaire : autorisé pour son auteur ou le propriétaire de la fleur. */
  async delete(
    viewerId: string,
    flowerId: string,
    commentId: string,
  ): Promise<void> {
    const flower = await this.flowers.findOne({ where: { id: flowerId } });
    if (!flower) {
      throw new NotFoundException('Fleur introuvable.');
    }
    const comment = await this.comments.findOne({
      where: { id: commentId, flowerId },
    });
    if (!comment) {
      throw new NotFoundException('Commentaire introuvable.');
    }
    if (comment.authoredBy !== viewerId && flower.ownerId !== viewerId) {
      throw new ForbiddenException('Suppression non autorisée.');
    }
    await this.comments.delete(comment.id);
  }

  private buildResponse(
    c: FlowerComment,
    viewerId: string,
    ownerId: string,
    authorName: string,
    replyTo: {
      authorName: string | null;
      body: string | null;
      encryptionVersion?: number;
      encryptedBody?: string | null;
    } | null = null,
    mentions: CommentMention[] = [],
  ): CommentResponse {
    return {
      id: c.id,
      flowerId: c.flowerId,
      authoredBy: c.authoredBy,
      authorName,
      body: c.body,
      canDelete: c.authoredBy === viewerId || ownerId === viewerId,
      canEdit: c.authoredBy === viewerId,
      createdAt: c.createdAt,
      editedAt: c.editedAt ?? null,
      replyToId: c.replyToId ?? null,
      replyToAuthorName: replyTo?.authorName ?? null,
      replyToBody: replyTo?.body ?? null,
      mentions,
      encryptionVersion: c.encryptionVersion ?? 0,
      encryptedBody: c.encryptedBody ?? null,
      replyToEncryptionVersion: replyTo ? (replyTo.encryptionVersion ?? 0) : null,
      replyToEncryptedBody: replyTo ? (replyTo.encryptedBody ?? null) : null,
    };
  }

  private async visibleFlowerOrThrow(
    viewerId: string,
    flowerId: string,
  ): Promise<Flower> {
    const flower = await this.flowers.findOne({ where: { id: flowerId } });
    if (!flower) {
      throw new NotFoundException('Fleur introuvable.');
    }
    const canParticipate = await this.canParticipateInFlower(viewerId, flower);
    if (!canParticipate) {
      throw new ForbiddenException('Fleur non accessible.');
    }
    return flower;
  }

  private async canParticipateInFlower(
    viewerId: string,
    flower: Flower,
  ): Promise<boolean> {
    return (
      (await this.shares.isVisibleTo(viewerId, flower)) ||
      (await this.shares.needsIdentificationVisibleTo(viewerId, flower))
    );
  }

  private async isBlockedBetween(a: string, b: string): Promise<boolean> {
    if (a === b) return false;
    const friendshipsWithBlock = this.friendships as Partial<
      Pick<FriendshipsService, 'isBlockedBetween'>
    >;
    return friendshipsWithBlock.isBlockedBetween
      ? await friendshipsWithBlock.isBlockedBetween(a, b)
      : false;
  }

  private async blockedSet(userId: string): Promise<Set<string>> {
    const friendshipsWithBlock = this.friendships as Partial<
      Pick<FriendshipsService, 'blockedUserIds'>
    >;
    if (!friendshipsWithBlock.blockedUserIds) return new Set();
    return new Set(await friendshipsWithBlock.blockedUserIds(userId));
  }
}
