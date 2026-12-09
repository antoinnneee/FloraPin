import { S3Client } from '@aws-sdk/client-s3';
import { Logger, Module } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { isIPv6 } from 'node:net';
import { MinioStorageService } from './minio-storage.service';
import { S3ObjectStorageClient } from './s3-object-storage.client';
import { StorageService } from './storage.service';
import { StubStorageService } from './stub-storage.service';

/**
 * Fournit l'implémentation de [StorageService].
 *
 * - `STORAGE_DRIVER=stub` (ou MinIO non configuré en dev) → [StubStorageService].
 * - sinon → [MinioStorageService] (S3/MinIO, URLs présignées).
 */
@Module({
  providers: [
    {
      provide: StorageService,
      inject: [ConfigService],
      useFactory: (config: ConfigService): StorageService => {
        const driver = config.get<string>('STORAGE_DRIVER', 'minio');
        const endpoint = config.get<string>('MINIO_ENDPOINT');

        if (driver === 'stub' || !endpoint) {
          new Logger('StorageModule').warn(
            'Stockage objet : StubStorageService (MinIO non configuré).',
          );
          return new StubStorageService();
        }

        const credentials = {
          accessKeyId: config.getOrThrow<string>('MINIO_ACCESS_KEY'),
          secretAccessKey: config.getOrThrow<string>('MINIO_SECRET_KEY'),
        };
        const region = config.get<string>('MINIO_REGION', 'us-east-1');

        const createClient = (host: string, port: string, tls: boolean) => {
          const authority = isIPv6(host) ? `[${host}]` : host;
          const baseUrl = new URL(`${tls ? 'https' : 'http'}://${authority}:${port}`);
          return new S3ObjectStorageClient(
            new S3Client({
              endpoint: baseUrl.href,
              credentials,
              region,
              forcePathStyle: true,
              // Les PUT présignés restent utilisables par les anciens clients.
              requestChecksumCalculation: 'WHEN_REQUIRED',
              responseChecksumValidation: 'WHEN_REQUIRED',
            }),
          );
        };
        const client = createClient(
          endpoint,
          config.get<string>('MINIO_PORT', '9000'),
          config.get<string>('MINIO_USE_SSL', 'false') === 'true',
        );

        // Client de SIGNATURE avec endpoint PUBLIC : les URLs présignées doivent
        // pointer vers un hôte joignable par l'appareil (ex. le domaine public),
        // pas vers l'hôte Docker interne `minio:9000`. Sans MINIO_PUBLIC_ENDPOINT,
        // on retombe sur le client interne (dev local où l'endpoint est déjà
        // joignable, ex. localhost). Le reverse-proxy doit router /{bucket}/* vers
        // MinIO en préservant l'en-tête Host (signature SigV4).
        const publicEndpoint = config.get<string>('MINIO_PUBLIC_ENDPOINT');
        const presignClient = publicEndpoint
          ? createClient(
              publicEndpoint,
              config.get<string>('MINIO_PUBLIC_PORT', '443'),
              config.get<string>('MINIO_PUBLIC_USE_SSL', 'true') === 'true',
            )
          : client;

        return new MinioStorageService(
          client,
          config.get<string>('MINIO_BUCKET', 'florapin'),
          config.get<number>('STORAGE_PRESIGN_EXPIRES', 600),
          region,
          presignClient,
          // Lecture : URLs persistées en local par l'app (device-first), donc
          // longue durée (défaut 7 jours = maximum SigV4) pour qu'une fleur
          // synchronisée reste visible entre deux synchros.
          config.get<number>('STORAGE_DOWNLOAD_PRESIGN_EXPIRES', 604800),
        );
      },
    },
  ],
  exports: [StorageService],
})
export class StorageModule {}
