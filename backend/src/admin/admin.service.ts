import {
  BadRequestException,
  Injectable,
  NotFoundException,
  UnprocessableEntityException,
} from '@nestjs/common';
import { DataSource } from 'typeorm';
import {
  decryptBlob,
  decryptText,
  isEncryptedBlob,
  isEncryptedText,
} from '../crypto/e2ee.util';
import { StorageService } from '../storage/storage.service';
import { ResolveReportAction } from './dto/resolve-report.dto';

const MONITORED_TABLES = [
  'users',
  'user_keys',
  'refresh_tokens',
  'password_reset_tokens',
  'email_verification_tokens',
  'flowers',
  'flower_keys',
  'flower_photos',
  'albums',
  'flower_albums',
  'groups',
  'group_members',
  'album_permissions',
  'friendships',
  'shares',
  'flower_comments',
  'flower_likes',
  'notifications',
  'species',
  'species_proposals',
  'device_tokens',
  'client_logs',
  'abuse_reports',
  'app_releases',
] as const;

interface CountRow {
  count: number;
}

interface DatabaseStatsRow {
  sizeBytes: string;
  connections: number;
}

export interface RecentUserRow {
  id: string;
  email: string;
  displayName: string;
  emailVerified: boolean;
  createdAt: Date;
}

export interface RecentFlowerRow {
  id: string;
  species: string | null;
  encryptionVersion: number;
  visibility: string;
  createdAt: Date;
  needsIdentification: boolean;
  ownerName: string;
}

export interface ClientLogRow {
  id: string;
  appVersion: string;
  versionCode: number;
  deviceModel: string;
  androidVersion: string;
  locale: string;
  syncStatus: string | null;
  syncError: string | null;
  message: string | null;
  logs: string;
  createdAt: Date;
  userId: string;
  displayName: string;
  email: string;
}

interface ReportQueryRow {
  id: string;
  targetType: 'flower' | 'comment' | 'user';
  reason: string;
  details: string;
  status: 'open' | 'resolved' | 'dismissed';
  disclosedContentKey: string | null;
  resolutionNote: string | null;
  resolvedAt: Date | null;
  createdAt: Date;
  reporterId: string;
  reporterName: string;
  targetUserId: string;
  targetUserName: string;
  targetSuspendedAt: Date | null;
  flowerId: string | null;
  flowerEncryptionVersion: number | null;
  flowerSpecies: string | null;
  flowerNotes: string | null;
  flowerEncryptedPayload: string | null;
  flowerImageKey: string | null;
  commentId: string | null;
  commentEncryptionVersion: number | null;
  commentBody: string | null;
  commentEncryptedBody: string | null;
}

interface ReportMediaRow {
  id: string;
  status: string;
  disclosedContentKey: string | null;
  flowerId: string | null;
  imageKey: string | null;
  encryptionVersion: number | null;
}

interface ReportTargetRow {
  id: string;
  targetType: string;
  targetUserId: string;
  flowerId: string | null;
  flowerOwnerId: string | null;
  commentId: string | null;
  imageKey: string | null;
  thumbnailKey: string | null;
}

@Injectable()
export class AdminService {
  constructor(
    private readonly dataSource: DataSource,
    private readonly storage: StorageService,
  ) {}

  private async rows<T>(sql: string, parameters?: unknown[]): Promise<T[]> {
    const result: unknown = await this.dataSource.query(sql, parameters);
    return result as T[];
  }

