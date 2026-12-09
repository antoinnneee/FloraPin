import { BadRequestException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as fs from 'node:fs';
import * as os from 'node:os';
import * as path from 'node:path';
import { Repository } from 'typeorm';
import { AppRelease } from './app-release.entity';
import {
  AppVersionService,
  DEFAULT_ANDROID_STORE_URL,
} from './app-version.service';

const MISSING_PATH = path.join(os.tmpdir(), 'florapin-nonexistent-version-file');

function makeConfig(values: Record<string, string> = {}): ConfigService {
  const defaults: Record<string, string> = {
    APP_VERSION_MANIFEST_PATH: MISSING_PATH,
    ANDROID_GRADLE_PATH: MISSING_PATH,
    ...values,
  };
  return {
    get: <T>(key: string, fallback?: T): T =>
      (key in defaults ? defaults[key] : fallback) as T,
  } as unknown as ConfigService;
}

function makeRepo(initialRow: AppRelease | null = null): {
  repo: Repository<AppRelease>;
  getStored: () => AppRelease | null;
} {
  let stored = initialRow;
  const repo = {
    findOne: jest.fn(() => Promise.resolve(stored)),
    create: jest.fn((data: Partial<AppRelease>) => data as AppRelease),
    save: jest.fn((entity: AppRelease) => {
      stored = entity;
      return Promise.resolve(entity);
    }),
  } as unknown as Repository<AppRelease>;
  return { repo, getStored: () => stored };
}

describe('AppVersionService', () => {
  it('parsePlatform : accepte android et desktop, rejette le reste', () => {
    const service = new AppVersionService(makeRepo().repo, makeConfig());
    expect(service.parsePlatform('android')).toBe('android');
    expect(service.parsePlatform('desktop')).toBe('desktop');
    expect(() => service.parsePlatform('ios')).toThrow(BadRequestException);
  });

  it('getRelease : ne régresse jamais une ligne PostgreSQL plus récente que la version détectée', async () => {
    const updatedAt = new Date('2026-12-09T20:00:00.000Z');
    const { repo } = makeRepo({
      platform: 'android',
      latestVersionCode: 44,
      latestVersionName: '1.25.4',
      minVersionCode: 40,
      releaseNotes: 'Améliorations carte hors ligne.',
      storeUrl: '',
      updatedAt,
    });
    const service = new AppVersionService(
      repo,
      makeConfig({
        ANDROID_LATEST_VERSION_CODE: '43',
        ANDROID_LATEST_VERSION_NAME: '1.25.3',
      }),
    );

    const view = await service.getRelease('android');

    expect(repo.save).not.toHaveBeenCalled();
    expect(view).toEqual({
      platform: 'android',
      latestVersionCode: 44,
      latestVersionName: '1.25.4',
      minVersionCode: 40,
      releaseNotes: 'Améliorations carte hors ligne.',
      storeUrl: DEFAULT_ANDROID_STORE_URL,
      updatedAt: updatedAt.toISOString(),
    });
  });

  it('onApplicationBootstrap : initialise automatiquement la base depuis le manifeste app-version.json', async () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'florapin-ver-'));
    const manifestPath = path.join(tmpDir, 'app-version.json');
    fs.writeFileSync(
      manifestPath,
      JSON.stringify({
        android: { latestVersionCode: 44, latestVersionName: '1.25.4' },
      }),
      'utf8',
    );
    try {
      const { repo, getStored } = makeRepo(null);
      const service = new AppVersionService(
        repo,
        makeConfig({ APP_VERSION_MANIFEST_PATH: manifestPath }),
      );

      await service.onApplicationBootstrap();
      const view = await service.getRelease('android');

      expect(getStored()?.latestVersionCode).toBe(44);
      expect(getStored()?.latestVersionName).toBe('1.25.4');
      expect(view.latestVersionCode).toBe(44);
      expect(view.latestVersionName).toBe('1.25.4');
      expect(view.storeUrl).toBe(DEFAULT_ANDROID_STORE_URL);
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it('onApplicationBootstrap : avance la version en base lorsqu’un déploiement apporte un versionCode supérieur', async () => {
    const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'florapin-gradle-'));
    const gradlePath = path.join(tmpDir, 'build.gradle.kts');
    fs.writeFileSync(
      gradlePath,
      `defaultConfig {\n  versionCode = 45\n  versionName = "1.26.0"\n}\n`,
      'utf8',
    );
    try {
      const { repo, getStored } = makeRepo({
        platform: 'android',
        latestVersionCode: 43,
        latestVersionName: '1.25.3',
        minVersionCode: 40,
        releaseNotes: 'Anciennes notes',
        storeUrl: 'https://florapin.pattounecorp.ovh/download',
        updatedAt: new Date('2026-12-01T10:00:00.000Z'),
      });
      const service = new AppVersionService(
        repo,
        makeConfig({ ANDROID_GRADLE_PATH: gradlePath }),
      );

      await service.onApplicationBootstrap();

      expect(getStored()?.latestVersionCode).toBe(45);
      expect(getStored()?.latestVersionName).toBe('1.26.0');
      expect(getStored()?.minVersionCode).toBe(40);
      expect(getStored()?.storeUrl).toBe('https://florapin.pattounecorp.ovh/download');
      expect(getStored()?.releaseNotes).toBe('');
    } finally {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  it('getRelease : bascule sur la version détectée si la table app_releases n’est pas encore créée', async () => {
    const repo = {
      findOne: jest.fn().mockRejectedValue(new Error('relation "app_releases" does not exist')),
      create: jest.fn(),
      save: jest.fn(),
    } as unknown as Repository<AppRelease>;
    const service = new AppVersionService(
      repo,
      makeConfig({
        ANDROID_LATEST_VERSION_CODE: '45',
        ANDROID_LATEST_VERSION_NAME: '1.26.0',
        ANDROID_MIN_VERSION_CODE: '42',
        ANDROID_RELEASE_NOTES: 'Nouvelle version',
        ANDROID_STORE_URL: 'https://florapin.pattounecorp.ovh/download',
      }),
    );

    const view = await service.getRelease('android');

    expect(view).toEqual({
      platform: 'android',
      latestVersionCode: 45,
      latestVersionName: '1.26.0',
      minVersionCode: 42,
      releaseNotes: 'Nouvelle version',
      storeUrl: 'https://florapin.pattounecorp.ovh/download',
      updatedAt: null,
    });
  });

  it('getRelease : renvoie un état non configuré (versionCode 0) si rien n’est détecté', async () => {
    const service = new AppVersionService(makeRepo(null).repo, makeConfig());

    const view = await service.getRelease('android');

    expect(view.latestVersionCode).toBe(0);
    expect(view.latestVersionName).toBe('');
    expect(view.storeUrl).toBe(DEFAULT_ANDROID_STORE_URL);
    expect(view.updatedAt).toBeNull();
  });

  it('upsertRelease : enregistre une version valide et nettoie les champs', async () => {
    const { repo } = makeRepo(null);
    const service = new AppVersionService(repo, makeConfig());

    const view = await service.upsertRelease('android', {
      latestVersionCode: 44,
      latestVersionName: ' 1.25.4 ',
      minVersionCode: 42,
      releaseNotes: ' Corrections mineures ',
      storeUrl: ' https://florapin.pattounecorp.ovh/apk ',
    });

    expect(repo.save).toHaveBeenCalled();
    expect(view.latestVersionCode).toBe(44);
    expect(view.latestVersionName).toBe('1.25.4');
    expect(view.minVersionCode).toBe(42);
    expect(view.releaseNotes).toBe('Corrections mineures');
    expect(view.storeUrl).toBe('https://florapin.pattounecorp.ovh/apk');
    expect(view.updatedAt).not.toBeNull();
  });

  it('upsertRelease : rejette minVersionCode > latestVersionCode', async () => {
    const service = new AppVersionService(makeRepo(null).repo, makeConfig());

    await expect(
      service.upsertRelease('android', {
        latestVersionCode: 43,
        latestVersionName: '1.25.3',
        minVersionCode: 44,
      }),
    ).rejects.toThrow(BadRequestException);
  });

  it('upsertRelease : rejette une storeUrl non HTTPS', async () => {
    const service = new AppVersionService(makeRepo(null).repo, makeConfig());

    await expect(
      service.upsertRelease('android', {
        latestVersionCode: 44,
        latestVersionName: '1.25.4',
        storeUrl: 'javascript:alert(1)',
      }),
    ).rejects.toThrow(BadRequestException);

    await expect(
      service.upsertRelease('android', {
        latestVersionCode: 44,
        latestVersionName: '1.25.4',
        storeUrl: 'http://example.com/app.apk',
      }),
    ).rejects.toThrow(BadRequestException);
  });
});
