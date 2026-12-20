import { NotFoundException } from '@nestjs/common';
import { DataSource } from 'typeorm';
import { StorageService } from '../storage/storage.service';
import { AdminService } from './admin.service';

interface MockReportRow {
  id: string;
  targetType: 'flower' | 'comment' | 'user';
  targetUserId: string;
  flowerId: string | null;
  flowerOwnerId: string | null;
  commentId: string | null;
  imageKey: string | null;
  thumbnailKey: string | null;
}

function createHarness(options: {
  report: MockReportRow | null;
  secondaryPhotos?: { imageKey: string | null; thumbnailKey: string | null }[];
  referencedKeys?: Set<string>;
}) {
  const query = jest.fn(async (sql: string, params?: unknown[]) => {
    if (sql.includes('FROM abuse_reports r')) {
      return options.report ? [options.report] : [];
    }
    if (sql.startsWith('UPDATE flowers SET deleted_at')) {
      return options.report ? [{ id: options.report.flowerId }] : [];
    }
    if (sql.includes('FROM flower_photos WHERE flower_id')) {
      return options.secondaryPhotos ?? [];
    }
    if (sql.includes('UNION ALL')) {
      const key = typeof params?.[0] === 'string' ? params[0] : '';
      return options.referencedKeys?.has(key) ? [{ exists: 1 }] : [];
    }
    return [];
  });
  const deleteObject = jest.fn().mockResolvedValue(undefined);
  const service = new AdminService(
    { query } as unknown as DataSource,
    { delete: deleteObject } as unknown as StorageService,
  );
  return { service, query, deleteObject };
}

