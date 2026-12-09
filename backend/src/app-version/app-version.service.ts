import {
  BadRequestException,
  Injectable,
  Logger,
  OnApplicationBootstrap,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { InjectRepository } from '@nestjs/typeorm';
import * as fs from 'node:fs';
import * as path from 'node:path';
import { Repository } from 'typeorm';
import { AppPlatform, AppRelease } from './app-release.entity';
import { UpdateAppReleaseDto } from './dto/update-app-release.dto';

export const DEFAULT_ANDROID_STORE_URL =
  'https://play.google.com/store/apps/details?id=com.florapin.app';

export interface AppReleaseView {
  platform: AppPlatform;
  latestVersionCode: number;
  latestVersionName: string;
  minVersionCode: number;
  releaseNotes: string;
  storeUrl: string;
  updatedAt: string | null;
}

export interface DetectedRelease {
  latestVersionCode: number;
  latestVersionName: string;
  minVersionCode?: number;
  releaseNotes?: string;
  storeUrl?: string;
}

const VALID_PLATFORMS: readonly AppPlatform[] = ['android', 'desktop'];

@Injectable()
export class AppVersionService implements OnApplicationBootstrap {
  private readonly logger = new Logger(AppVersionService.name);
  private readonly syncedPlatforms = new Set<AppPlatform>();

  constructor(
    @InjectRepository(AppRelease)
    private readonly repo: Repository<AppRelease>,
    private readonly config: ConfigService,
  ) {}

  async onApplicationBootstrap(): Promise<void> {
    for (const platform of VALID_PLATFORMS) {
      await this.trySyncDetectedRelease(platform);
    }
  }

  parsePlatform(raw: string): AppPlatform {
    if ((VALID_PLATFORMS as readonly string[]).includes(raw)) {
      return raw as AppPlatform;
    }
    throw new BadRequestException(
      `Plateforme non prise en charge : ${raw} (attendu : android ou desktop).`,
    );
  }

  async getRelease(platform: AppPlatform): Promise<AppReleaseView> {
    if (!this.syncedPlatforms.has(platform)) {
      await this.trySyncDetectedRelease(platform);
    }

    let row: AppRelease | null = null;
    try {
      row = await this.repo.findOne({ where: { platform } });
    } catch (error: unknown) {
      this.logger.warn(
        `Lecture app_releases(${platform}) impossible, repli sur la version détectée : ${this.errorMessage(error)}`,
      );
    }

    if (row) {
      return {
        platform: row.platform,
        latestVersionCode: row.latestVersionCode,
        latestVersionName: row.latestVersionName,
        minVersionCode: row.minVersionCode,
        releaseNotes: row.releaseNotes,
        storeUrl: row.storeUrl || this.defaultStoreUrl(platform),
        updatedAt: row.updatedAt ? row.updatedAt.toISOString() : null,
      };
    }

    const detected = this.detectRelease(platform);
    if (detected) {
      return this.toViewFromDetected(platform, detected);
    }

    return {
      platform,
      latestVersionCode: 0,
      latestVersionName: '',
      minVersionCode: 0,
      releaseNotes: '',
      storeUrl: this.defaultStoreUrl(platform),
      updatedAt: null,
    };
  }

  async upsertRelease(
    platform: AppPlatform,
    dto: UpdateAppReleaseDto,
  ): Promise<AppReleaseView> {
    const minVersionCode = dto.minVersionCode ?? 1;
    if (minVersionCode > dto.latestVersionCode) {
      throw new BadRequestException(
        'minVersionCode ne peut pas dépasser latestVersionCode.',
      );
    }

    const storeUrl = (dto.storeUrl ?? '').trim();
    if (storeUrl.length > 0 && !this.isSafeHttpsUrl(storeUrl)) {
      throw new BadRequestException(
        'storeUrl doit être une URL HTTPS valide (ou vide pour utiliser le lien par défaut).',
      );
    }

    const entity = this.repo.create({
      platform,
      latestVersionCode: dto.latestVersionCode,
      latestVersionName: dto.latestVersionName.trim(),
      minVersionCode,
      releaseNotes: (dto.releaseNotes ?? '').trim(),
      storeUrl,
      updatedAt: new Date(),
    });
    const saved = await this.repo.save(entity);
    this.syncedPlatforms.add(platform);
    return {
      platform: saved.platform,
      latestVersionCode: saved.latestVersionCode,
      latestVersionName: saved.latestVersionName,
      minVersionCode: saved.minVersionCode,
      releaseNotes: saved.releaseNotes,
      storeUrl: saved.storeUrl || this.defaultStoreUrl(platform),
      updatedAt: saved.updatedAt ? saved.updatedAt.toISOString() : null,
    };
  }

  /**
   * Aligne automatiquement `app_releases` sur la dernière version détectée
   * (variables d'env → `backend/app-version.json` généré par `deploy.sh` →
   * `app/build.gradle.kts` en dev local) sans jamais régresser une version plus
   * récente déjà publiée via la console admin.
   */
  async trySyncDetectedRelease(platform: AppPlatform): Promise<void> {
    const detected = this.detectRelease(platform);
    if (!detected) {
      this.syncedPlatforms.add(platform);
      return;
    }

    try {
      const existing = await this.repo.findOne({ where: { platform } });
      if (!existing) {
        const minCode = this.clampMinVersionCode(
          detected.minVersionCode ?? 1,
          detected.latestVersionCode,
        );
        const storeUrl =
          detected.storeUrl && this.isSafeHttpsUrl(detected.storeUrl)
            ? detected.storeUrl
            : '';
        await this.repo.save(
          this.repo.create({
            platform,
            latestVersionCode: detected.latestVersionCode,
            latestVersionName: detected.latestVersionName,
            minVersionCode: minCode,
            releaseNotes: detected.releaseNotes ?? '',
            storeUrl,
            updatedAt: new Date(),
          }),
        );
        this.logger.log(
          `Version ${platform} initialisée automatiquement : ${detected.latestVersionName} (${detected.latestVersionCode}).`,
        );
      } else if (detected.latestVersionCode > existing.latestVersionCode) {
        const minCode = this.clampMinVersionCode(
          Math.max(existing.minVersionCode, detected.minVersionCode ?? 1),
          detected.latestVersionCode,
        );
        const storeUrl =
          existing.storeUrl ||
          (detected.storeUrl && this.isSafeHttpsUrl(detected.storeUrl)
            ? detected.storeUrl
            : '');
        await this.repo.save(
          this.repo.create({
            platform,
            latestVersionCode: detected.latestVersionCode,
            latestVersionName: detected.latestVersionName,
            minVersionCode: minCode,
            releaseNotes: detected.releaseNotes ?? '',
            storeUrl,
            updatedAt: new Date(),
          }),
        );
        this.logger.log(
          `Version ${platform} mise à jour automatiquement : ${existing.latestVersionName} (${existing.latestVersionCode}) → ${detected.latestVersionName} (${detected.latestVersionCode}).`,
        );
      }
      this.syncedPlatforms.add(platform);
    } catch (error: unknown) {
      // Au tout premier déploiement, `deploy.sh` démarre `api` juste avant
      // d'exécuter `schema.sql` : on retentera au premier appel `getRelease`.
      this.logger.warn(
        `Synchronisation auto app_releases(${platform}) différée : ${this.errorMessage(error)}`,
      );
    }
  }

  /**
   * Détecte la version disponible par ordre de priorité :
   * 1. Variables d'environnement (`ANDROID_LATEST_VERSION_CODE` / `_NAME`)
   * 2. Manifeste `backend/app-version.json` (généré par `deploy/deploy.sh`)
   * 3. `../app/build.gradle.kts` (développement local dans le monorepo)
   */
  detectRelease(platform: AppPlatform): DetectedRelease | null {
    return (
      this.readFromEnv(platform) ??
      this.readFromManifest(platform) ??
      this.readFromGradle(platform)
    );
  }

  private readFromEnv(platform: AppPlatform): DetectedRelease | null {
    const prefix = platform.toUpperCase();
    const rawCode = this.config.get<string>(`${prefix}_LATEST_VERSION_CODE`, '').trim();
    const latestVersionCode = Number.parseInt(rawCode, 10);
    const latestVersionName = this.config
      .get<string>(`${prefix}_LATEST_VERSION_NAME`, '')
      .trim();
    if (!Number.isInteger(latestVersionCode) || latestVersionCode <= 0 || !latestVersionName) {
      return null;
    }

    const rawMin = this.config.get<string>(`${prefix}_MIN_VERSION_CODE`, '1').trim();
    const parsedMin = Number.parseInt(rawMin, 10);
    const minVersionCode = this.clampMinVersionCode(parsedMin, latestVersionCode);
    const releaseNotes = this.config
      .get<string>(`${prefix}_RELEASE_NOTES`, '')
      .trim();
    const storeUrl = this.config
      .get<string>(`${prefix}_STORE_URL`, '')
      .trim();

    return {
      latestVersionCode,
      latestVersionName,
      minVersionCode,
      releaseNotes,
      storeUrl,
    };
  }

  private readFromManifest(platform: AppPlatform): DetectedRelease | null {
    const manifestPath = this.resolveManifestPath();
    if (!manifestPath) return null;

    try {
      const raw = fs.readFileSync(manifestPath, 'utf8');
      const parsed: unknown = JSON.parse(raw);
      if (!parsed || typeof parsed !== 'object') return null;
      const entry = (parsed as Record<string, unknown>)[platform];
      if (!entry || typeof entry !== 'object') return null;
      const record = entry as Record<string, unknown>;
      const code = record.latestVersionCode;
      const name = record.latestVersionName;
      if (
        typeof code !== 'number' ||
        !Number.isInteger(code) ||
        code <= 0 ||
        typeof name !== 'string' ||
        !name.trim()
      ) {
        return null;
      }
      const minCode =
        typeof record.minVersionCode === 'number' &&
        Number.isInteger(record.minVersionCode)
          ? this.clampMinVersionCode(record.minVersionCode, code)
          : 1;
      const releaseNotes =
        typeof record.releaseNotes === 'string' ? record.releaseNotes.trim() : '';
      const storeUrl =
        typeof record.storeUrl === 'string' ? record.storeUrl.trim() : '';
      return {
        latestVersionCode: code,
        latestVersionName: name.trim(),
        minVersionCode: minCode,
        releaseNotes,
        storeUrl,
      };
    } catch {
      return null;
    }
  }

  private readFromGradle(platform: AppPlatform): DetectedRelease | null {
    if (platform !== 'android') return null;
    const gradlePath = this.resolveGradlePath();
    if (!gradlePath) return null;

    try {
      const content = fs.readFileSync(gradlePath, 'utf8');
      const codeMatch = /versionCode\s*=\s*(\d+)/.exec(content);
      const nameMatch = /versionName\s*=\s*"([^"]+)"/.exec(content);
      if (!codeMatch || !nameMatch) return null;
      const latestVersionCode = Number.parseInt(codeMatch[1], 10);
      const latestVersionName = nameMatch[1].trim();
      if (!Number.isInteger(latestVersionCode) || latestVersionCode <= 0 || !latestVersionName) {
        return null;
      }
      return { latestVersionCode, latestVersionName, minVersionCode: 1 };
    } catch {
      return null;
    }
  }

  private resolveManifestPath(): string | null {
    const configured = this.config.get<string>('APP_VERSION_MANIFEST_PATH', '').trim();
    const candidates = configured
      ? [configured]
      : [
          path.resolve(process.cwd(), 'app-version.json'),
          path.resolve(__dirname, '..', '..', 'app-version.json'),
        ];
    return candidates.find((p) => fs.existsSync(p)) ?? null;
  }

  private resolveGradlePath(): string | null {
    const configured = this.config.get<string>('ANDROID_GRADLE_PATH', '').trim();
    const candidates = configured
      ? [configured]
      : [
          path.resolve(process.cwd(), '..', 'app', 'build.gradle.kts'),
          path.resolve(__dirname, '..', '..', '..', 'app', 'build.gradle.kts'),
        ];
    return candidates.find((p) => fs.existsSync(p)) ?? null;
  }

  private toViewFromDetected(
    platform: AppPlatform,
    detected: DetectedRelease,
  ): AppReleaseView {
    const storeUrl =
      detected.storeUrl && this.isSafeHttpsUrl(detected.storeUrl)
        ? detected.storeUrl
        : this.defaultStoreUrl(platform);
    return {
      platform,
      latestVersionCode: detected.latestVersionCode,
      latestVersionName: detected.latestVersionName,
      minVersionCode: this.clampMinVersionCode(
        detected.minVersionCode ?? 1,
        detected.latestVersionCode,
      ),
      releaseNotes: detected.releaseNotes ?? '',
      storeUrl,
      updatedAt: null,
    };
  }

  private clampMinVersionCode(value: number, maxVersionCode: number): number {
    return Number.isInteger(value) && value > 0 && value <= maxVersionCode
      ? value
      : 1;
  }

  private defaultStoreUrl(platform: AppPlatform): string {
    return platform === 'android' ? DEFAULT_ANDROID_STORE_URL : '';
  }

  private isSafeHttpsUrl(raw: string): boolean {
    try {
      const parsed = new URL(raw);
      return parsed.protocol === 'https:' && parsed.hostname.length > 0;
    } catch {
      return false;
    }
  }

  private errorMessage(error: unknown): string {
    return error instanceof Error ? error.message : String(error);
  }
}
