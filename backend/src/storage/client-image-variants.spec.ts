import { BadRequestException } from '@nestjs/common';
import sharp from 'sharp';
import { encryptBlob } from '../crypto/e2ee.util';
import {
  FULL_MAX_EDGE,
  MAX_THUMBNAIL_BYTES,
  THUMBNAIL_MAX_EDGE,
  validateClientImageVariants,
} from './client-image-variants';

/** Ajoute un chunk RIFF (ex. EXIF, XMP , ANIM) à la fin d'un WebP valide. */
function appendRiffChunk(webp: Buffer, fourCc: string, payload: Buffer): Buffer {
  const paddedLength = payload.length + (payload.length % 2);
  const chunk = Buffer.alloc(8 + paddedLength);
  chunk.write(fourCc, 0, 4, 'ascii');
  chunk.writeUInt32LE(payload.length, 4);
  payload.copy(chunk, 8);

  const combined = Buffer.concat([webp, chunk]);
  combined.writeUInt32LE(combined.length - 8, 4);
  return combined;
}

describe('validateClientImageVariants', () => {
  it('accepte deux WebP propres et produit des SHA-256 stables', async () => {
    const full = await sharp({
      create: { width: 100, height: 80, channels: 3, background: '#4c8a55' },
    }).webp().toBuffer();
    const thumbnail = await sharp(full).resize(40, 32).webp().toBuffer();
    const result = await validateClientImageVariants(full, thumbnail);
    expect(result.fullSha256).toMatch(/^[a-f0-9]{64}$/);
    expect(result.thumbnailSha256).toMatch(/^[a-f0-9]{64}$/);
    expect(result.fullSha256).not.toBe(result.thumbnailSha256);
    expect(result.encrypted).toBe(false);
  });

  it('refuse un faux WebP', async () => {
    await expect(
      validateClientImageVariants(Buffer.from('x'), Buffer.from('y')),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('refuse un WebP contenant des métadonnées EXIF (fuite GPS potentielle)', async () => {
    const cleanThumb = await sharp({
      create: { width: 40, height: 32, channels: 3, background: '#4c8a55' },
    }).webp().toBuffer();
    const fullWithExif = await sharp({
      create: { width: 100, height: 80, channels: 3, background: '#4c8a55' },
    })
      .withExif({ IFD0: { Make: 'FloraTestCamera' } })
      .webp()
      .toBuffer();

    await expect(
      validateClientImageVariants(fullWithExif, cleanThumb),
    ).rejects.toThrow(/EXIF\/XMP/);
  });

  it('refuse un WebP contenant un chunk XMP injecté dans le conteneur RIFF', async () => {
    const cleanFull = await sharp({
      create: { width: 100, height: 80, channels: 3, background: '#4c8a55' },
    }).webp().toBuffer();
    const cleanThumb = await sharp(cleanFull).resize(40, 32).webp().toBuffer();
    const fullWithXmp = appendRiffChunk(
      cleanFull,
      'XMP ',
      Buffer.from('<x:xmpmeta>gps</x:xmpmeta>', 'utf8'),
    );

    await expect(
      validateClientImageVariants(fullWithXmp, cleanThumb),
    ).rejects.toThrow(/EXIF\/XMP/);
  });

  it('refuse un WebP animé (pages > 1 ou chunk ANIM)', async () => {
    const cleanThumb = await sharp({
      create: { width: 40, height: 32, channels: 3, background: '#4c8a55' },
    }).webp().toBuffer();
    const frame1 = Buffer.alloc(32 * 32 * 4, 50);
    const frame2 = Buffer.alloc(32 * 32 * 4, 200);
    const animated = await sharp(Buffer.concat([frame1, frame2]), {
      raw: { width: 32, height: 64, channels: 4, pageHeight: 32 },
    })
      .webp({ delay: [100, 100] })
      .toBuffer();

    await expect(
      validateClientImageVariants(animated, cleanThumb),
    ).rejects.toThrow(/animé/);
  });

  it(`refuse une image principale dépassant ${FULL_MAX_EDGE} px`, async () => {
    const oversized = await sharp({
      create: { width: FULL_MAX_EDGE + 1, height: 10, channels: 3, background: '#fff' },
    }).webp().toBuffer();
    const thumb = await sharp({
      create: { width: 40, height: 10, channels: 3, background: '#fff' },
    }).webp().toBuffer();

    await expect(
      validateClientImageVariants(oversized, thumb),
    ).rejects.toThrow(/bord maximal/);
  });

  it(`refuse une miniature dépassant ${THUMBNAIL_MAX_EDGE} px`, async () => {
    const full = await sharp({
      create: { width: 800, height: 600, channels: 3, background: '#fff' },
    }).webp().toBuffer();
    const oversizedThumb = await sharp({
      create: { width: THUMBNAIL_MAX_EDGE + 1, height: 100, channels: 3, background: '#fff' },
    }).webp().toBuffer();

    await expect(
      validateClientImageVariants(full, oversizedThumb),
    ).rejects.toThrow(/bord maximal/);
  });

  it('accepte deux blobs E2EE FPE1 valides et refuse un blob vide ou trop grand', async () => {
    const key = Buffer.alloc(32, 0x11).toString('base64');
    const full = encryptBlob(Buffer.from('full-webp'), key, 'media:v1');
    const thumbnail = encryptBlob(Buffer.from('thumb-webp'), key, 'media:v1');
    const result = await validateClientImageVariants(full, thumbnail);
    expect(result.encrypted).toBe(true);
    expect(result.fullSha256).toMatch(/^[a-f0-9]{64}$/);
    expect(result.thumbnailSha256).toMatch(/^[a-f0-9]{64}$/);

    const emptyPayload = encryptBlob(Buffer.alloc(0), key, 'media:v1');
    await expect(
      validateClientImageVariants(emptyPayload, thumbnail),
    ).rejects.toBeInstanceOf(BadRequestException);

    const hugeThumb = encryptBlob(
      Buffer.alloc(MAX_THUMBNAIL_BYTES + 64, 0x22),
      key,
      'media:v1',
    );
    await expect(
      validateClientImageVariants(full, hugeThumb),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('refuse un mélange chiffré / non chiffré', async () => {
    const key = Buffer.alloc(32, 0x11).toString('base64');
    const full = encryptBlob(Buffer.from('full-webp'), key, 'media:v1');
    const thumbnail = await sharp({
      create: { width: 40, height: 32, channels: 3, background: '#fff' },
    }).webp().toBuffer();
    await expect(
      validateClientImageVariants(full, thumbnail),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('conserve la définition originale de l’image principale dans les bornes (<= 4096 px)', async () => {
    const full = await sharp({
      create: { width: 4000, height: 1560, channels: 3, background: '#fff' },
    }).webp().toBuffer();
    const thumbnail = await sharp(full).resize(400, 156).webp().toBuffer();
    // `expect.stringMatching` est typé `any` : on le nomme une fois, typé.
    const sha256 = expect.stringMatching(/^[a-f0-9]{64}$/) as unknown as string;
    await expect(validateClientImageVariants(full, thumbnail)).resolves.toEqual({
      fullSha256: sha256,
      thumbnailSha256: sha256,
      encrypted: false,
    });
  });
});