describe('AdminService.resolveReport', () => {
  it('suspend_user sur un signalement de commentaire ne supprime ni la fleur hôte ni ses médias', async () => {
    const { service, query, deleteObject } = createHarness({
      report: {
        id: 'rep-1',
        targetType: 'comment',
        targetUserId: 'abuser-1',
        flowerId: 'flower-victim',
        flowerOwnerId: 'victim-1',
        commentId: 'comment-1',
        imageKey: 'flowers/victim/cover.webp',
        thumbnailKey: 'flowers/victim/cover.thumb.webp',
      },
    });

    const result = await service.resolveReport('rep-1', 'suspend_user', 'Propos injurieux');

    expect(result).toEqual({
      id: 'rep-1',
      status: 'resolved',
      action: 'suspend_user',
    });
    expect(query).toHaveBeenCalledWith(
      'DELETE FROM flower_comments WHERE id = $1',
      ['comment-1'],
    );
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE flowers SET deleted_at')),
    ).toBe(false);
    expect(deleteObject).not.toHaveBeenCalled();
    expect(query).toHaveBeenCalledWith(
      'UPDATE users SET suspended_at = COALESCE(suspended_at, now()) WHERE id = $1',
      ['abuser-1'],
    );
    expect(query).toHaveBeenCalledWith(
      'UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL',
      ['abuser-1'],
    );
    expect(query).toHaveBeenCalledWith(
      expect.stringContaining('disclosed_content_key = NULL'),
      ['rep-1', 'resolved', 'Propos injurieux'],
    );
  });

  it('delete_content sur un signalement de commentaire ne touche ni flowers, ni MinIO, ni users', async () => {
    const { service, query, deleteObject } = createHarness({
      report: {
        id: 'rep-2',
        targetType: 'comment',
        targetUserId: 'abuser-1',
        flowerId: 'flower-victim',
        flowerOwnerId: 'victim-1',
        commentId: 'comment-2',
        imageKey: 'flowers/victim/cover.webp',
        thumbnailKey: 'flowers/victim/cover.thumb.webp',
      },
    });

    const result = await service.resolveReport('rep-2', 'delete_content');

    expect(result).toEqual({
      id: 'rep-2',
      status: 'resolved',
      action: 'delete_content',
    });
    expect(query).toHaveBeenCalledWith(
      'DELETE FROM flower_comments WHERE id = $1',
      ['comment-2'],
    );
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE flowers SET deleted_at')),
    ).toBe(false);
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE users SET suspended_at')),
    ).toBe(false);
    expect(deleteObject).not.toHaveBeenCalled();
  });

  it('suspend_user sur un signalement de fleur appartenant à la cible supprime couverture, miniature et photos secondaires', async () => {
    const { service, query, deleteObject } = createHarness({
      report: {
        id: 'rep-3',
        targetType: 'flower',
        targetUserId: 'abuser-1',
        flowerId: 'flower-1',
        flowerOwnerId: 'abuser-1',
        commentId: null,
        imageKey: 'flowers/abuser-1/cover.webp',
        thumbnailKey: 'flowers/abuser-1/cover.thumb.webp',
      },
      secondaryPhotos: [
        {
          imageKey: 'flowers/abuser-1/extra-1.webp',
          thumbnailKey: 'flowers/abuser-1/extra-1.thumb.webp',
        },
        {
          imageKey: 'flowers/abuser-1/cover.webp',
          thumbnailKey: null,
        },
      ],
    });

    const result = await service.resolveReport('rep-3', 'suspend_user');

    expect(result).toEqual({
      id: 'rep-3',
      status: 'resolved',
      action: 'suspend_user',
    });
    expect(query).toHaveBeenCalledWith(
      'UPDATE flowers SET deleted_at = COALESCE(deleted_at, now()) WHERE id = $1 AND owner_id = $2 RETURNING id',
      ['flower-1', 'abuser-1'],
    );
    expect(deleteObject.mock.calls.map(([k]) => k as string)).toEqual([
      'flowers/abuser-1/cover.webp',
      'flowers/abuser-1/cover.thumb.webp',
      'flowers/abuser-1/extra-1.webp',
      'flowers/abuser-1/extra-1.thumb.webp',
    ]);
    expect(query).toHaveBeenCalledWith(
      'UPDATE users SET suspended_at = COALESCE(suspended_at, now()) WHERE id = $1',
      ['abuser-1'],
    );
    expect(query).toHaveBeenCalledWith(
      'UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL',
      ['abuser-1'],
    );
  });

  it('préserve un objet MinIO dédupliqué encore référencé par une autre fleur active', async () => {
    const { service, deleteObject } = createHarness({
      report: {
        id: 'rep-4',
        targetType: 'flower',
        targetUserId: 'abuser-1',
        flowerId: 'flower-1',
        flowerOwnerId: 'abuser-1',
        commentId: null,
        imageKey: 'flowers/abuser-1/shared-sha.webp',
        thumbnailKey: 'flowers/abuser-1/unique.thumb.webp',
      },
      referencedKeys: new Set(['flowers/abuser-1/shared-sha.webp']),
    });

    await service.resolveReport('rep-4', 'delete_content');

    expect(deleteObject).toHaveBeenCalledTimes(1);
    expect(deleteObject).toHaveBeenCalledWith('flowers/abuser-1/unique.thumb.webp');
  });

  it('ne supprime pas une fleur si flowerOwnerId ne correspond pas à targetUserId', async () => {
    const { service, query, deleteObject } = createHarness({
      report: {
        id: 'rep-5',
        targetType: 'flower',
        targetUserId: 'abuser-1',
        flowerId: 'flower-other',
        flowerOwnerId: 'victim-1',
        commentId: null,
        imageKey: 'flowers/victim/cover.webp',
        thumbnailKey: 'flowers/victim/cover.thumb.webp',
      },
    });

    await service.resolveReport('rep-5', 'suspend_user');

    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE flowers SET deleted_at')),
    ).toBe(false);
    expect(deleteObject).not.toHaveBeenCalled();
  });

  it('dismiss clôture le signalement sans supprimer de contenu ni suspendre le compte', async () => {
    const { service, query, deleteObject } = createHarness({
      report: {
        id: 'rep-6',
        targetType: 'flower',
        targetUserId: 'user-1',
        flowerId: 'flower-1',
        flowerOwnerId: 'user-1',
        commentId: null,
        imageKey: 'flowers/user-1/cover.webp',
        thumbnailKey: 'flowers/user-1/cover.thumb.webp',
      },
    });

    const result = await service.resolveReport('rep-6', 'dismiss', 'RAS');

    expect(result).toEqual({
      id: 'rep-6',
      status: 'dismissed',
      action: 'dismiss',
    });
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('DELETE FROM flower_comments')),
    ).toBe(false);
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE flowers SET deleted_at')),
    ).toBe(false);
    expect(
      query.mock.calls.some(([sql]) => sql.startsWith('UPDATE users SET suspended_at')),
    ).toBe(false);
    expect(deleteObject).not.toHaveBeenCalled();
    expect(query).toHaveBeenCalledWith(
      expect.stringContaining('disclosed_content_key = NULL'),
      ['rep-6', 'dismissed', 'RAS'],
    );
  });

  it('lève NotFoundException si le signalement est introuvable', async () => {
    const { service, deleteObject } = createHarness({ report: null });

    await expect(service.resolveReport('missing', 'dismiss')).rejects.toThrow(
      NotFoundException,
    );
    expect(deleteObject).not.toHaveBeenCalled();
  });
});
