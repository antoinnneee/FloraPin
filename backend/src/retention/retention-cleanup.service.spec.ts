import { ConfigService } from '@nestjs/config';
import { DataSource } from 'typeorm';
import { RetentionCleanupService } from './retention-cleanup.service';

describe('RetentionCleanupService', () => {
  it('exécute les 5 purges RGPD avec les durées configurées', async () => {
    const calls: Array<{ sql: string; params: unknown[] }> = [];
    const dataSource = {
      query: async (sql: string, params: unknown[] = []) => {
        calls.push({ sql, params });
        if (sql.includes('client_logs')) return [[], 4];
        if (sql.includes('abuse_reports')) return [[], 2];
        if (sql.includes('refresh_tokens')) return [[], 7];
        if (sql.includes('password_reset_tokens')) return [[], 3];
        if (sql.includes('email_verification_tokens')) return [[], 1];
        return [[], 0];
      },
    } as unknown as DataSource;

    const service = new RetentionCleanupService(
      dataSource,
      new ConfigService({
        RETENTION_CLIENT_LOGS_DAYS: '90',
        RETENTION_CLOSED_REPORTS_DAYS: '365',
        RETENTION_REVOKED_REFRESH_DAYS: '30',
      }),
    );

    const result = await service.cleanup();
    expect(result).toEqual({
      clientLogs: 4,
      closedReports: 2,
      refreshTokens: 7,
      passwordResetTokens: 3,
      emailVerificationTokens: 1,
    });
    expect(calls).toHaveLength(5);
    expect(calls.find((c) => c.sql.includes('client_logs'))?.params).toEqual([90]);
    expect(calls.find((c) => c.sql.includes('abuse_reports'))?.params).toEqual([365]);
    expect(calls.find((c) => c.sql.includes('refresh_tokens'))?.params).toEqual([30]);
    expect(
      calls.find((c) => c.sql.includes('abuse_reports'))?.sql,
    ).toContain("status IN ('resolved', 'dismissed')");
  });

  it('continue les autres purges si une table échoue', async () => {
    const dataSource = {
      query: async (sql: string) => {
        if (sql.includes('client_logs')) {
          throw new Error('relation missing');
        }
        return [[], 2];
      },
    } as unknown as DataSource;

    const service = new RetentionCleanupService(dataSource, new ConfigService());
    const result = await service.cleanup();
    expect(result).toEqual({
      clientLogs: 0,
      closedReports: 2,
      refreshTokens: 2,
      passwordResetTokens: 2,
      emailVerificationTokens: 2,
    });
  });

  it('ne planifie pas de minuteur quand RETENTION_CLEANUP_ENABLED=false', () => {
    const service = new RetentionCleanupService(
      { query: jest.fn() } as unknown as DataSource,
      new ConfigService({ RETENTION_CLEANUP_ENABLED: 'false' }),
    );
    const spy = jest.spyOn(global, 'setInterval');
    service.onApplicationBootstrap();
    expect(spy).not.toHaveBeenCalled();
    spy.mockRestore();
  });
});
