import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { HttpError } from './router.js';

const HEADER_END = Buffer.from('\r\n\r\n');

function extractBoundary(contentType) {
  if (!contentType || typeof contentType !== 'string') return null;
  const match = /boundary=(?:"([^"]+)"|([^\s;]+))/i.exec(contentType);
  return match ? (match[1] ?? match[2]) : null;
}

function parsePartHeaders(headerBlock) {
  const headers = {};
  const lines = headerBlock.toString('utf8').split('\r\n');
  for (const line of lines) {
    const colon = line.indexOf(':');
    if (colon === -1) continue;
    const key = line.slice(0, colon).trim().toLowerCase();
    const value = line.slice(colon + 1).trim();
    headers[key] = value;
  }

  const disposition = headers['content-disposition'] ?? '';
  const nameMatch = /name="([^"]*)"/i.exec(disposition);
  const filenameMatch = /filename="([^"]*)"/i.exec(disposition);

  return {
    name: nameMatch ? nameMatch[1] : null,
    filename: filenameMatch ? filenameMatch[1] : null,
    contentType: headers['content-type'] ?? 'application/octet-stream',
  };
}

function writeChunk(stream, chunk) {
  return new Promise((resolve, reject) => {
    if (!chunk.length) return resolve();
    const ok = stream.write(chunk, (err) => {
      if (err) reject(err);
    });
    if (ok) resolve();
    else stream.once('drain', resolve);
  });
}

function closeStream(stream) {
  return new Promise((resolve, reject) => {
    stream.once('error', reject);
    stream.end(() => resolve());
  });
}

function unlinkQuietly(filePath) {
  if (!filePath) return;
  try {
    fs.unlinkSync(filePath);
  } catch (err) {
    if (err.code !== 'ENOENT') {
      console.warn('Failed to remove partial upload:', err.message);
    }
  }
}

/**
 * Streaming RFC 7578 multipart/form-data parser that writes uploaded files
 * straight to disk with size and MIME validation (never buffering whole videos in RAM).
 */
