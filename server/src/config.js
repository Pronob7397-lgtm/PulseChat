import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const SERVER_ROOT = path.resolve(__dirname, '..');

export const VERSION = '1.0.0';
export const MAX_UPLOAD_BYTES = 100 * 1024 * 1024; // 100 MB
export const MAX_TEXT_LENGTH = 4000;
export const MAX_BIO_LENGTH = 280;
export const MAX_DISPLAY_NAME_LENGTH = 64;
export const USERNAME_REGEX = /^[a-z0-9_]{3,24}$/;
export const TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 days

export function createConfig(overrides = {}) {
  const port = overrides.port ?? Number.parseInt(process.env.PORT ?? '3000', 10);
  const host = overrides.host ?? process.env.HOST ?? '0.0.0.0';
  const dataDir = path.resolve(
    overrides.dataDir ?? process.env.DATA_DIR ?? path.join(SERVER_ROOT, 'data')
  );
  const uploadsDir = path.join(dataDir, 'uploads');
  const dbPath = path.join(dataDir, 'pulsechat.sqlite');
  const secretPath = path.join(dataDir, '.token_secret');

  fs.mkdirSync(uploadsDir, { recursive: true });

  return {
    port: Number.isNaN(port) ? 3000 : port,
    host,
    dataDir,
    uploadsDir,
    dbPath,
    secretPath,
    maxUploadBytes: overrides.maxUploadBytes ?? MAX_UPLOAD_BYTES,
    tokenTtlMs: overrides.tokenTtlMs ?? TOKEN_TTL_MS,
  };
}
