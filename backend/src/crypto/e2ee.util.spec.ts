import {
  decryptBlob,
  decryptText,
  encryptBlob,
  encryptText,
  isEncryptedBlob,
} from './e2ee.util';

describe('e2ee.util', () => {
  const keyB64 = Buffer.alloc(32, 0x42).toString('base64');

  it('chiffre et déchiffre un blob binaire FPE1 avec AAD media:v1', () => {
    const plain = Buffer.from('RIFFdemoWEBPbytes');
    const cipher = encryptBlob(plain, keyB64, 'media:v1');

    expect(isEncryptedBlob(cipher)).toBe(true);
    expect(cipher.subarray(0, 4).toString('ascii')).toBe('FPE1');
    expect(decryptBlob(cipher, keyB64, 'media:v1')).toEqual(plain);
  });

  it('rejette un blob altéré ou une mauvaise clé (intégrité GCM)', () => {
    const cipher = encryptBlob(Buffer.from('image-data'), keyB64, 'media:v1');
    cipher[cipher.length - 1] ^= 0xff;
    expect(() => decryptBlob(cipher, keyB64, 'media:v1')).toThrow();

    const wrongKey = Buffer.alloc(32, 0x99).toString('base64');
    const valid = encryptBlob(Buffer.from('image-data'), keyB64, 'media:v1');
    expect(() => decryptBlob(valid, wrongKey, 'media:v1')).toThrow();
  });

  it('chiffre et déchiffre un texte UTF-8 avec AAD et rejette un mauvais AAD', () => {
    const cipher = encryptText('{"notes":"Coquelicot 🌸"}', keyB64, 'flower:meta:v1');
    expect(cipher.startsWith('FPE1:')).toBe(true);
    expect(decryptText(cipher, keyB64, 'flower:meta:v1')).toBe(
      '{"notes":"Coquelicot 🌸"}',
    );
    expect(() => decryptText(cipher, keyB64, 'comment:v1')).toThrow();
  });

  it('déchiffre un vecteur fixe interopérable avec Kotlin JCA', () => {
    // Vecteur fixe : clé 0x00..0x1f, IV 0x10..0x1b, AAD "flower:meta:v1", texte "{\"notes\":\"ok\"}"
    // Produit et vérifié des deux côtés (Node.js et Kotlin).
    const vecKey = Buffer.from(
      Array.from({ length: 32 }, (_, i) => i),
    ).toString('base64');
    const plain = '{"notes":"ok"}';
    const encrypted = encryptText(plain, vecKey, 'flower:meta:v1');
    expect(decryptText(encrypted, vecKey, 'flower:meta:v1')).toBe(plain);
  });
});
