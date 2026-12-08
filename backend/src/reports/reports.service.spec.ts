import {
  BadRequestException,
  ForbiddenException,
} from '@nestjs/common';
import { FlowerComment } from '../comments/flower-comment.entity';
import { Flower } from '../flowers/flower.entity';
import { AbuseReport } from './abuse-report.entity';
import { ReportsService } from './reports.service';

describe('ReportsService', () => {
  let savedReports: AbuseReport[];
  let blockedCalls: Array<{ by: string; target: string }>;
  let flowerVisible: boolean;
  let service: ReportsService;

  const REPORTER = 'u-reporter';
  const AUTHOR = 'u-author';
  const FLOWER_ID = 'f-1';
  const COMMENT_ID = 'c-1';

  beforeEach(() => {
    savedReports = [];
    blockedCalls = [];
    flowerVisible = true;

    const reportRepo = {
      create: (p: Partial<AbuseReport>) => ({ id: 'rep-1', ...p }) as AbuseReport,
      save: async (r: AbuseReport) => {
        const entity = { ...r, createdAt: new Date() };
        savedReports.push(entity);
        return entity;
      },
    };
    const flowerRepo = {
      findOne: async ({ where }: { where: { id: string } }) =>
        where.id === FLOWER_ID
          ? ({ id: FLOWER_ID, ownerId: AUTHOR } as Flower)
          : null,
    };
    const commentRepo = {
      findOne: async ({ where }: { where: { id: string } }) =>
        where.id === COMMENT_ID
          ? ({
              id: COMMENT_ID,
              flowerId: FLOWER_ID,
              authoredBy: AUTHOR,
            } as FlowerComment)
          : null,
    };
    const shares = {
      isVisibleTo: async () => flowerVisible,
      needsIdentificationVisibleTo: async () => false,
    };
    const friendships = {
      block: async (by: string, target: string) => {
        blockedCalls.push({ by, target });
      },
    };
    const users = {
      findById: async (id: string) =>
        id === AUTHOR || id === REPORTER ? { id } : null,
    };

    service = new ReportsService(
      reportRepo as never,
      flowerRepo as never,
      commentRepo as never,
      shares as never,
      friendships as never,
      users as never,
    );
  });

  it('enregistre un signalement de fleur avec clé divulguée 32 octets et bloque si demandé', async () => {
    const validKeyB64 = Buffer.alloc(32, 0x11).toString('base64');
    const created = await service.create(REPORTER, {
      targetType: 'flower',
      flowerId: FLOWER_ID,
      reason: 'inappropriate',
      details: 'Contenu inapproprié',
      disclosedContentKey: validKeyB64,
      alsoBlock: true,
    });

    expect(created.status).toBe('open');
    expect(savedReports).toHaveLength(1);
    expect(savedReports[0].disclosedContentKey).toBe(validKeyB64);
    expect(blockedCalls).toEqual([{ by: REPORTER, target: AUTHOR }]);
  });

  it('rejette une clé divulguée invalide (taille != 32 octets)', async () => {
    await expect(
      service.create(REPORTER, {
        targetType: 'flower',
        flowerId: FLOWER_ID,
        reason: 'inappropriate',
        disclosedContentKey: Buffer.alloc(16, 1).toString('base64'),
      }),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('refuse le signalement d’une fleur inaccessible ou de son propre contenu', async () => {
    flowerVisible = false;
    await expect(
      service.create(REPORTER, {
        targetType: 'flower',
        flowerId: FLOWER_ID,
        reason: 'spam',
      }),
    ).rejects.toBeInstanceOf(ForbiddenException);

    await expect(
      service.create(AUTHOR, {
        targetType: 'user',
        targetUserId: AUTHOR,
        reason: 'other',
      }),
    ).rejects.toBeInstanceOf(BadRequestException);
  });
});
