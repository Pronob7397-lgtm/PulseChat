import http from 'node:http';
import { VERSION, createConfig } from './config.js';
import { loadOrCreateSecret } from './crypto.js';
import { createDatabase } from './db.js';
import {
  HttpError,
  createRouter,
  enhanceRequest,
  enhanceResponse,
  readJsonBody,
  runHandlers,
} from './http/router.js';
import { UnsupportedMediaError, createUploadMiddleware } from './media.js';
import { createAuthMiddleware } from './middleware/auth.js';
import { registerAuthRoutes } from './routes/auth.js';
import { registerConversationsRoutes } from './routes/conversations.js';
import { registerMediaRoutes } from './routes/media.js';
import { registerMessagesRoutes } from './routes/messages.js';
import { registerUsersRoutes } from './routes/users.js';
import { createWsHub } from './ws.js';

/**
 * Creates a complete PulseChat HTTP + WebSocket server instance using only
 * Node.js 22 built-in modules (zero external dependencies).
 */
export function createPulseChatServer(overrides = {}) {
  const config = createConfig(overrides);
  const secret = loadOrCreateSecret(config.secretPath);
  const db = createDatabase(config.dbPath);
  const router = createRouter();

  const server = http.createServer(async (rawReq, rawRes) => {
    const req = enhanceRequest(rawReq);
    const res = enhanceResponse(rawRes);

    // Basic CORS support for local development & LAN clients
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PATCH, DELETE, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type, Range');
    res.setHeader('Access-Control-Expose-Headers', 'Content-Range, Accept-Ranges, Content-Length');

    if (req.method === 'OPTIONS') {
      res.statusCode = 204;
      res.end();
      return;
    }

    try {
      const matched = router.match(req.method ?? 'GET', req.path);
      if (!matched) {
        return res.status(404).json({ error: 'Not found' });
      }
      req.params = matched.params;

      if (
        (req.method === 'POST' || req.method === 'PATCH' || req.method === 'PUT') &&
        req.is('application/json')
      ) {
        req.body = await readJsonBody(req, 1024 * 1024);
      }

      await runHandlers(matched.handlers, req, res);
    } catch (err) {
      if (res.writableEnded) return;
      if (err instanceof HttpError || err instanceof UnsupportedMediaError) {
        if (!req.readableEnded && !res.headersSent) {
          res.setHeader('Connection', 'close');
        }
        return res.status(err.status).json({ error: err.message });
      }
      console.error('Unhandled server error:', err);
      if (!res.headersSent) {
        return res.status(500).json({ error: 'Internal server error' });
      }
      res.destroy();
    }
  });

  const wsHub = createWsHub({ server, db, secret });
  const handleUpload = createUploadMiddleware(config.uploadsDir, config.maxUploadBytes);

  const requireAuth = createAuthMiddleware({ db, secret, allowQueryToken: false });
  const requireMediaAuth = createAuthMiddleware({ db, secret, allowQueryToken: true });

  router.get('/api/health', (_req, res) => {
    res.json({
      status: 'ok',
      version: VERSION,
      users_count: db.countUsers(),
    });
  });

  registerAuthRoutes(router, { db, secret, tokenTtlMs: config.tokenTtlMs, wsHub });
  registerUsersRoutes(router, { db, requireAuth, wsHub });
  registerConversationsRoutes(router, {
    db,
    requireAuth,
    handleUpload,
    uploadsDir: config.uploadsDir,
    wsHub,
  });
  registerMessagesRoutes(router, {
    db,
    requireAuth,
    uploadsDir: config.uploadsDir,
    wsHub,
  });
  registerMediaRoutes(router, { db, requireMediaAuth, uploadsDir: config.uploadsDir });

  async function start() {
    await new Promise((resolve, reject) => {
      server.once('error', reject);
      server.listen(config.port, config.host, () => {
        server.off('error', reject);
        resolve();
      });
    });
    const addr = server.address();
    return {
      host: config.host,
      port: typeof addr === 'object' && addr ? addr.port : config.port,
    };
  }

  async function close() {
    wsHub.close();
    if (server.listening) {
      await new Promise((resolve) => server.close(() => resolve()));
    }
    db.close();
  }

  return { server, wsHub, db, config, start, close };
}
