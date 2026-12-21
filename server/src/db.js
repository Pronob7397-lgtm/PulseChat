import { DatabaseSync } from 'node:sqlite';

function escapeLike(input) {
  return input.replace(/[\\%_]/g, (ch) => `\\${ch}`);
}

/**
 * Initializes the SQLite database using Node 22's built-in node:sqlite (DatabaseSync)
 * with WAL mode and foreign keys enabled.
 */
export function createDatabase(dbPath) {
  const db = new DatabaseSync(dbPath);

  db.exec(`
    PRAGMA journal_mode = WAL;
    PRAGMA foreign_keys = ON;
    PRAGMA busy_timeout = 5000;

    CREATE TABLE IF NOT EXISTS users (
      id TEXT PRIMARY KEY,
      username TEXT NOT NULL UNIQUE COLLATE NOCASE,
      display_name TEXT NOT NULL,
      bio TEXT NOT NULL DEFAULT '',
      avatar_color TEXT NOT NULL,
      password_hash TEXT NOT NULL,
      last_seen INTEGER NOT NULL,
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS conversations (
      id TEXT PRIMARY KEY,
      user1_id TEXT NOT NULL,
      user2_id TEXT NOT NULL,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL,
      FOREIGN KEY (user1_id) REFERENCES users(id) ON DELETE CASCADE,
      FOREIGN KEY (user2_id) REFERENCES users(id) ON DELETE CASCADE,
      UNIQUE (user1_id, user2_id),
      CHECK (user1_id < user2_id)
    );

    CREATE INDEX IF NOT EXISTS idx_conversations_user1 ON conversations(user1_id, updated_at DESC);
    CREATE INDEX IF NOT EXISTS idx_conversations_user2 ON conversations(user2_id, updated_at DESC);

    CREATE TABLE IF NOT EXISTS messages (
      id TEXT PRIMARY KEY,
      conversation_id TEXT NOT NULL,
      sender_id TEXT NOT NULL,
      type TEXT NOT NULL CHECK (type IN ('text', 'image', 'video')),
      text TEXT NOT NULL DEFAULT '',
      media_filename TEXT,
      media_mime TEXT,
      media_size INTEGER,
      media_name TEXT,
      client_temp_id TEXT,
      created_at INTEGER NOT NULL,
      read_at INTEGER,
      FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE,
      FOREIGN KEY (sender_id) REFERENCES users(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_messages_conv_created ON messages(conversation_id, created_at DESC);
    CREATE INDEX IF NOT EXISTS idx_messages_conv_unread ON messages(conversation_id, sender_id, read_at);
    CREATE INDEX IF NOT EXISTS idx_messages_media_filename ON messages(media_filename);
  `);

  const stmts = {
    countUsers: db.prepare('SELECT COUNT(*) AS count FROM users'),
    findUserById: db.prepare('SELECT * FROM users WHERE id = ?'),
    findUserByUsername: db.prepare('SELECT * FROM users WHERE username = ?'),
    insertUser: db.prepare(`
      INSERT INTO users (id, username, display_name, bio, avatar_color, password_hash, last_seen, created_at)
      VALUES (?, ?, ?, '', ?, ?, ?, ?)
    `),
    updateUserProfile: db.prepare(`
      UPDATE users SET display_name = ?, bio = ? WHERE id = ?
    `),
    updateLastSeen: db.prepare('UPDATE users SET last_seen = ? WHERE id = ?'),
    searchUsersEmpty: db.prepare(`
      SELECT * FROM users WHERE id != ? ORDER BY created_at DESC LIMIT 30
    `),
    searchUsersQuery: db.prepare(`
      SELECT * FROM users
      WHERE id != ?
        AND (LOWER(username) LIKE ? ESCAPE '\\' OR LOWER(display_name) LIKE ? ESCAPE '\\')
      ORDER BY
        CASE WHEN LOWER(username) = ? THEN 0
             WHEN LOWER(username) LIKE ? ESCAPE '\\' THEN 1
             ELSE 2 END,
        display_name ASC
      LIMIT 30
    `),
    findConversationById: db.prepare('SELECT * FROM conversations WHERE id = ?'),
    findConversationByUsers: db.prepare(
      'SELECT * FROM conversations WHERE user1_id = ? AND user2_id = ?'
    ),
    insertConversation: db.prepare(`
      INSERT INTO conversations (id, user1_id, user2_id, created_at, updated_at)
      VALUES (?, ?, ?, ?, ?)
    `),
    updateConversationUpdatedAt: db.prepare(
      'UPDATE conversations SET updated_at = ? WHERE id = ?'
    ),
    listConversationsForUser: db.prepare(`
      SELECT * FROM conversations
      WHERE user1_id = ? OR user2_id = ?
      ORDER BY updated_at DESC
    `),
    countUnread: db.prepare(`
      SELECT COUNT(*) AS count FROM messages
      WHERE conversation_id = ? AND sender_id != ? AND read_at IS NULL
    `),
    getLastMessage: db.prepare(`
      SELECT m.*, u.username AS sender_username
      FROM messages m
      JOIN users u ON u.id = m.sender_id
      WHERE m.conversation_id = ?
      ORDER BY m.created_at DESC, m.rowid DESC
      LIMIT 1
    `),
    getMessages: db.prepare(`
      SELECT m.*, u.username AS sender_username
      FROM messages m
      JOIN users u ON u.id = m.sender_id
      WHERE m.conversation_id = ?
      ORDER BY m.created_at DESC, m.rowid DESC
      LIMIT ?
    `),
    getMessagesBefore: db.prepare(`
      SELECT m.*, u.username AS sender_username
      FROM messages m
      JOIN users u ON u.id = m.sender_id
      WHERE m.conversation_id = ? AND m.created_at < ?
      ORDER BY m.created_at DESC, m.rowid DESC
      LIMIT ?
    `),
    getMessageById: db.prepare(`
      SELECT m.*, u.username AS sender_username
      FROM messages m
      JOIN users u ON u.id = m.sender_id
      WHERE m.id = ?
    `),
    getMessageByMediaFilename: db.prepare(
      'SELECT media_mime, media_name, media_size FROM messages WHERE media_filename = ? LIMIT 1'
    ),
    insertMessage: db.prepare(`
      INSERT INTO messages (
        id, conversation_id, sender_id, type, text,
        media_filename, media_mime, media_size, media_name,
        client_temp_id, created_at, read_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)
    `),
    markConversationRead: db.prepare(`
      UPDATE messages
      SET read_at = ?
      WHERE conversation_id = ? AND sender_id != ? AND read_at IS NULL
    `),
    deleteMessage: db.prepare('DELETE FROM messages WHERE id = ?'),
  };

  function toUserDto(row, isOnlineFn) {
    return {
      id: row.id,
      username: row.username,
      display_name: row.display_name,
      bio: row.bio ?? '',
      avatar_color: row.avatar_color,
      online: typeof isOnlineFn === 'function' ? Boolean(isOnlineFn(row.id)) : false,
      last_seen: row.last_seen,
    };
  }

  function toMessageDto(row) {
    return {
      id: row.id,
      conversation_id: row.conversation_id,
      sender_id: row.sender_id,
      sender_username: row.sender_username,
      type: row.type,
      text: row.text ?? '',
      media_url: row.media_filename ? `/api/media/${encodeURIComponent(row.media_filename)}` : null,
      media_mime: row.media_mime ?? null,
      media_size: row.media_size ?? null,
      media_name: row.media_name ?? null,
      created_at: row.created_at,
      read_by_other: row.read_at !== null && row.read_at !== undefined,
      client_temp_id: row.client_temp_id ?? null,
    };
  }

  function toConversationDto(convRow, viewerId, isOnlineFn) {
    const peerId = convRow.user1_id === viewerId ? convRow.user2_id : convRow.user1_id;
    const peerRow = stmts.findUserById.get(peerId);
    const lastMsgRow = stmts.getLastMessage.get(convRow.id);
    const unreadRow = stmts.countUnread.get(convRow.id, viewerId);

    return {
      id: convRow.id,
      peer: toUserDto(peerRow, isOnlineFn),
      last_message: lastMsgRow ? toMessageDto(lastMsgRow) : null,
      unread_count: Number(unreadRow?.count ?? 0),
      updated_at: convRow.updated_at,
    };
  }

  function getParticipantIds(convRow) {
    return [convRow.user1_id, convRow.user2_id];
  }

  function isParticipant(convRow, userId) {
    return convRow.user1_id === userId || convRow.user2_id === userId;
  }

  return {
    raw: db,
    close: () => db.close(),
    countUsers: () => Number(stmts.countUsers.get()?.count ?? 0),
    findUserById: (id) => stmts.findUserById.get(id) ?? null,
    findUserByUsername: (username) => stmts.findUserByUsername.get(username) ?? null,
    createUser: ({ id, username, displayName, avatarColor, passwordHash, now }) => {
      stmts.insertUser.run(id, username, displayName, avatarColor, passwordHash, now, now);
      return stmts.findUserById.get(id);
    },
    updateUserProfile: (id, displayName, bio) => {
      stmts.updateUserProfile.run(displayName, bio, id);
      return stmts.findUserById.get(id);
    },
    updateLastSeen: (id, lastSeen) => {
      stmts.updateLastSeen.run(lastSeen, id);
    },
    searchUsers: (excludeUserId, query) => {
      const trimmed = (query ?? '').trim().toLowerCase();
      if (!trimmed) {
        return stmts.searchUsersEmpty.all(excludeUserId);
      }
      const escaped = escapeLike(trimmed);
      const contains = `%${escaped}%`;
      const startsWith = `${escaped}%`;
      return stmts.searchUsersQuery.all(excludeUserId, contains, contains, trimmed, startsWith);
    },
    findConversationById: (id) => stmts.findConversationById.get(id) ?? null,
    findOrCreateConversation: ({ id, userAId, userBId, now }) => {
      const [user1Id, user2Id] = userAId < userBId ? [userAId, userBId] : [userBId, userAId];
      const existing = stmts.findConversationByUsers.get(user1Id, user2Id);
      if (existing) {
        return { conversation: existing, created: false };
      }
      stmts.insertConversation.run(id, user1Id, user2Id, now, now);
      return { conversation: stmts.findConversationById.get(id), created: true };
    },
    listConversationsForUser: (userId) => stmts.listConversationsForUser.all(userId, userId),
    getMessages: (conversationId, limit, before) => {
      const rows =
        before !== null && before !== undefined
          ? stmts.getMessagesBefore.all(conversationId, before, limit)
          : stmts.getMessages.all(conversationId, limit);
      return rows.reverse();
    },
    getMessageById: (id) => stmts.getMessageById.get(id) ?? null,
    getMessageByMediaFilename: (filename) =>
      stmts.getMessageByMediaFilename.get(filename) ?? null,
    createMessage: ({
      id,
      conversationId,
      senderId,
      type,
      text,
      mediaFilename = null,
      mediaMime = null,
      mediaSize = null,
      mediaName = null,
      clientTempId = null,
      createdAt,
    }) => {
      stmts.insertMessage.run(
        id,
        conversationId,
        senderId,
        type,
        text,
        mediaFilename,
        mediaMime,
        mediaSize,
        mediaName,
        clientTempId,
        createdAt
      );
      stmts.updateConversationUpdatedAt.run(createdAt, conversationId);
      return stmts.getMessageById.get(id);
    },
    markConversationRead: (conversationId, readerId, readAt) => {
      const result = stmts.markConversationRead.run(readAt, conversationId, readerId);
      return Number(result.changes ?? 0);
    },
    deleteMessage: (id, conversationId) => {
      stmts.deleteMessage.run(id);
      const last = stmts.getLastMessage.get(conversationId);
      if (last) {
        stmts.updateConversationUpdatedAt.run(last.created_at, conversationId);
      } else {
        const conv = stmts.findConversationById.get(conversationId);
        if (conv) {
          stmts.updateConversationUpdatedAt.run(conv.created_at, conversationId);
        }
      }
    },
    toUserDto,
    toMessageDto,
    toConversationDto,
    getParticipantIds,
    isParticipant,
  };
}