  async overview() {
    const tableEntries = await Promise.all(
      MONITORED_TABLES.map(async (table) => {
        const [row] = await this.rows<CountRow>(
          `SELECT COUNT(*)::int AS count FROM "${table}"`,
        );
        return [table, Number(row.count)] as const;
      }),
    );
    const [database] = await this.rows<DatabaseStatsRow>(`
      SELECT
        pg_database_size(current_database())::bigint AS "sizeBytes",
        (SELECT COUNT(*)::int FROM pg_stat_activity
          WHERE datname = current_database()) AS "connections"
    `);
    const recentUsers = await this.rows<RecentUserRow>(`
      SELECT id, email, display_name AS "displayName",
        email_verified AS "emailVerified", created_at AS "createdAt"
      FROM users ORDER BY created_at DESC LIMIT 10
    `);
    const recentFlowersRaw = await this.rows<RecentFlowerRow>(`
      SELECT f.id, f.species, f.encryption_version AS "encryptionVersion",
        f.visibility, f.created_at AS "createdAt",
        f.needs_identification AS "needsIdentification",
        u.display_name AS "ownerName"
      FROM flowers f JOIN users u ON u.id = f.owner_id
      WHERE f.deleted_at IS NULL
      ORDER BY f.created_at DESC LIMIT 10
    `);
    const recentFlowers = recentFlowersRaw.map((f) => ({
      id: f.id,
      species: f.encryptionVersion === 1 ? 'Chiffrée (E2EE)' : f.species,
      visibility: f.visibility,
      createdAt: f.createdAt,
      needsIdentification: f.needsIdentification,
      ownerName: f.ownerName,
    }));

    return {
      generatedAt: new Date().toISOString(),
      uptimeSeconds: Math.floor(process.uptime()),
      database: {
        sizeBytes: Number(database.sizeBytes),
        connections: Number(database.connections),
      },
      tables: Object.fromEntries(tableEntries),
      recentUsers,
      recentFlowers,
    };
  }

  async reports(
    status: string = 'open',
    requestedPage = 1,
    requestedPageSize = 20,
  ) {
    const validStatus = ['open', 'resolved', 'dismissed', 'all'].includes(
      status,
    )
      ? status
      : 'open';
    const page = Math.max(1, requestedPage || 1);
    const pageSize = Math.min(50, Math.max(1, requestedPageSize || 20));
    const offset = (page - 1) * pageSize;

    const whereClause = validStatus === 'all' ? '' : 'WHERE r.status = $1';
    const countParams = validStatus === 'all' ? [] : [validStatus];
    const [countRow] = await this.rows<CountRow>(
      `SELECT COUNT(*)::int AS count FROM abuse_reports r ${whereClause}`,
      countParams,
    );

    const queryParams =
      validStatus === 'all'
        ? [pageSize, offset]
        : [validStatus, pageSize, offset];
    const limitOffset =
      validStatus === 'all' ? 'LIMIT $1 OFFSET $2' : 'LIMIT $2 OFFSET $3';

    const itemsRaw = await this.rows<ReportQueryRow>(
      `SELECT r.id, r.target_type AS "targetType", r.reason, r.details, r.status,
         r.disclosed_content_key AS "disclosedContentKey",
         r.resolution_note AS "resolutionNote", r.resolved_at AS "resolvedAt",
         r.created_at AS "createdAt",
         r.reporter_id AS "reporterId", rep.display_name AS "reporterName",
         r.target_user_id AS "targetUserId", tgt.display_name AS "targetUserName",
         tgt.suspended_at AS "targetSuspendedAt",
         r.flower_id AS "flowerId",
         f.encryption_version AS "flowerEncryptionVersion",
         f.species AS "flowerSpecies",
         f.notes AS "flowerNotes",
         f.encrypted_payload AS "flowerEncryptedPayload",
         f.image_key AS "flowerImageKey",
         r.comment_id AS "commentId",
         c.encryption_version AS "commentEncryptionVersion",
         c.body AS "commentBody",
         c.encrypted_body AS "commentEncryptedBody"
       FROM abuse_reports r
       JOIN users rep ON rep.id = r.reporter_id
       JOIN users tgt ON tgt.id = r.target_user_id
       LEFT JOIN flowers f ON f.id = r.flower_id
       LEFT JOIN flower_comments c ON c.id = r.comment_id
       ${whereClause}
       ORDER BY r.created_at DESC
       ${limitOffset}`,
      queryParams,
    );

    const items = itemsRaw.map((row) => {
      let cryptographicallyVerified: boolean | null = null;
      let previewSpecies: string | null = row.flowerSpecies;
      let previewNotes: string | null = row.flowerNotes;
      let previewComment: string | null = row.commentBody;

      if (row.flowerEncryptionVersion === 1 && row.flowerEncryptedPayload) {
        previewSpecies = null;
        previewNotes = null;
        if (row.disclosedContentKey && isEncryptedText(row.flowerEncryptedPayload)) {
          try {
            const json = decryptText(
              row.flowerEncryptedPayload,
              row.disclosedContentKey,
              'flower:meta:v1',
            );
            const parsed = JSON.parse(json) as {
              notes?: string;
              species?: string | null;
            };
            previewSpecies = parsed.species ?? null;
            previewNotes = parsed.notes ?? '';
            cryptographicallyVerified = true;
          } catch {
            cryptographicallyVerified = false;
          }
        }
      }

      if (row.commentEncryptionVersion === 1 && row.commentEncryptedBody) {
        previewComment = null;
        if (row.disclosedContentKey && isEncryptedText(row.commentEncryptedBody)) {
          try {
            const json = decryptText(
              row.commentEncryptedBody,
              row.disclosedContentKey,
              'comment:v1',
            );
            const parsed = JSON.parse(json) as { body?: string };
            previewComment = parsed.body ?? '';
            cryptographicallyVerified = true;
          } catch {
            cryptographicallyVerified = false;
          }
        }
      }

      return {
        id: row.id,
        targetType: row.targetType,
        reason: row.reason,
        details: row.details,
        status: row.status,
        hasDisclosedKey: Boolean(row.disclosedContentKey),
        hasMedia: Boolean(row.flowerId && row.flowerImageKey && row.status === 'open'),
        cryptographicallyVerified,
        reporterName: row.reporterName,
        targetUserId: row.targetUserId,
        targetUserName: row.targetUserName,
        targetSuspended: Boolean(row.targetSuspendedAt),
        flowerId: row.flowerId,
        commentId: row.commentId,
        previewSpecies,
        previewNotes,
        previewComment,
        resolutionNote: row.resolutionNote,
        resolvedAt: row.resolvedAt,
        createdAt: row.createdAt,
      };
    });

    const total = Number(countRow.count);
    return {
      page,
      pageSize,
      total,
      totalPages: Math.max(1, Math.ceil(total / pageSize)),
      items,
    };
  }

