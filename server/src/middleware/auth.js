import { extractBearerToken, verifyToken } from '../crypto.js';

/**
 * Authenticates requests via Authorization: Bearer <token>.
 * When allowQueryToken is true, also accepts ?token=<token> (used by /api/media/:filename).
 */
export function createAuthMiddleware({ db, secret, allowQueryToken = false }) {
  return (req, res, next) => {
    let token = extractBearerToken(req.headers.authorization);
    if (!token && allowQueryToken && typeof req.query.token === 'string') {
      token = req.query.token.trim() || null;
    }

    if (!token) {
      return res.status(401).json({ error: 'Authentication required' });
    }

    const payload = verifyToken(token, secret);
    if (!payload) {
      return res.status(401).json({ error: 'Invalid or expired token' });
    }

    const user = db.findUserById(payload.sub);
    if (!user) {
      return res.status(401).json({ error: 'User not found' });
    }

    req.user = user;
    return next();
  };
}
