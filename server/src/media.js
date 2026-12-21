import fs from 'node:fs';
import path from 'node:path';
import { parseMultipartUpload } from './http/multipart.js';

const MIME_TO_EXT = {
  'image/jpeg': '.jpg',
  'image/jpg': '.jpg',
  'image/png': '.png',
  'image/gif': '.gif',
  'image/webp': '.webp',
  'image/heic': '.heic',
  'image/heif': '.heif',
  'image/bmp': '.bmp',
  'image/avif': '.avif',
  'video/mp4': '.mp4',
  'video/webm': '.webm',
  'video/quicktime': '.mov',
  'video/x-matroska': '.mkv',
  'video/3gpp': '.3gp',
  'video/3gpp2': '.3g2',
  'video/mpeg': '.mpeg',
  'video/ogg': '.ogv',
  'video/x-msvideo': '.avi',
  'video/x-m4v': '.m4v',
};

const EXT_TO_MIME = {
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.png': 'image/png',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.heic': 'image/heic',
  '.heif': 'image/heif',
  '.bmp': 'image/bmp',
  '.avif': 'image/avif',
  '.mp4': 'video/mp4',
  '.m4v': 'video/mp4',
  '.webm': 'video/webm',
  '.mov': 'video/quicktime',
  '.mkv': 'video/x-matroska',
  '.3gp': 'video/3gpp',
  '.3g2': 'video/3gpp2',
  '.mpeg': 'video/mpeg',
  '.mpg': 'video/mpeg',
  '.ogv': 'video/ogg',
  '.avi': 'video/x-msvideo',
};

const SAFE_FILENAME_RE = /^[a-f0-9-]{36}\.[a-z0-9]{1,8}$/i;

export class UnsupportedMediaError extends Error {
  constructor(message) {
    super(message);
    this.name = 'UnsupportedMediaError';
    this.status = 400;
  }
}

export function normalizeMimeType(rawMime, originalName = '') {
  const mime = String(rawMime ?? '')
    .split(';')[0]
    .trim()
    .toLowerCase();

  if (mime === 'image/jpg') return 'image/jpeg';

  // Reject SVG or active content to prevent XSS
  if (mime === 'image/svg+xml') {
    return null;
  }

  if (mime.startsWith('image/') || mime.startsWith('video/')) {
    return mime;
  }

  // Fallback for clients that send application/octet-stream with a known image/video ext
  if (mime === 'application/octet-stream' || !mime) {
    const ext = path.extname(originalName).toLowerCase();
    return EXT_TO_MIME[ext] ?? null;
  }

  return null;
}

export function resolveSafeExtension(mime, originalName = '') {
  if (MIME_TO_EXT[mime]) {
    return MIME_TO_EXT[mime];
  }
  const origExt = path.extname(originalName).toLowerCase();
  if (EXT_TO_MIME[origExt] && EXT_TO_MIME[origExt].split('/')[0] === mime.split('/')[0]) {
    return origExt;
  }
  return mime.startsWith('video/') ? '.mp4' : '.bin';
}

export function sanitizeOriginalName(originalName) {
  const base = path.basename(String(originalName ?? 'media')).replace(/[\x00-\x1f\x7f]/g, '');
  return base.slice(0, 200) || 'media';
}

export function mimeToMessageType(mime) {
  if (mime.startsWith('image/')) return 'image';
  if (mime.startsWith('video/')) return 'video';
  return null;
}

export function createUploadMiddleware(uploadsDir, maxUploadBytes) {
  return async function handleUpload(req) {
    return parseMultipartUpload(req, {
      uploadsDir,
      fieldName: 'file',
      maxFileBytes: maxUploadBytes,
      maxFields: 10,
      maxFieldBytes: 64 * 1024,
      validateAndResolveFile: (rawMime, originalName) => {
        const mime = normalizeMimeType(rawMime, originalName);
        if (!mime) return null;
        return {
          mime,
          ext: resolveSafeExtension(mime, originalName),
        };
      },
    });
  };
}

/**
 * Validates that a requested media filename has no path traversal and resides in uploadsDir.
 */
export function resolveMediaPath(uploadsDir, filename) {
  if (typeof filename !== 'string' || !filename) {
    return null;
  }
  if (
    filename.includes('/') ||
    filename.includes('\\') ||
    filename.includes('..') ||
    filename.includes('\0') ||
    !SAFE_FILENAME_RE.test(filename)
  ) {
    return null;
  }
  const base = path.resolve(uploadsDir);
  const target = path.resolve(base, filename);
  if (!target.startsWith(`${base}${path.sep}`)) {
    return null;
  }
  return target;
}

