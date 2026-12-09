import { BadRequestException } from '@nestjs/common';
import { createHash } from 'crypto';
import sharp from 'sharp';
import { BLOB_MAGIC, isEncryptedBlob } from '../crypto/e2ee.util';
import { MAX_IMAGE_UPLOAD_BYTES } from '../flowers/image-upload.options';

export interface ValidatedImageVariants {
  fullSha256: string;
  thumbnailSha256: string;
  encrypted: boolean;
}

export const FULL_MAX_EDGE = 4096;
export const THUMBNAIL_MAX_EDGE = 400;
export const MAX_THUMBNAIL_BYTES = 1024 * 1024;
// En-tête FPE1 (4) + IV (12) + tag GCM (16) + au moins 1 octet chiffré.
const MIN_ENCRYPTED_PAYLOAD_BYTES = BLOB_MAGIC.length + 12 + 16 + 1;

const FORBIDDEN_RIFF_METADATA_CHUNKS = new Set(['EXIF', 'XMP ']);
const FORBIDDEN_RIFF_ANIMATION_CHUNKS = new Set(['ANIM', 'ANMF']);

/**
 * Valide les deux variantes produites par l'app :
 * - si elles portent l'en-tête E2EE `FPE1`, contrôle structure/bornes sans décoder les pixels ;
 * - sinon (v0 historique), valide les deux WebP sans EXIF/XMP/IPTC, non animés et dans les bornes de dimensions.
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
    if (
      full.length < MIN_ENCRYPTED_PAYLOAD_BYTES ||
      thumbnail.length < MIN_ENCRYPTED_PAYLOAD_BYTES
    ) {
      throw new BadRequestException('Variante chiffrée FPE1 incomplète.');
    }
    if (full.length > MAX_IMAGE_UPLOAD_BYTES) {
      throw new BadRequestException('Image principale chiffrée trop volumineuse.');
    }
    if (thumbnail.length > MAX_THUMBNAIL_BYTES) {
      throw new BadRequestException('Miniature chiffrée trop volumineuse.');
    }
    return {
      fullSha256: sha256(full),
      thumbnailSha256: sha256(thumbnail),
      encrypted: true,
    };
  }

  if (full.length > MAX_IMAGE_UPLOAD_BYTES) {
    throw new BadRequestException('Image principale trop volumineuse.');
  }
  if (thumbnail.length > MAX_THUMBNAIL_BYTES) {
    throw new BadRequestException('Miniature trop volumineuse.');
  }

  await validateWebp(full, FULL_MAX_EDGE, 'image principale');
  await validateWebp(thumbnail, THUMBNAIL_MAX_EDGE, 'miniature');
  return {
    fullSha256: sha256(full),
    thumbnailSha256: sha256(thumbnail),
    encrypted: false,
  };
}

/**
 * Inspecte directement les chunks RIFF/WEBP avant même le décodage libvips :
 * empêche le passage de chunks EXIF/XMP malformés ou de frames animées.
 */
function inspectWebpRiffChunks(input: Buffer, label: string): void {
  if (
    input.length < 12 ||
    input.subarray(0, 4).toString('ascii') !== 'RIFF' ||
    input.subarray(8, 12).toString('ascii') !== 'WEBP'
  ) {
    throw new BadRequestException(`${label} WebP invalide.`);
  }

  let offset = 12;
  while (offset + 8 <= input.length) {
    const fourCc = input.subarray(offset, offset + 4).toString('ascii');
    const chunkSize = input.readUInt32LE(offset + 4);
    const dataStart = offset + 8;
    const paddedSize = chunkSize + (chunkSize % 2);
    if (dataStart + chunkSize > input.length) {
      throw new BadRequestException(`${label} WebP tronqué.`);
    }
    if (FORBIDDEN_RIFF_METADATA_CHUNKS.has(fourCc)) {
      throw new BadRequestException(
        `${label} contient des métadonnées EXIF/XMP interdites.`,
      );
    }
    if (FORBIDDEN_RIFF_ANIMATION_CHUNKS.has(fourCc)) {
      throw new BadRequestException(`${label} WebP animé interdit.`);
    }
    offset = dataStart + paddedSize;
  }
}

async function validateWebp(
  input: Buffer,
  maxEdge: number,
  label: string,
): Promise<void> {
  inspectWebpRiffChunks(input, label);
  try {
    const metadata = await sharp(input, {
      failOn: 'error',
      limitInputPixels: maxEdge * maxEdge,
    }).metadata();
    if (
      metadata.format !== 'webp' ||
      !metadata.width ||
      !metadata.height
    ) {
      throw new Error('format');
    }
    if (metadata.pages && metadata.pages > 1) {
      throw new BadRequestException(`${label} WebP animé interdit.`);
    }
    if (metadata.exif || metadata.xmp || metadata.iptc) {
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
