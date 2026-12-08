import {
  BadRequestException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { FlowerComment } from '../comments/flower-comment.entity';
import { decodeAesKey } from '../crypto/e2ee.util';
import { Flower } from '../flowers/flower.entity';
import { FriendshipsService } from '../friendships/friendships.service';
import { SharesService } from '../shares/shares.service';
import { UsersService } from '../users/users.service';
import { AbuseReport } from './abuse-report.entity';
import { CreateReportDto } from './dto/create-report.dto';

export interface ReportCreatedResponse {
  id: string;
  status: string;
  createdAt: Date;
}

@Injectable()
export class ReportsService {
  constructor(
    @InjectRepository(AbuseReport)
    private readonly reports: Repository<AbuseReport>,
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    @InjectRepository(FlowerComment)
    private readonly comments: Repository<FlowerComment>,
    private readonly shares: SharesService,
    private readonly friendships: FriendshipsService,
    private readonly users: UsersService,
  ) {}

  async create(
    reporterId: string,
    dto: CreateReportDto,
  ): Promise<ReportCreatedResponse> {
    let targetUserId: string;
    let flowerId: string | null = null;
    let commentId: string | null = null;

    if (dto.targetType === 'flower') {
      if (!dto.flowerId) {
        throw new BadRequestException('flowerId requis.');
      }
      const flower = await this.flowers.findOne({ where: { id: dto.flowerId } });
      if (!flower) {
        throw new NotFoundException('Fleur introuvable.');
      }
      const visible =
        (await this.shares.isVisibleTo(reporterId, flower)) ||
        (await this.shares.needsIdentificationVisibleTo(reporterId, flower));
      if (!visible) {
        throw new ForbiddenException('Fleur non accessible.');
      }
      targetUserId = flower.ownerId;
      flowerId = flower.id;
    } else if (dto.targetType === 'comment') {
      if (!dto.commentId) {
        throw new BadRequestException('commentId requis.');
      }
      const comment = await this.comments.findOne({
        where: { id: dto.commentId },
      });
      if (!comment) {
        throw new NotFoundException('Commentaire introuvable.');
      }
      const flower = await this.flowers.findOne({
        where: { id: comment.flowerId },
      });
      if (!flower) {
        throw new NotFoundException('Fleur introuvable.');
      }
      const visible =
        (await this.shares.isVisibleTo(reporterId, flower)) ||
        (await this.shares.needsIdentificationVisibleTo(reporterId, flower));
      if (!visible) {
        throw new ForbiddenException('Contenu non accessible.');
      }
      targetUserId = comment.authoredBy;
      flowerId = flower.id;
      commentId = comment.id;
    } else {
      if (!dto.targetUserId) {
        throw new BadRequestException('targetUserId requis.');
      }
      const targetUser = await this.users.findById(dto.targetUserId);
      if (!targetUser) {
        throw new NotFoundException('Utilisateur introuvable.');
      }
      targetUserId = targetUser.id;
    }

    if (targetUserId === reporterId) {
      throw new BadRequestException(
        'Vous ne pouvez pas signaler votre propre contenu.',
      );
    }

    let disclosedContentKey: string | null = null;
    if (dto.disclosedContentKey?.trim()) {
      const trimmed = dto.disclosedContentKey.trim();
      try {
        decodeAesKey(trimmed);
      } catch {
        throw new BadRequestException('Clé de divulgation E2EE invalide.');
      }
      disclosedContentKey = trimmed;
    }

    const saved = await this.reports.save(
      this.reports.create({
        reporterId,
        targetUserId,
        targetType: dto.targetType,
        flowerId,
        commentId,
        reason: dto.reason,
        details: (dto.details ?? '').trim(),
        disclosedContentKey,
        status: 'open',
      }),
    );

    if (dto.alsoBlock) {
      await this.friendships.block(reporterId, targetUserId);
    }

    return {
      id: saved.id,
      status: saved.status,
      createdAt: saved.createdAt,
    };
  }
}