export function getMimeFromFilename(filename) {
  const ext = path.extname(filename).toLowerCase();
  return EXT_TO_MIME[ext] ?? 'application/octet-stream';
}

export function removeMediaFileQuietly(uploadsDir, filename) {
  if (!filename) return;
  const target = resolveMediaPath(uploadsDir, filename);
  if (!target) return;
  try {
    fs.unlinkSync(target);
  } catch (err) {
    if (err.code !== 'ENOENT') {
      console.warn('Failed to remove media file:', err.message);
    }
  }
}

/**
 * Parses a single HTTP Range header ("bytes=start-end", "bytes=start-", or "bytes=-suffix").
 * Returns { start, end } on success, null if no valid single range, or 'unsatisfiable'.
 */
export function parseByteRange(rangeHeader, fileSize) {
  if (!rangeHeader || typeof rangeHeader !== 'string') {
    return null;
  }
  const match = /^bytes=(\d*)-(\d*)$/i.exec(rangeHeader.trim());
  if (!match) {
    return null;
  }
  const [, startStr, endStr] = match;
  if (startStr === '' && endStr === '') {
    return 'unsatisfiable';
  }
  if (fileSize === 0) {
    return 'unsatisfiable';
  }

  let start;
  let end;

  if (startStr === '') {
    // Suffix range: last N bytes
    const suffix = Number.parseInt(endStr, 10);
    if (!Number.isFinite(suffix) || suffix <= 0) {
      return 'unsatisfiable';
    }
    start = Math.max(fileSize - suffix, 0);
    end = fileSize - 1;
  } else {
    start = Number.parseInt(startStr, 10);
    if (!Number.isFinite(start) || start < 0 || start >= fileSize) {
      return 'unsatisfiable';
    }
    if (endStr === '') {
      end = fileSize - 1;
    } else {
      end = Number.parseInt(endStr, 10);
      if (!Number.isFinite(end) || end < start) {
        return 'unsatisfiable';
      }
      end = Math.min(end, fileSize - 1);
    }
  }

  return { start, end };
}

/**
 * Streams a media file with full HTTP 206 Partial Content byte-range support.
 */
export function streamMediaFile(req, res, filePath, contentType) {
  let stat;
  try {
    stat = fs.statSync(filePath);
    if (!stat.isFile()) {
      return res.status(404).json({ error: 'Media not found' });
    }
  } catch (err) {
    if (err.code === 'ENOENT') {
      return res.status(404).json({ error: 'Media not found' });
    }
    return res.status(500).json({ error: 'Failed to read media file' });
  }

  const totalSize = stat.size;
  res.setHeader('Content-Type', contentType);
  res.setHeader('Accept-Ranges', 'bytes');
  res.setHeader('Cache-Control', 'private, max-age=86400');
  res.setHeader('X-Content-Type-Options', 'nosniff');

  const rangeHeader = req.headers.range;
  if (rangeHeader) {
    const parsed = parseByteRange(rangeHeader, totalSize);
    if (parsed === 'unsatisfiable') {
      res.setHeader('Content-Range', `bytes */${totalSize}`);
      return res.status(416).end();
    }
    if (parsed) {
      const { start, end } = parsed;
      const chunkSize = end - start + 1;
      res.status(206);
      res.setHeader('Content-Range', `bytes ${start}-${end}/${totalSize}`);
      res.setHeader('Content-Length', String(chunkSize));

      if (req.method === 'HEAD') {
        return res.end();
      }
      const stream = fs.createReadStream(filePath, { start, end });
      stream.on('error', () => {
        if (!res.headersSent) res.status(500).end();
        else res.destroy();
      });
      res.on('close', () => stream.destroy());
      return stream.pipe(res);
    }
  }

  res.status(200);
  res.setHeader('Content-Length', String(totalSize));
  if (req.method === 'HEAD') {
    return res.end();
  }
  const stream = fs.createReadStream(filePath);
  stream.on('error', () => {
    if (!res.headersSent) res.status(500).end();
    else res.destroy();
  });
  res.on('close', () => stream.destroy());
  return stream.pipe(res);
}