  /**
   * Déchiffre en mémoire la photo d'une fleur signalée à l'aide de la clé unique
   * divulguée par le signaleur, uniquement tant que le signalement est ouvert.
   */
  async reportMedia(
    reportId: string,
  ): Promise<{ buffer: Buffer; contentType: string }> {
    const [row] = await this.rows<ReportMediaRow>(
      `SELECT r.id, r.status, r.disclosed_content_key AS "disclosedContentKey",
              r.flower_id AS "flowerId", f.image_key AS "imageKey",
              f.encryption_version AS "encryptionVersion"
       FROM abuse_reports r
       LEFT JOIN flowers f ON f.id = r.flower_id
       WHERE r.id = $1`,
      [reportId],
    );
    if (!row || !row.flowerId || !row.imageKey) {
      throw new NotFoundException('Média signalé introuvable.');
    }
    if (row.status !== 'open') {
      throw new BadRequestException(
        'Le média n’est plus accessible une fois le signalement clôturé.',
      );
    }

    const raw = await this.storage.getObject(row.imageKey);
    if (row.encryptionVersion === 1 || isEncryptedBlob(raw)) {
      if (!row.disclosedContentKey) {
        throw new BadRequestException(
          'Aucune clé de divulgation fournie pour cette photo chiffrée.',
        );
      }
      try {
        const plain = decryptBlob(raw, row.disclosedContentKey, 'media:v1');
        return { buffer: plain, contentType: 'image/webp' };
      } catch {
        throw new UnprocessableEntityException(
          'Preuve cryptographique invalide : la clé divulguée ne déchiffre pas le média.',
        );
      }
    }

    return { buffer: raw, contentType: 'image/webp' };
  }

