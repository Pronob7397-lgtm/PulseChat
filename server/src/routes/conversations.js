import { MAX_TEXT_LENGTH } from '../config.js';
import { randomId } from '../crypto.js';
import {
  mimeToMessageType,
  normalizeMimeType,
  removeMediaFileQuietly,
  sanitizeOriginalName,
} from '../media.js';

export function registerConversationsRoutes(
  router,
  { db, requireAuth, handleUpload, uploadsDir, wsHub }
) {
  function loadAuthorizedConversation(req, res) {
    const conv = db.findConversationById(req.params.id);
    if (!conv) {
      res.status(404).json({ error: 'Conversation not found' });
      return null;
    }
    if (!db.isParticipant(conv, req.user.id)) {
      res.status(403).json({ error: 'Not a participant in this conversation' });
      return null;
    }
    return conv;
  }

  router.get('/api/conversations', requireAuth, (req, res) => {
    const rows = db.listConversationsForUser(req.user.id);
    const conversations = rows.map((row) =>
      db.toConversationDto(row, req.user.id, wsHub.isUserOnline)
    );
    return res.json({ conversations });
  });

  router.post('/api/conversations', requireAuth, (req, res) => {
    const rawUsername = req.body?.username;
    if (typeof rawUsername !== 'string' || !rawUsername.trim()) {
      return res.status(400).json({ error: 'username is required' });
    }
    const username = rawUsername.trim().toLowerCase();

    if (username === req.user.username.toLowerCase()) {
      return res.status(400).json({ error: 'Cannot start a conversation with yourself' });
    }

    const peer = db.findUserByUsername(username);
    if (!peer) {
      return res.status(404).json({ error: 'User not found' });
    }

    const { conversation, created } = db.findOrCreateConversation({
      id: randomId(),
      userAId: req.user.id,
      userBId: peer.id,
      now: Date.now(),
    });

    const dto = db.toConversationDto(conversation, req.user.id, wsHub.isUserOnline);
    return res.status(created ? 201 : 200).json(dto);
  });

  router.get('/api/conversations/:id/messages', requireAuth, (req, res) => {
    const conv = loadAuthorizedConversation(req, res);
    if (!conv) return;

    const rawLimit = Number.parseInt(String(req.query.limit ?? '50'), 10);
    const limit = Number.isFinite(rawLimit) ? Math.min(Math.max(rawLimit, 1), 200) : 50;

    let before = null;
    if (req.query.before !== undefined && req.query.before !== '') {
      const parsed = Number.parseInt(String(req.query.before), 10);
      if (!Number.isFinite(parsed) || parsed < 0) {
        return res.status(400).json({ error: 'before must be a valid timestamp in milliseconds' });
      }
      before = parsed;
    }

    const rows = db.getMessages(conv.id, limit, before);
    return res.json({
      messages: rows.map((row) => db.toMessageDto(row)),
    });
  });

  router.post('/api/conversations/:id/messages', requireAuth, async (req, res) => {
    const conv = loadAuthorizedConversation(req, res);
    if (!conv) return;

    let fields = req.body ?? {};
    let file = null;

    if (req.is('multipart/form-data')) {
      const parsed = await handleUpload(req);
      fields = parsed.fields;
      file = parsed.file;
    }

    const clientTempId =
      typeof fields?.client_temp_id === 'string' && fields.client_temp_id.trim()
        ? fields.client_temp_id.trim().slice(0, 128)
        : null;

    const rawText = typeof fields?.text === 'string' ? fields.text.trim() : '';
    if (rawText.length > MAX_TEXT_LENGTH) {
      if (file) {
        removeMediaFileQuietly(uploadsDir, file.filename);
      }
      return res.status(400).json({ error: `text must be at most ${MAX_TEXT_LENGTH} characters` });
    }

    let messageRow;
    const now = Date.now();

    if (file) {
      if (file.size === 0) {
        removeMediaFileQuietly(uploadsDir, file.filename);
        return res.status(400).json({ error: 'Uploaded file is empty' });
      }

      const mime = file.normalizedMime ?? normalizeMimeType(file.mimetype, file.originalname);
      const inferredType = mime ? mimeToMessageType(mime) : null;
      if (!mime || !inferredType) {
        removeMediaFileQuietly(uploadsDir, file.filename);
        return res.status(400).json({ error: 'Only image/* and video/* uploads are allowed' });
      }

      const requestedType =
        typeof fields?.type === 'string' ? fields.type.trim().toLowerCase() : '';
      if (requestedType && requestedType !== 'image' && requestedType !== 'video') {
        removeMediaFileQuietly(uploadsDir, file.filename);
        return res.status(400).json({ error: 'type must be "image" or "video"' });
      }

      messageRow = db.createMessage({
        id: randomId(),
        conversationId: conv.id,
        senderId: req.user.id,
        type: inferredType,
        text: rawText,
        mediaFilename: file.filename,
        mediaMime: mime,
        mediaSize: file.size,
        mediaName: sanitizeOriginalName(file.originalname),
        clientTempId,
        createdAt: now,
      });
    } else {
      if (!rawText) {
        return res.status(400).json({ error: 'text is required for text messages' });
      }
      messageRow = db.createMessage({
        id: randomId(),
        conversationId: conv.id,
        senderId: req.user.id,
        type: 'text',
        text: rawText,
        clientTempId,
        createdAt: now,
      });
    }

    const dto = db.toMessageDto(messageRow);
    const participants = db.getParticipantIds(conv);
    wsHub.sendToUsers(participants, {
      type: 'message_new',
      message: dto,
      conversation_id: conv.id,
    });

    return res.status(201).json(dto);
  });

  router.post('/api/conversations/:id/read', requireAuth, (req, res) => {
    const conv = loadAuthorizedConversation(req, res);
    if (!conv) return;

    const readAt = Date.now();
    db.markConversationRead(conv.id, req.user.id, readAt);

    const participants = db.getParticipantIds(conv);
    wsHub.sendToUsers(participants, {
      type: 'read_receipt',
      conversation_id: conv.id,
      user_id: req.user.id,
      read_at: readAt,
    });

    return res.json({
      read_at: readAt,
      conversation_id: conv.id,
    });
  });
}
