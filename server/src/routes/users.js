import { MAX_BIO_LENGTH, MAX_DISPLAY_NAME_LENGTH } from '../config.js';

export function registerUsersRoutes(router, { db, requireAuth, wsHub }) {
  router.get('/api/users/me', requireAuth, (req, res) => {
    return res.json(db.toUserDto(req.user, wsHub.isUserOnline));
  });

  router.patch('/api/users/me', requireAuth, (req, res) => {
    let displayName = req.user.display_name;
    let bio = req.user.bio ?? '';

    if (req.body?.display_name !== undefined) {
      if (typeof req.body.display_name !== 'string') {
        return res.status(400).json({ error: 'display_name must be a string' });
      }
      const trimmed = req.body.display_name.trim();
      if (!trimmed) {
        return res.status(400).json({ error: 'display_name cannot be empty' });
      }
      if (trimmed.length > MAX_DISPLAY_NAME_LENGTH) {
        return res
          .status(400)
          .json({ error: `display_name must be at most ${MAX_DISPLAY_NAME_LENGTH} characters` });
      }
      displayName = trimmed;
    }

    if (req.body?.bio !== undefined) {
      if (typeof req.body.bio !== 'string') {
        return res.status(400).json({ error: 'bio must be a string' });
      }
      const trimmed = req.body.bio.trim();
      if (trimmed.length > MAX_BIO_LENGTH) {
        return res.status(400).json({ error: `bio must be at most ${MAX_BIO_LENGTH} characters` });
      }
      bio = trimmed;
    }

    const updated = db.updateUserProfile(req.user.id, displayName, bio);
    return res.json(db.toUserDto(updated, wsHub.isUserOnline));
  });

  router.get('/api/users/search', requireAuth, (req, res) => {
    const q = typeof req.query.q === 'string' ? req.query.q : '';
    const rows = db.searchUsers(req.user.id, q);
    return res.json({
      users: rows.map((row) => db.toUserDto(row, wsHub.isUserOnline)),
    });
  });
}
