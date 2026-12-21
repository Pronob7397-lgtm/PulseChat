import crypto from 'node:crypto';
import fs from 'node:fs';

const SCRYPT_KEYLEN = 64;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1 };

const AVATAR_PALETTE = [
  '#E11D48', // rose
  '#DB2777', // pink
  '#C026D3', // fuchsia
  '#9333EA', // purple
  '#7C3AED', // violet
  '#4F46E5', // indigo
  '#2563EB', // blue
  '#0284C7', // sky
  '#0891B2', // cyan
  '#0D9488', // teal
  '#059669', // emerald
  '#16A34A', // green
  '#CA8A04', // amber
  '#EA580C', // orange
];

/**
 * Loads or generates a persisted HMAC secret for bearer tokens.
 */
export function loadOrCreateSecret(secretPath) {
  if (fs.existsSync(secretPath)) {
    const existing = fs.readFileSync(secretPath, 'utf8').trim();
    if (existing.length >= 32) {
      return Buffer.from(existing, 'hex');
    }
  }
  const secret = crypto.randomBytes(32);
  fs.writeFileSync(secretPath, secret.toString('hex'), { mode: 0o600 });
  return secret;
}

/**
 * Hashes a password with Node's built-in scrypt and a random 16-byte salt.
 * Format: scrypt$<saltHex>$<hashHex>
 */
export function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const derived = crypto.scryptSync(password, salt, SCRYPT_KEYLEN, SCRYPT_OPTIONS);
  return `scrypt$${salt.toString('hex')}$${derived.toString('hex')}`;
}

/**
 * Verifies a password against a stored scrypt hash using timing-safe comparison.
 */
export function verifyPassword(password, storedHash) {
  if (typeof password !== 'string' || typeof storedHash !== 'string') {
    return false;
  }
  const parts = storedHash.split('$');
  if (parts.length !== 3 || parts[0] !== 'scrypt') {
    return false;
  }
  try {
    const salt = Buffer.from(parts[1], 'hex');
    const expected = Buffer.from(parts[2], 'hex');
    const actual = crypto.scryptSync(password, salt, expected.length, SCRYPT_OPTIONS);
    return expected.length === actual.length && crypto.timingSafeEqual(expected, actual);
  } catch {
    return false;
  }
}

/**
 * Signs an HMAC-SHA256 bearer token with user id and expiry.
 * Format: <base64url(payload)>.<base64url(hmac)>
 */
export function createToken(userId, secret, ttlMs) {
  const now = Date.now();
  const payload = {
    sub: userId,
    iat: now,
    exp: now + ttlMs,
    jti: crypto.randomBytes(8).toString('hex'),
  };
  const encoded = Buffer.from(JSON.stringify(payload)).toString('base64url');
  const sig = crypto.createHmac('sha256', secret).update(encoded).digest('base64url');
  return `${encoded}.${sig}`;
}

/**
 * Verifies an HMAC-SHA256 bearer token and returns { sub, iat, exp } or null.
 */
export function verifyToken(token, secret) {
  if (typeof token !== 'string' || !token) {
    return null;
  }
  const dotIdx = token.indexOf('.');
  if (dotIdx <= 0 || dotIdx === token.length - 1 || token.indexOf('.', dotIdx + 1) !== -1) {
    return null;
  }
  const encoded = token.slice(0, dotIdx);
  const sig = token.slice(dotIdx + 1);

  try {
    const expectedSig = crypto.createHmac('sha256', secret).update(encoded).digest();
    const actualSig = Buffer.from(sig, 'base64url');
    if (expectedSig.length !== actualSig.length || !crypto.timingSafeEqual(expectedSig, actualSig)) {
      return null;
    }
    const payload = JSON.parse(Buffer.from(encoded, 'base64url').toString('utf8'));
    if (
      !payload ||
      typeof payload.sub !== 'string' ||
      typeof payload.exp !== 'number' ||
      Date.now() > payload.exp
    ) {
      return null;
    }
    return payload;
  } catch {
    return null;
  }
}

/**
 * Picks a pleasing hex avatar color deterministically seeded from the username.
 */
export function pickAvatarColor(username) {
  const hash = crypto.createHash('sha256').update(username).digest();
  return AVATAR_PALETTE[hash[0] % AVATAR_PALETTE.length];
}

export function extractBearerToken(headerValue) {
  if (typeof headerValue !== 'string') return null;
  const match = /^Bearer\s+(\S+)$/i.exec(headerValue.trim());
  return match ? match[1] : null;
}

export function randomId() {
  return crypto.randomUUID();
}
