import {
  createCipheriv,
  createDecipheriv,
  randomBytes,
} from 'crypto';

export const BLOB_MAGIC = Buffer.from('FPE1', 'ascii');
export const TEXT_PREFIX = 'FPE1:';
const IV_LENGTH = 12;
const TAG_LENGTH = 16;
const KEY_LENGTH = 32;

export function isEncryptedBlob(buf: Buffer): boolean {
  return (
    buf.length >= BLOB_MAGIC.length + IV_LENGTH + TAG_LENGTH &&
    buf.subarray(0, BLOB_MAGIC.length).equals(BLOB_MAGIC)
  );
}

export function isEncryptedText(value: string | null | undefined): boolean {
  return typeof value === 'string' && value.startsWith(TEXT_PREFIX);
}

export function decodeAesKey(keyB64: string): Buffer {
  const key = Buffer.from(keyB64, 'base64');
  if (key.length !== KEY_LENGTH) {
    throw new Error('Clé AES-256 invalide (32 octets attendus).');
  }
  return key;
}

export function encryptBlob(
  plain: Buffer,
  keyB64: string,
  aad = 'media:v1',
): Buffer {
  const key = decodeAesKey(keyB64);
  const iv = randomBytes(IV_LENGTH);
  const cipher = createCipheriv('aes-256-gcm', key, iv);
  cipher.setAAD(Buffer.from(aad, 'utf8'));
  const encrypted = Buffer.concat([cipher.update(plain), cipher.final()]);
  const tag = cipher.getAuthTag();
  return Buffer.concat([BLOB_MAGIC, iv, encrypted, tag]);
}

export function decryptBlob(
  buf: Buffer,
  keyB64: string,
  aad = 'media:v1',
): Buffer {
  if (!isEncryptedBlob(buf)) {
    throw new Error('Blob chiffré FPE1 invalide.');
  }
  const key = decodeAesKey(keyB64);
  const ivStart = BLOB_MAGIC.length;
  const ctStart = ivStart + IV_LENGTH;
  const tagStart = buf.length - TAG_LENGTH;
  const iv = buf.subarray(ivStart, ctStart);
  const ciphertext = buf.subarray(ctStart, tagStart);
  const tag = buf.subarray(tagStart);

  const decipher = createDecipheriv('aes-256-gcm', key, iv);
  decipher.setAAD(Buffer.from(aad, 'utf8'));
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
}

export function encryptText(
  plain: string,
  keyB64: string,
  aad: string,
): string {
  const key = decodeAesKey(keyB64);
  const iv = randomBytes(IV_LENGTH);
  const cipher = createCipheriv('aes-256-gcm', key, iv);
  cipher.setAAD(Buffer.from(aad, 'utf8'));
  const encrypted = Buffer.concat([
    cipher.update(Buffer.from(plain, 'utf8')),
    cipher.final(),
  ]);
  const tag = cipher.getAuthTag();
  return TEXT_PREFIX + Buffer.concat([iv, encrypted, tag]).toString('base64');
}

export function decryptText(
  encoded: string,
  keyB64: string,
  aad: string,
): string {
  if (!isEncryptedText(encoded)) {
    throw new Error('Texte chiffré FPE1 invalide.');
  }
  const raw = Buffer.from(encoded.slice(TEXT_PREFIX.length), 'base64');
  if (raw.length < IV_LENGTH + TAG_LENGTH) {
    throw new Error('Charge chiffrée FPE1 tronquée.');
  }
  const key = decodeAesKey(keyB64);
  const iv = raw.subarray(0, IV_LENGTH);
  const ciphertext = raw.subarray(IV_LENGTH, raw.length - TAG_LENGTH);
  const tag = raw.subarray(raw.length - TAG_LENGTH);

  const decipher = createDecipheriv('aes-256-gcm', key, iv);
  decipher.setAAD(Buffer.from(aad, 'utf8'));
  decipher.setAuthTag(tag);
  return Buffer.concat([
    decipher.update(ciphertext),
    decipher.final(),
  ]).toString('utf8');
}
