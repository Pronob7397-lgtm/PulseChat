import { WS_STATE, acceptWebSocketUpgrade } from './http/ws-server.js';
import { verifyToken } from './crypto.js';

const HEARTBEAT_INTERVAL_MS = 30_000;

/**
 * Sets up the WebSocket hub at /ws?token=<token> with presence tracking,
 * typing forwarding, ping/pong, and targeted message broadcasts.
 */
export function createWsHub({ server, db, secret }) {
  /** @type {Map<string, Set<import('./http/ws-server.js').WsConnection>>} */
  const connections = new Map();

  function sendJson(ws, payload) {
    if (ws.readyState === WS_STATE.OPEN) {
      ws.send(JSON.stringify(payload));
    }
  }

  function isUserOnline(userId) {
    const sockets = connections.get(userId);
    return Boolean(sockets && sockets.size > 0);
  }

  function getOnlineUserIds() {
    return Array.from(connections.keys());
  }

  function sendToUsers(userIds, payload) {
    const unique = new Set(userIds);
    const data = JSON.stringify(payload);
    for (const userId of unique) {
      const sockets = connections.get(userId);
      if (!sockets) continue;
      for (const ws of sockets) {
        if (ws.readyState === WS_STATE.OPEN) {
          ws.send(data);
        }
      }
    }
  }

  function broadcastAll(payload, excludeSocket = null) {
    const data = JSON.stringify(payload);
    for (const sockets of connections.values()) {
      for (const ws of sockets) {
        if (ws !== excludeSocket && ws.readyState === WS_STATE.OPEN) {
          ws.send(data);
        }
      }
    }
  }

  function handleConnection(ws, user) {
    const userId = user.id;
    ws.isAlive = true;
    ws.userId = userId;

    const wasOnline = isUserOnline(userId);
    if (!connections.has(userId)) {
      connections.set(userId, new Set());
    }
    connections.get(userId).add(ws);

    const now = Date.now();
    db.updateLastSeen(userId, now);

    // Send initial connected handshake with currently online users
    sendJson(ws, {
      type: 'connected',
      user_id: userId,
      online_user_ids: getOnlineUserIds(),
    });

    // Notify everyone else if this user transitioned from offline -> online
    if (!wasOnline) {
      broadcastAll(
        {
          type: 'presence',
          user_id: userId,
          online: true,
          last_seen: now,
        },
        ws
      );
    }

    ws.on('pong', () => {
      ws.isAlive = true;
    });

    ws.on('message', (raw) => {
      let msg;
      try {
        msg = JSON.parse(raw.toString('utf8'));
      } catch {
        return;
      }
      if (!msg || typeof msg !== 'object') return;

      if (msg.type === 'ping') {
        sendJson(ws, { type: 'pong' });
        return;
      }

      if (msg.type === 'typing' && typeof msg.conversation_id === 'string') {
        const conv = db.findConversationById(msg.conversation_id);
        if (!conv || !db.isParticipant(conv, userId)) {
          return;
        }
        const peerId = conv.user1_id === userId ? conv.user2_id : conv.user1_id;
        sendToUsers([peerId], {
          type: 'typing',
          conversation_id: conv.id,
          user_id: userId,
          is_typing: Boolean(msg.is_typing),
        });
      }
    });

    ws.on('close', () => {
      const sockets = connections.get(userId);
      if (sockets) {
        sockets.delete(ws);
        if (sockets.size === 0) {
          connections.delete(userId);
          const lastSeen = Date.now();
          db.updateLastSeen(userId, lastSeen);
          broadcastAll({
            type: 'presence',
            user_id: userId,
            online: false,
            last_seen: lastSeen,
          });
        }
      }
    });

    ws.on('error', () => {
      // Errors are followed by close; suppress unhandled error events.
    });
  }

  function handleUpgrade(req, socket, head) {
    let url;
    try {
      url = new URL(req.url ?? '/', 'http://localhost');
    } catch {
      socket.write('HTTP/1.1 400 Bad Request\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
      socket.destroy();
      return;
    }

    if (url.pathname !== '/ws') {
      socket.write('HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
      socket.destroy();
      return;
    }

    const token = url.searchParams.get('token');
    const payload = verifyToken(token, secret);
    if (!payload) {
      socket.write('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
      socket.destroy();
      return;
    }

    const user = db.findUserById(payload.sub);
    if (!user) {
      socket.write('HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
      socket.destroy();
      return;
    }

    const ws = acceptWebSocketUpgrade(req, socket, head);
    if (!ws) return;
    handleConnection(ws, user);
  }

  server.on('upgrade', handleUpgrade);

  const heartbeat = setInterval(() => {
    for (const sockets of connections.values()) {
      for (const ws of sockets) {
        if (!ws.isAlive) {
          ws.terminate();
          continue;
        }
        ws.isAlive = false;
        ws.ping();
      }
    }
  }, HEARTBEAT_INTERVAL_MS);
  heartbeat.unref();

  function close() {
    clearInterval(heartbeat);
    server.off('upgrade', handleUpgrade);
    for (const sockets of connections.values()) {
      for (const ws of sockets) {
        ws.close(1001, 'Server shutting down');
      }
    }
    connections.clear();
  }

  return {
    isUserOnline,
    getOnlineUserIds,
    sendToUsers,
    broadcastAll,
    close,
  };
}
