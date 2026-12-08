import { Injectable } from '@nestjs/common';
import { randomUUID } from 'crypto';
import { PresignedUpload, StorageService, StoredObject } from './storage.service';

/**
 * Implémentation de remplacement (placeholder) du stockage objet.
 */
@Injectable()
export class StubStorageService extends StorageService {
  private static readonly EXPIRES_IN = 600;
  private readonly objects = new Map<string, Buffer>();

  buildKey(ownerId: string, extension: string): string {
    return `flowers/${ownerId}/${randomUUID()}.${extension}`;
  }

  buildContentKey(ownerId: string, sha256: string, extension: string): string {
    return `flowers/${ownerId}/${sha256}.${extension}`;
  }

  async presignUpload(key: string): Promise<PresignedUpload> {
    return {
      url: `https://storage.invalid/${key}?upload=stub`,
      method: 'PUT',
      expiresIn: StubStorageService.EXPIRES_IN,
    };
  }

  async putObject(
    key: string,
    body: Buffer,
    _contentType: string,
  ): Promise<void> {
    this.objects.set(key, Buffer.from(body));
  }

  async presignDownload(key: string): Promise<string> {
    return `https://storage.invalid/${key}?download=stub`;
  }

  async getObject(key: string): Promise<Buffer> {
    const found = this.objects.get(key);
    if (!found) {
      throw new Error(`Objet absent en stub : ${key}`);
    }
    return Buffer.from(found);
  }

  async delete(key: string): Promise<void> {
    this.objects.delete(key);
  }

  async list(_prefix = ''): Promise<StoredObject[]> {
    return [...this.objects.keys()].map((key) => ({
      key,
      lastModified: new Date(0),
    }));
  }
}