export async function parseMultipartUpload(
  req,
  {
    uploadsDir,
    fieldName = 'file',
    maxFileBytes = 100 * 1024 * 1024,
    maxFields = 10,
    maxFieldBytes = 64 * 1024,
    validateAndResolveFile,
  }
) {
  const boundary = extractBoundary(req.headers['content-type']);
  if (!boundary) {
    throw new HttpError(400, 'Missing multipart boundary');
  }

  fs.mkdirSync(uploadsDir, { recursive: true });

  const initialBoundary = Buffer.from(`--${boundary}`);
  const delim = Buffer.from(`\r\n--${boundary}`);
  const maxHeaderBytes = 16 * 1024;

  const fields = {};
  let fieldCount = 0;
  let uploadedFile = null;
  let activeFileStream = null;
  let activeFilePath = null;
  let activeFileSize = 0;
  let activeFileMeta = null;
  let activeFieldName = null;
  let activeFieldChunks = [];
  let activeFieldSize = 0;

  // States: 'preamble' | 'headers' | 'body' | 'done'
  let state = 'preamble';
  let buffer = Buffer.alloc(0);

  async function finalizePart() {
    if (activeFileStream) {
      await closeStream(activeFileStream);
      activeFileStream = null;
      uploadedFile = {
        ...activeFileMeta,
        size: activeFileSize,
        path: activeFilePath,
      };
      activeFilePath = null;
      activeFileMeta = null;
    } else if (activeFieldName !== null) {
      fields[activeFieldName] = Buffer.concat(activeFieldChunks).toString('utf8');
      activeFieldName = null;
      activeFieldChunks = [];
      activeFieldSize = 0;
    }
  }

  async function consumePartData(chunk) {
    if (!chunk.length) return;
    if (activeFileStream) {
      activeFileSize += chunk.length;
      if (activeFileSize > maxFileBytes) {
        throw new HttpError(413, 'File exceeds the 100 MB limit');
      }
      await writeChunk(activeFileStream, chunk);
    } else if (activeFieldName !== null) {
      activeFieldSize += chunk.length;
      if (activeFieldSize > maxFieldBytes) {
        throw new HttpError(400, 'Form field exceeds maximum size');
      }
      activeFieldChunks.push(chunk);
    }
  }

  function startPart(partHeaders) {
    if (partHeaders.filename !== null) {
      if (partHeaders.name !== fieldName) {
        throw new HttpError(400, `Unexpected file field "${partHeaders.name ?? ''}"`);
      }
      if (uploadedFile) {
        throw new HttpError(400, 'Only one file upload is allowed per message');
      }
      const resolved = validateAndResolveFile(partHeaders.contentType, partHeaders.filename);
      if (!resolved || !resolved.mime || !resolved.ext) {
        throw new HttpError(400, 'Only image/* and video/* uploads are allowed');
      }
      const filename = `${crypto.randomUUID()}${resolved.ext}`;
      activeFilePath = path.join(uploadsDir, filename);
      activeFileStream = fs.createWriteStream(activeFilePath);
      activeFileSize = 0;
      activeFileMeta = {
        filename,
        originalname: partHeaders.filename,
        mimetype: resolved.mime,
        normalizedMime: resolved.mime,
      };
    } else {
      fieldCount += 1;
      if (fieldCount > maxFields) {
        throw new HttpError(400, 'Too many form fields');
      }
      activeFieldName = partHeaders.name ?? '';
      activeFieldChunks = [];
      activeFieldSize = 0;
    }
  }

  try {
    for await (const rawChunk of req) {
      buffer = buffer.length ? Buffer.concat([buffer, rawChunk]) : rawChunk;

      while (state !== 'done') {
        if (state === 'preamble') {
          const idx = buffer.indexOf(initialBoundary);
          if (idx === -1) {
            if (buffer.length > initialBoundary.length + 16) {
              buffer = buffer.subarray(buffer.length - (initialBoundary.length + 16));
            }
            break;
          }
          const after = idx + initialBoundary.length;
          if (buffer.length < after + 2) break;
          const tail = buffer.subarray(after, after + 2).toString('ascii');
          if (tail === '--') {
            state = 'done';
            buffer = Buffer.alloc(0);
            break;
          }
          if (tail === '\r\n') {
            buffer = buffer.subarray(after + 2);
            state = 'headers';
            continue;
          }
          buffer = buffer.subarray(after);
          continue;
        }

        if (state === 'headers') {
          const headerEndIdx = buffer.indexOf(HEADER_END);
          if (headerEndIdx === -1) {
            if (buffer.length > maxHeaderBytes) {
              throw new HttpError(400, 'Multipart headers too large');
            }
            break;
          }
          const headerBlock = buffer.subarray(0, headerEndIdx);
          buffer = buffer.subarray(headerEndIdx + HEADER_END.length);
          const partHeaders = parsePartHeaders(headerBlock);
          startPart(partHeaders);
          state = 'body';
          continue;
        }

        if (state === 'body') {
          const delimIdx = buffer.indexOf(delim);
          if (delimIdx === -1) {
            // Keep enough trailing bytes to detect a boundary split across chunks
            const keep = delim.length + 4;
            if (buffer.length > keep) {
              const safeChunk = buffer.subarray(0, buffer.length - keep);
              buffer = buffer.subarray(buffer.length - keep);
              await consumePartData(safeChunk);
            }
            break;
          }

          const after = delimIdx + delim.length;
          if (buffer.length < after + 2) {
            // Wait for the next 2 bytes ("--" for end or "\r\n" for next part)
            break;
          }

          const partData = buffer.subarray(0, delimIdx);
          await consumePartData(partData);
          await finalizePart();

          const tail = buffer.subarray(after, after + 2).toString('ascii');
          if (tail === '--') {
            state = 'done';
            buffer = Buffer.alloc(0);
            break;
          }
          if (tail === '\r\n') {
            buffer = buffer.subarray(after + 2);
            state = 'headers';
            continue;
          }
          throw new HttpError(400, 'Malformed multipart boundary');
        }
      }
    }

    if (state !== 'done') {
      throw new HttpError(400, 'Unexpected end of multipart upload');
    }

    return { fields, file: uploadedFile };
  } catch (err) {
    if (activeFileStream) {
      activeFileStream.destroy();
      activeFileStream = null;
    }
    unlinkQuietly(activeFilePath);
    if (uploadedFile?.path) {
      unlinkQuietly(uploadedFile.path);
    }
    throw err;
  }
}
