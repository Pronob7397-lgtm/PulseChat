import { removeMediaFileQuietly } from '../media.js';

export function registerMessagesRoutes(router, { db, requireAuth, uploadsDir, wsHub }) {
  router.delete('/api/messages/:id', requireAuth, (req, res) => {
    const msg = db.getMessageById(req.params.id);
    if (!msg) {
      return res.status(404).json({ error: 'Message not found' });
    }
    if (msg.sender_id !== req.user.id) {
      return res.status(403).json({ error: 'You can only delete your own messages' });
    }

    const conv = db.findConversationById(msg.conversation_id);
    db.deleteMessage(msg.id, msg.conversation_id);

    if (msg.media_filename) {
      removeMediaFileQuietly(uploadsDir, msg.media_filename);
    }

    if (conv) {
      wsHub.sendToUsers(db.getParticipantIds(conv), {
        type: 'message_deleted',
        message_id: msg.id,
        conversation_id: conv.id,
      });
    }

    return res.json({ deleted: true, id: msg.id });
  });
}
