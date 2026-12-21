import {
  Injectable,
  Logger,
  OnApplicationBootstrap,
  OnModuleDestroy,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { DataSource } from 'typeorm';

export interface RetentionCleanupResult {
  clientLogs: number;
  closedReports: number;
  refreshTokens: number;
  passwordResetTokens: number;
  emailVerificationTokens: number;
}

interface DeleteResult {
  rowCount?: number | null;
}

const DEFAULT_INTERVAL_MS = 24 * 60 * 60 * 1000;
const DEFAULT_CLIENT_LOGS_DAYS = 90;
const DEFAULT_CLOSED_REPORTS_DAYS = 365;
const DEFAULT_REVOKED_REFRESH_DAYS = 30;

/**
 * Purge périodique des données techniques et de sécurité arrivées à échéance
 * (engagements RGPD de la politique de confidentialité) :
 * - `client_logs` de plus de 90 jours ;
 * - `abuse_reports` clôturés (`resolved`/`dismissed`) depuis plus d'un an ;
 * - `refresh_tokens` expirés ou révoqués depuis plus de 30 jours ;
 * - `password_reset_tokens` et `email_verification_tokens` expirés.
 */
@Injectable()
export class RetentionCleanupService
  implements OnApplicationBootstrap, OnModuleDestroy
{
  private readonly logger = new Logger(RetentionCleanupService.name);
  private timer?: NodeJS.Timeout;

  constructor(
    private readonly dataSource: DataSource,
    private readonly config: ConfigService,
  ) {}

  onApplicationBootstrap(): void {
    if (
      this.config.get<string>('RETENTION_CLEANUP_ENABLED', 'true') === 'false'
    ) {
      return;
    }
    const interval = this.positiveNumber(
      'RETENTION_CLEANUP_INTERVAL_MS',
      DEFAULT_INTERVAL_MS,
    );
    this.timer = setInterval(() => {
      void this.cleanup().catch((error) =>
        this.logger.warn(`Purge RGPD échouée : ${String(error)}`),
      );
    }, interval);
    this.timer.unref();
  }

  onModuleDestroy(): void {
    if (this.timer) clearInterval(this.timer);
  }

  async cleanup(): Promise<RetentionCleanupResult> {
    const clientLogsDays = this.positiveNumber(
      'RETENTION_CLIENT_LOGS_DAYS',
      DEFAULT_CLIENT_LOGS_DAYS,
    );
    const closedReportsDays = this.positiveNumber(
      'RETENTION_CLOSED_REPORTS_DAYS',
      DEFAULT_CLOSED_REPORTS_DAYS,
    );
    const revokedRefreshDays = this.positiveNumber(
      'RETENTION_REVOKED_REFRESH_DAYS',
      DEFAULT_REVOKED_REFRESH_DAYS,
    );

    const [
      clientLogs,
      closedReports,
      refreshTokens,
      passwordResetTokens,
      emailVerificationTokens,
    ] = await Promise.all([
      this.runDelete(
        'client_logs',
        `DELETE FROM client_logs WHERE created_at < now() - ($1::int * interval '1 day')`,
        [clientLogsDays],
      ),
      this.runDelete(
        'abuse_reports',
        `DELETE FROM abuse_reports
         WHERE status IN ('resolved', 'dismissed')
           AND COALESCE(resolved_at, created_at) < now() - ($1::int * interval '1 day')`,
        [closedReportsDays],
      ),
      this.runDelete(
        'refresh_tokens',
        `DELETE FROM refresh_tokens
         WHERE expires_at < now()
            OR (revoked_at IS NOT NULL AND revoked_at < now() - ($1::int * interval '1 day'))`,
        [revokedRefreshDays],
      ),
      this.runDelete(
        'password_reset_tokens',
        `DELETE FROM password_reset_tokens WHERE expires_at < now()`,
        [],
      ),
      this.runDelete(
        'email_verification_tokens',
        `DELETE FROM email_verification_tokens WHERE expires_at < now()`,
        [],
      ),
    ]);

    const result: RetentionCleanupResult = {
      clientLogs,
      closedReports,
      refreshTokens,
      passwordResetTokens,
      emailVerificationTokens,
    };
    const total =
      clientLogs +
      closedReports +
      refreshTokens +
      passwordResetTokens +
      emailVerificationTokens;
    if (total > 0) {
      this.logger.log(
        `Purge RGPD effectuée : logs=${clientLogs}, signalements=${closedReports}, refresh=${refreshTokens}, reset=${passwordResetTokens}, email=${emailVerificationTokens}.`,
      );
    }
    return result;
  }

  private positiveNumber(key: string, fallback: number): number {
    const raw = Number(this.config.get<string>(key, String(fallback)));
    return Number.isFinite(raw) && raw > 0 ? Math.floor(raw) : fallback;
  }

  private async runDelete(
    label: string,
    sql: string,
    params: unknown[],
  ): Promise<number> {
    try {
      // TypeORM retourne `[rows, affected]` pour Postgres sur `DELETE` ou `{ rowCount }`.
      const raw: unknown = await this.dataSource.query(sql, params);
      if (Array.isArray(raw) && typeof raw[1] === 'number') {
        return raw[1];
      }
      if (raw && typeof raw === 'object' && 'rowCount' in raw) {
        return Number((raw as DeleteResult).rowCount ?? 0);
      }
      return 0;
    } catch (error) {
      this.logger.warn(`Purge RGPD ${label} échouée : ${String(error)}`);
      return 0;
    }
  }
}
