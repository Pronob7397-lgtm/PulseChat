/**
 * Minimal, dependency-free HTTP router and response helpers built on node:http.
 */

function compilePattern(pattern) {
  const paramNames = [];
  const escaped = pattern
    .replace(/\/+$/, '')
    .split('/')
    .map((segment) => {
      if (segment.startsWith(':')) {
        paramNames.push(segment.slice(1));
        return '([^/]+)';
      }
      return segment.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    })
    .join('/');
  return { regex: new RegExp(`^${escaped || '/'}$`), paramNames };
}

function normalizePath(p) {
  if (!p || p === '/') return '/';
  return p.length > 1 ? p.replace(/\/+$/, '') : p;
}

export class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.name = 'HttpError';
    this.status = status;
  }
}

export function readJsonBody(req, maxBytes = 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const contentType = String(req.headers['content-type'] ?? '').toLowerCase();
    if (!contentType.includes('application/json')) {
      return resolve({});
    }
    const chunks = [];
    let total = 0;
    let settled = false;

    const fail = (err) => {
      if (settled) return;
      settled = true;
      reject(err);
    };

    req.on('data', (chunk) => {
      if (settled) return;
      total += chunk.length;
      if (total > maxBytes) {
        req.destroy();
        return fail(new HttpError(413, 'Request body too large'));
      }
      chunks.push(chunk);
    });

    req.on('end', () => {
      if (settled) return;
      settled = true;
      const raw = Buffer.concat(chunks).toString('utf8').trim();
      if (!raw) return resolve({});
      try {
        const parsed = JSON.parse(raw);
        if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
          return reject(new HttpError(400, 'JSON body must be an object'));
        }
        return resolve(parsed);
      } catch {
        return reject(new HttpError(400, 'Invalid JSON body'));
      }
    });

    req.on('error', (err) => fail(err));
  });
}

export function enhanceResponse(res) {
  res.status = (code) => {
    res.statusCode = code;
    return res;
  };
  res.json = (payload) => {
    if (!res.headersSent) {
      res.setHeader('Content-Type', 'application/json; charset=utf-8');
    }
    res.end(JSON.stringify(payload));
    return res;
  };
  return res;
}

export function enhanceRequest(req) {
  const url = new URL(req.url ?? '/', 'http://localhost');
  req.path = normalizePath(url.pathname);
  req.query = Object.fromEntries(url.searchParams.entries());
  req.params = {};
  req.body = {};
  req.is = (type) => {
    const ct = String(req.headers['content-type'] ?? '').toLowerCase();
    return ct.includes(String(type).toLowerCase());
  };
  return req;
}

export function createRouter() {
  const routes = [];

  function addRoute(method, pattern, handlers) {
    const { regex, paramNames } = compilePattern(pattern);
    routes.push({ method, regex, paramNames, handlers });
  }

  return {
    get: (pattern, ...handlers) => addRoute('GET', pattern, handlers),
    post: (pattern, ...handlers) => addRoute('POST', pattern, handlers),
    patch: (pattern, ...handlers) => addRoute('PATCH', pattern, handlers),
    delete: (pattern, ...handlers) => addRoute('DELETE', pattern, handlers),

    match(method, pathname) {
      const normalizedMethod = method === 'HEAD' ? 'GET' : method;
      const normalizedPath = normalizePath(pathname);
      for (const route of routes) {
        if (route.method !== normalizedMethod) continue;
        const m = route.regex.exec(normalizedPath);
        if (!m) continue;
        const params = {};
        for (let i = 0; i < route.paramNames.length; i++) {
          try {
            params[route.paramNames[i]] = decodeURIComponent(m[i + 1]);
          } catch {
            params[route.paramNames[i]] = m[i + 1];
          }
        }
        return { handlers: route.handlers, params };
      }
      return null;
    },
  };
}

export async function runHandlers(handlers, req, res) {
  for (const handler of handlers) {
    if (res.writableEnded) return;
    let nextCalled = false;
    let nextError = null;
    const expectsNext = handler.length >= 3;

    if (expectsNext) {
      await new Promise((resolve, reject) => {
        const next = (err) => {
          if (err) {
            nextError = err;
            return reject(err);
          }
          nextCalled = true;
          resolve();
        };
        try {
          const maybePromise = handler(req, res, next);
          if (maybePromise && typeof maybePromise.then === 'function') {
            maybePromise.then(() => {
              if (!nextCalled && res.writableEnded) resolve();
            }, reject);
          } else if (!nextCalled && res.writableEnded) {
            resolve();
          }
        } catch (err) {
          reject(err);
        }
      });
      if (nextError) throw nextError;
      if (!nextCalled) return;
    } else {
      await handler(req, res);
    }
  }
}