  async resolveReport(
    reportId: string,
    action: ResolveReportAction,
    note?: string,
  ) {
    const [report] = await this.rows<ReportTargetRow>(
      `SELECT r.id, r.target_type AS "targetType",
              r.target_user_id AS "targetUserId",
              r.flower_id AS "flowerId", f.owner_id AS "flowerOwnerId",
              r.comment_id AS "commentId",
              f.image_key AS "imageKey", f.thumbnail_key AS "thumbnailKey"
       FROM abuse_reports r
       LEFT JOIN flowers f ON f.id = r.flower_id
       WHERE r.id = $1`,
      [reportId],
    );
    if (!report) {
      throw new NotFoundException('Signalement introuvable.');
    }

    if (action === 'delete_content' || action === 'suspend_user') {
      if (report.commentId) {
        await this.dataSource.query(
          'DELETE FROM flower_comments WHERE id = $1',
          [report.commentId],
        );
      }
      if (
        report.flowerId &&
        report.targetType === 'flower' &&
        report.flowerOwnerId === report.targetUserId
      ) {
        const updated = await this.rows<{ id: string }>(
          'UPDATE flowers SET deleted_at = COALESCE(deleted_at, now()) WHERE id = $1 AND owner_id = $2 RETURNING id',
          [report.flowerId, report.targetUserId],
        );
        if (updated.length > 0) {
          const secondaryPhotos = await this.rows<{
            imageKey: string | null;
            thumbnailKey: string | null;
          }>(
            'SELECT image_key AS "imageKey", thumbnail_key AS "thumbnailKey" FROM flower_photos WHERE flower_id = $1',
            [report.flowerId],
          );
          const mediaKeys = new Set<string>();
          for (const key of [
            report.imageKey,
            report.thumbnailKey,
            ...secondaryPhotos.flatMap((p) => [p.imageKey, p.thumbnailKey]),
          ]) {
            if (key) mediaKeys.add(key);
          }
          for (const key of mediaKeys) {
            await this.deleteUnreferencedMedia(key);
          }
        }
      }
    }

    if (action === 'suspend_user') {
      await this.dataSource.query(
        'UPDATE users SET suspended_at = COALESCE(suspended_at, now()) WHERE id = $1',
        [report.targetUserId],
      );
      await this.dataSource.query(
        'UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL',
        [report.targetUserId],
      );
    }

    const nextStatus = action === 'dismiss' ? 'dismissed' : 'resolved';
    await this.dataSource.query(
      `UPDATE abuse_reports
       SET status = $2,
           resolution_note = $3,
           resolved_at = now(),
           disclosed_content_key = NULL
       WHERE id = $1`,
      [reportId, nextStatus, note?.trim() || null],
    );

    return { id: reportId, status: nextStatus, action };
  }

  private async deleteUnreferencedMedia(key: string): Promise<void> {
    const refs = await this.rows<{ exists: number }>(
      `SELECT 1 AS exists
       FROM flowers
       WHERE deleted_at IS NULL AND (image_key = $1 OR thumbnail_key = $1)
       UNION ALL
       SELECT 1 AS exists
       FROM flower_photos p
       JOIN flowers f ON f.id = p.flower_id
       WHERE f.deleted_at IS NULL AND (p.image_key = $1 OR p.thumbnail_key = $1)
       LIMIT 1`,
      [key],
    );
    if (refs.length === 0) {
      await this.storage.delete(key).catch(() => undefined);
    }
  }

  async clientLogs(requestedPage: number, requestedPageSize: number) {
    const page = Math.max(1, requestedPage || 1);
    const pageSize = Math.min(50, Math.max(1, requestedPageSize || 12));
    const offset = (page - 1) * pageSize;
    const [countRow] = await this.rows<CountRow>(
      'SELECT COUNT(*)::int AS count FROM client_logs',
    );
    const items = await this.rows<ClientLogRow>(
      `SELECT l.id, l.app_version AS "appVersion",
        l.version_code AS "versionCode", l.device_model AS "deviceModel",
        l.android_version AS "androidVersion", l.locale,
        l.sync_status AS "syncStatus", l.sync_error AS "syncError",
        l.message, l.logs, l.created_at AS "createdAt",
        u.id AS "userId", u.display_name AS "displayName", u.email
       FROM client_logs l
       JOIN users u ON u.id = l.user_id
       ORDER BY l.created_at DESC
       LIMIT $1 OFFSET $2`,
      [pageSize, offset],
    );
    const total = Number(countRow.count);
    return {
      page,
      pageSize,
      total,
      totalPages: Math.max(1, Math.ceil(total / pageSize)),
      items,
    };
  }
}
