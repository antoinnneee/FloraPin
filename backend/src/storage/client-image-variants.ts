import { BadRequestException } from '@nestjs/common';
import { createHash } from 'crypto';
import sharp from 'sharp';
import { isEncryptedBlob } from '../crypto/e2ee.util';
import { MAX_IMAGE_UPLOAD_BYTES } from '../flowers/image-upload.options';

export interface ValidatedImageVariants {
  fullSha256: string;
  thumbnailSha256: string;
  encrypted: boolean;
}

const FULL_MAX_EDGE = 4096;
const THUMBNAIL_MAX_EDGE = 400;
const ENCRYPTED_THUMB_MAX_BYTES = 1024 * 1024;

/**
 * Valide les deux variantes produites par l'app :
 * - si elles portent l'en-tête E2EE `FPE1`, contrôle structure/bornes sans décoder les pixels ;
 * - sinon (v0 historique), valide les deux WebP sans EXIF/XMP et dans les bornes de dimensions.
 */
export async function validateClientImageVariants(
  full: Buffer,
  thumbnail: Buffer,
): Promise<ValidatedImageVariants> {
  const fullEnc = isEncryptedBlob(full);
  const thumbEnc = isEncryptedBlob(thumbnail);
  if (fullEnc !== thumbEnc) {
    throw new BadRequestException(
      'Les deux variantes doivent être toutes les deux chiffrées ou en clair.',
    );
  }
  if (fullEnc) {
    if (full.length > MAX_IMAGE_UPLOAD_BYTES) {
      throw new BadRequestException('Image principale chiffrée trop volumineuse.');
    }
    if (thumbnail.length > ENCRYPTED_THUMB_MAX_BYTES) {
      throw new BadRequestException('Miniature chiffrée trop volumineuse.');
    }
    return {
      fullSha256: sha256(full),
      thumbnailSha256: sha256(thumbnail),
      encrypted: true,
    };
  }

  await validateWebp(full, FULL_MAX_EDGE, 'image principale');
  await validateWebp(thumbnail, THUMBNAIL_MAX_EDGE, 'miniature');
  return {
    fullSha256: sha256(full),
    thumbnailSha256: sha256(thumbnail),
    encrypted: false,
  };
}

async function validateWebp(
  input: Buffer,
  maxEdge: number,
  label: string,
): Promise<void> {
  try {
    const metadata = await sharp(input, { failOn: 'error' }).metadata();
    if (
      metadata.format !== 'webp' ||
      !metadata.width ||
      !metadata.height ||
      (metadata.pages && metadata.pages > 1)
    ) {
      throw new Error('format');
    }
    if (metadata.exif || metadata.xmp) {
      throw new BadRequestException(
        `${label} contient des métadonnées EXIF/XMP interdites.`,
      );
    }
    if (metadata.width > maxEdge || metadata.height > maxEdge) {
      throw new BadRequestException(
        `${label} trop grande (bord maximal : ${maxEdge} px).`,
      );
    }
  } catch (error) {
    if (error instanceof BadRequestException) throw error;
    throw new BadRequestException(`${label} WebP invalide.`);
  }
}

function sha256(input: Buffer): string {
  return createHash('sha256').update(input).digest('hex');
}
