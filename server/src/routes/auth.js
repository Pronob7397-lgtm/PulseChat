import {
  MAX_DISPLAY_NAME_LENGTH,
  USERNAME_REGEX,
} from '../config.js';
import {
  createToken,
  hashPassword,
  pickAvatarColor,
  randomId,
  verifyPassword,
} from '../crypto.js';

export function registerAuthRoutes(router, { db, secret, tokenTtlMs, wsHub }) {
  router.post('/api/auth/register', (req, res) => {
    const rawUsername = req.body?.username;
    const rawDisplayName = req.body?.display_name;
    const password = req.body?.password;

    if (typeof rawUsername !== 'string') {
      return res.status(400).json({ error: 'Username is required' });
    }
    const username = rawUsername.trim().toLowerCase();
    if (!USERNAME_REGEX.test(username)) {
      return res.status(400).json({
        error: 'Username must be 3-24 characters using only lowercase letters, numbers, and underscores',
      });
    }

    if (typeof password !== 'string' || password.length < 6) {
      return res.status(400).json({ error: 'Password must be at least 6 characters' });
    }
    if (password.length > 256) {
      return res.status(400).json({ error: 'Password is too long' });
    }

    let displayName = username;
    if (typeof rawDisplayName === 'string' && rawDisplayName.trim().length > 0) {
      displayName = rawDisplayName.trim();
      if (displayName.length > MAX_DISPLAY_NAME_LENGTH) {
        return res
          .status(400)
          .json({ error: `Display name must be at most ${MAX_DISPLAY_NAME_LENGTH} characters` });
      }
    }

    const existing = db.findUserByUsername(username);
    if (existing) {
      return res.status(409).json({ error: 'Username is already taken' });
    }

    const now = Date.now();
    const id = randomId();
    const passwordHash = hashPassword(password);
    const avatarColor = pickAvatarColor(username);

    let user;
    try {
      user = db.createUser({
        id,
        username,
        displayName,
        avatarColor,
        passwordHash,
        now,
      });
    } catch (err) {
      if (String(err.message).includes('UNIQUE')) {
        return res.status(409).json({ error: 'Username is already taken' });
      }
      throw err;
    }

    const token = createToken(user.id, secret, tokenTtlMs);
    return res.status(201).json({
      token,
      user: db.toUserDto(user, wsHub.isUserOnline),
    });
  });

  router.post('/api/auth/login', (req, res) => {
    const rawUsername = req.body?.username;
    const password = req.body?.password;

    if (typeof rawUsername !== 'string' || typeof password !== 'string') {
      return res.status(401).json({ error: 'Invalid username or password' });
    }

    const username = rawUsername.trim().toLowerCase();
    const user = db.findUserByUsername(username);
    if (!user || !verifyPassword(password, user.password_hash)) {
      return res.status(401).json({ error: 'Invalid username or password' });
    }

    const token = createToken(user.id, secret, tokenTtlMs);
    return res.status(200).json({
      token,
      user: db.toUserDto(user, wsHub.isUserOnline),
    });
  });
}
