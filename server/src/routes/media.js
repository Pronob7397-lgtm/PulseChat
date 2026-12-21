import {
  getMimeFromFilename,
  resolveMediaPath,
  streamMediaFile,
} from '../media.js';

export function registerMediaRoutes(router, { db, requireMediaAuth, uploadsDir }) {
  router.get('/api/media/:filename', requireMediaAuth, (req, res) => {
    const filename = req.params.filename;
    const filePath = resolveMediaPath(uploadsDir, filename);
    if (!filePath) {
      return res.status(400).json({ error: 'Invalid media filename' });
    }

    const record = db.getMessageByMediaFilename(filename);
    const contentType = record?.media_mime ?? getMimeFromFilename(filename);
    return streamMediaFile(req, res, filePath, contentType);
  });
}
