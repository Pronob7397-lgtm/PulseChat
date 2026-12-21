import { describe, it, before, after } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { createPulseChatServer } from '../src/app.js';

function createWsClient(url) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(url);
    const queue = [];
    const waiters = [];

    ws.addEventListener('message', (event) => {
      const parsed = JSON.parse(String(event.data));
      const matchIdx = waiters.findIndex((w) => w.predicate(parsed));
      if (matchIdx !== -1) {
        const [waiter] = waiters.splice(matchIdx, 1);
        clearTimeout(waiter.timer);
        waiter.resolve(parsed);
      } else {
        queue.push(parsed);
      }
    });

    ws.waitFor = (predicate, timeoutMs = 4000) => {
      const existingIdx = queue.findIndex(predicate);
      if (existingIdx !== -1) {
        const [item] = queue.splice(existingIdx, 1);
        return Promise.resolve(item);
      }
      return new Promise((res, rej) => {
        const timer = setTimeout(() => {
          const idx = waiters.findIndex((w) => w.timer === timer);
          if (idx !== -1) waiters.splice(idx, 1);
          rej(new Error(`Timed out waiting for WS event after ${timeoutMs}ms`));
        }, timeoutMs);
        waiters.push({ predicate, resolve: res, timer });
      });
    };

    ws.addEventListener('open', () => resolve(ws), { once: true });
    ws.addEventListener('error', (err) => reject(err), { once: true });
  });
}

function closeWs(ws) {
  return new Promise((resolve) => {
    if (!ws || ws.readyState === WebSocket.CLOSED) return resolve();
    ws.addEventListener('close', () => resolve(), { once: true });
    ws.close();
  });
}

function expectWsUpgradeRejected(wsUrl) {
  const parsed = new URL(wsUrl);
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: parsed.hostname,
      port: parsed.port,
      path: `${parsed.pathname}${parsed.search}`,
      headers: {
        Connection: 'Upgrade',
        Upgrade: 'websocket',
        'Sec-WebSocket-Version': '13',
        'Sec-WebSocket-Key': crypto.randomBytes(16).toString('base64'),
      },
    });
    req.on('response', (res) => {
      res.resume();
      resolve(res.statusCode);
    });
    req.on('upgrade', (_res, socket) => {
      socket.destroy();
      reject(new Error('Expected WebSocket upgrade to be rejected'));
    });
    req.on('error', reject);
    req.end();
  });
}

describe('PulseChat server API & WebSocket', () => {
  let tmpDir;
  let instance;
  let baseUrl;
  let wsBaseUrl;

  let aliceToken;
  let aliceUser;
  let bobToken;
  let bobUser;
  let charlieToken;
  let conversationId;
  let uploadedImageFilename;
  let uploadedVideoFilename;
  let uploadedVideoBytes;
  let aliceWs;
  let bobWs;

  before(async () => {
    tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pulsechat-test-'));
    instance = createPulseChatServer({ port: 0, host: '127.0.0.1', dataDir: tmpDir });
    const { port } = await instance.start();
    baseUrl = `http://127.0.0.1:${port}`;
    wsBaseUrl = `ws://127.0.0.1:${port}/ws`;
  });

  after(async () => {
    await closeWs(aliceWs);
    await closeWs(bobWs);
    if (instance) {
      await instance.close();
    }
    if (tmpDir) {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    }
  });

  async function api(method, pathname, { token, body, headers = {} } = {}) {
    const reqHeaders = { ...headers };
    if (token) reqHeaders.Authorization = `Bearer ${token}`;
    let fetchBody = body;
    if (body && !(body instanceof FormData) && typeof body === 'object') {
      reqHeaders['Content-Type'] = 'application/json';
      fetchBody = JSON.stringify(body);
    }
    const res = await fetch(`${baseUrl}${pathname}`, {
      method,
      headers: reqHeaders,
      body: fetchBody,
    });
    const contentType = res.headers.get('content-type') ?? '';
    const json = contentType.includes('application/json') ? await res.json() : null;
    return { res, status: res.status, json };
  }

  it('GET /api/health returns ok status and user count', async () => {
    const { status, json } = await api('GET', '/api/health');
    assert.equal(status, 200);
    assert.equal(json.status, 'ok');
    assert.equal(json.version, '1.0.0');
    assert.equal(json.users_count, 0);
  });

  it('rejects unauthenticated and tampered tokens on HTTP and WS', async () => {
    const missing = await api('GET', '/api/users/me');
    assert.equal(missing.status, 401);

    const bad = await api('GET', '/api/users/me', { token: 'invalid.token' });
    assert.equal(bad.status, 401);

    const wsStatus = await expectWsUpgradeRejected(`${wsBaseUrl}?token=bad.token`);
    assert.equal(wsStatus, 401);

    const wsMissing = await expectWsUpgradeRejected(wsBaseUrl);
    assert.equal(wsMissing, 401);
  });

  it('registers users, handles duplicate usernames, validates inputs, and logs in', async () => {
    const invalidUser = await api('POST', '/api/auth/register', {
      body: { username: 'ab', display_name: 'Too Short', password: 'password123' },
    });
    assert.equal(invalidUser.status, 400);

    const shortPass = await api('POST', '/api/auth/register', {
      body: { username: 'short_pw', display_name: 'Short', password: '123' },
    });
    assert.equal(shortPass.status, 400);

    const regAlice = await api('POST', '/api/auth/register', {
      body: { username: '  Alice_01 ', display_name: 'Alice Rivera', password: 'secretpassword' },
    });
    assert.equal(regAlice.status, 201);
    assert.ok(regAlice.json.token);
    assert.equal(regAlice.json.user.username, 'alice_01');
    assert.equal(regAlice.json.user.display_name, 'Alice Rivera');
    assert.match(regAlice.json.user.avatar_color, /^#[0-9A-Fa-f]{6}$/);
    aliceToken = regAlice.json.token;
    aliceUser = regAlice.json.user;

    const dup = await api('POST', '/api/auth/register', {
      body: { username: 'alice_01', display_name: 'Dup Alice', password: 'secretpassword' },
    });
    assert.equal(dup.status, 409);

    const regBob = await api('POST', '/api/auth/register', {
      body: { username: 'bob_chat', display_name: 'Bob Chen', password: 'bobpassword' },
    });
    assert.equal(regBob.status, 201);
    bobToken = regBob.json.token;
    bobUser = regBob.json.user;

    const regCharlie = await api('POST', '/api/auth/register', {
      body: { username: 'charlie', display_name: 'Charlie Fox', password: 'charliepassword' },
    });
    assert.equal(regCharlie.status, 201);
    charlieToken = regCharlie.json.token;

    const badLogin = await api('POST', '/api/auth/login', {
      body: { username: 'alice_01', password: 'wrongpassword' },
    });
    assert.equal(badLogin.status, 401);

    const okLogin = await api('POST', '/api/auth/login', {
      body: { username: '  ALICE_01  ', password: 'secretpassword' },
    });
    assert.equal(okLogin.status, 200);
    assert.ok(okLogin.json.token);
    assert.equal(okLogin.json.user.id, aliceUser.id);

    const health = await api('GET', '/api/health');
    assert.equal(health.json.users_count, 3);
  });

  it('supports GET/PATCH /api/users/me and case-insensitive user search', async () => {
    const patch = await api('PATCH', '/api/users/me', {
      token: aliceToken,
      body: { display_name: 'Alice R.', bio: 'Building PulseChat' },
    });
    assert.equal(patch.status, 200);
    assert.equal(patch.json.display_name, 'Alice R.');
    assert.equal(patch.json.bio, 'Building PulseChat');

    const me = await api('GET', '/api/users/me', { token: aliceToken });
    assert.equal(me.status, 200);
    assert.equal(me.json.bio, 'Building PulseChat');

    const searchEmpty = await api('GET', '/api/users/search?q=', { token: aliceToken });
    assert.equal(searchEmpty.status, 200);
    assert.equal(searchEmpty.json.users.length, 2);
    assert.ok(searchEmpty.json.users.every((u) => u.id !== aliceUser.id));

    const searchBob = await api('GET', '/api/users/search?q=CHEN', { token: aliceToken });
    assert.equal(searchBob.status, 200);
    assert.equal(searchBob.json.users.length, 1);
    assert.equal(searchBob.json.users[0].username, 'bob_chat');
  });

  it('creates 1:1 DM conversations and enforces self/missing checks', async () => {
    const selfDm = await api('POST', '/api/conversations', {
      token: aliceToken,
      body: { username: 'alice_01' },
    });
    assert.equal(selfDm.status, 400);

    const missing = await api('POST', '/api/conversations', {
      token: aliceToken,
      body: { username: 'nobody_here' },
    });
    assert.equal(missing.status, 404);

    const created = await api('POST', '/api/conversations', {
      token: aliceToken,
      body: { username: 'bob_chat' },
    });
    assert.equal(created.status, 201);
    assert.equal(created.json.peer.id, bobUser.id);
    assert.equal(created.json.last_message, null);
    assert.equal(created.json.unread_count, 0);
    conversationId = created.json.id;

    // Reverse lookup by Bob returns the exact same conversation
    const existing = await api('POST', '/api/conversations', {
      token: bobToken,
      body: { username: 'alice_01' },
    });
    assert.equal(existing.status, 200);
    assert.equal(existing.json.id, conversationId);
  });

  it('connects WebSockets, tracks presence, ping/pong, and delivers messages in real time', async () => {
    aliceWs = await createWsClient(`${wsBaseUrl}?token=${encodeURIComponent(aliceToken)}`);
    const aliceConnected = await aliceWs.waitFor((m) => m.type === 'connected');
    assert.equal(aliceConnected.user_id, aliceUser.id);
    assert.ok(aliceConnected.online_user_ids.includes(aliceUser.id));

    const bobPresencePromise = aliceWs.waitFor(
      (m) => m.type === 'presence' && m.user_id === bobUser.id && m.online === true
    );
    bobWs = await createWsClient(`${wsBaseUrl}?token=${encodeURIComponent(bobToken)}`);
    const bobConnected = await bobWs.waitFor((m) => m.type === 'connected');
    assert.ok(bobConnected.online_user_ids.includes(aliceUser.id));
    assert.ok(bobConnected.online_user_ids.includes(bobUser.id));

    const bobPresence = await bobPresencePromise;
    assert.equal(bobPresence.online, true);

    // Ping/pong
    aliceWs.send(JSON.stringify({ type: 'ping' }));
    const pong = await aliceWs.waitFor((m) => m.type === 'pong');
    assert.equal(pong.type, 'pong');

    // Non-participant cannot read messages
    const forbidden = await api('GET', `/api/conversations/${conversationId}/messages`, {
      token: charlieToken,
    });
    assert.equal(forbidden.status, 403);

    // Real-time text message delivery
    const bobMsgPromise = bobWs.waitFor((m) => m.type === 'message_new');
    const aliceMsgPromise = aliceWs.waitFor((m) => m.type === 'message_new');

    const sent = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
      body: { text: 'Hey Bob, welcome to PulseChat!', client_temp_id: 'temp-1' },
    });
    assert.equal(sent.status, 201);
    assert.equal(sent.json.type, 'text');
    assert.equal(sent.json.text, 'Hey Bob, welcome to PulseChat!');
    assert.equal(sent.json.client_temp_id, 'temp-1');
    assert.equal(sent.json.read_by_other, false);

    const bobEvent = await bobMsgPromise;
    const aliceEvent = await aliceMsgPromise;
    assert.equal(bobEvent.conversation_id, conversationId);
    assert.equal(bobEvent.message.id, sent.json.id);
    assert.equal(aliceEvent.message.id, sent.json.id);

    // Verify unread_count and online status in conversation list
    const bobConvs = await api('GET', '/api/conversations', { token: bobToken });
    assert.equal(bobConvs.status, 200);
    assert.equal(bobConvs.json.conversations[0].unread_count, 1);
    assert.equal(bobConvs.json.conversations[0].peer.online, true);
    assert.equal(bobConvs.json.conversations[0].last_message.id, sent.json.id);
  });

  it('forwards typing indicators and broadcasts read receipts', async () => {
    const typingPromise = bobWs.waitFor((m) => m.type === 'typing');
    aliceWs.send(
      JSON.stringify({ type: 'typing', conversation_id: conversationId, is_typing: true })
    );
    const typingEvent = await typingPromise;
    assert.equal(typingEvent.conversation_id, conversationId);
    assert.equal(typingEvent.user_id, aliceUser.id);
    assert.equal(typingEvent.is_typing, true);

    const receiptPromise = aliceWs.waitFor((m) => m.type === 'read_receipt');
    const readRes = await api('POST', `/api/conversations/${conversationId}/read`, {
      token: bobToken,
    });
    assert.equal(readRes.status, 200);
    assert.equal(readRes.json.conversation_id, conversationId);
    assert.equal(typeof readRes.json.read_at, 'number');

    const receipt = await receiptPromise;
    assert.equal(receipt.user_id, bobUser.id);
    assert.equal(receipt.conversation_id, conversationId);

    // Alice's sent message should now reflect read_by_other = true
    const history = await api('GET', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
    });
    assert.equal(history.status, 200);
    assert.equal(history.json.messages[0].read_by_other, true);

    // Bob's unread count should now be 0
    const bobConvs = await api('GET', '/api/conversations', { token: bobToken });
    assert.equal(bobConvs.json.conversations[0].unread_count, 0);
  });

  it('uploads and fetches photos and rejects disallowed file types', async () => {
    // Reject non-image/non-video upload
    const badForm = new FormData();
    badForm.append('file', new Blob(['hello world'], { type: 'text/plain' }), 'notes.txt');
    const badUpload = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
      body: badForm,
    });
    assert.equal(badUpload.status, 400);

    // Reject SVG upload (XSS safety)
    const svgForm = new FormData();
    svgForm.append('file', new Blob(['<svg></svg>'], { type: 'image/svg+xml' }), 'bad.svg');
    const svgUpload = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
      body: svgForm,
    });
    assert.equal(svgUpload.status, 400);

    // Reject 0-byte upload and ensure no empty file remains in uploads/
    const uploadsBefore = fs.readdirSync(path.join(tmpDir, 'uploads'));
    const emptyForm = new FormData();
    emptyForm.append('file', new Blob([], { type: 'image/png' }), 'empty.png');
    const emptyUpload = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
      body: emptyForm,
    });
    assert.equal(emptyUpload.status, 400);
    assert.equal(emptyUpload.json.error, 'Uploaded file is empty');
    assert.deepEqual(fs.readdirSync(path.join(tmpDir, 'uploads')), uploadsBefore);

    // Valid PNG upload (minimal 1x1 PNG)
    const pngBytes = Buffer.from(
      '89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000a49444154789c63000100000500010d0a2db40000000049454e44ae426082',
      'hex'
    );
    const form = new FormData();
    form.append('file', new Blob([pngBytes], { type: 'image/png' }), 'pixel.png');
    form.append('text', 'Check out this photo!');
    form.append('type', 'image');
    form.append('client_temp_id', 'img-temp-1');

    const imgRes = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
      body: form,
    });
    assert.equal(imgRes.status, 201);
    assert.equal(imgRes.json.type, 'image');
    assert.equal(imgRes.json.text, 'Check out this photo!');
    assert.equal(imgRes.json.media_mime, 'image/png');
    assert.equal(imgRes.json.media_size, pngBytes.length);
    assert.equal(imgRes.json.media_name, 'pixel.png');
    assert.equal(imgRes.json.client_temp_id, 'img-temp-1');
    assert.ok(imgRes.json.media_url.startsWith('/api/media/'));
    uploadedImageFilename = path.basename(imgRes.json.media_url);

    // Fetch with Authorization header
    const fetchWithHeader = await fetch(`${baseUrl}${imgRes.json.media_url}`, {
      headers: { Authorization: `Bearer ${bobToken}` },
    });
    assert.equal(fetchWithHeader.status, 200);
    assert.equal(fetchWithHeader.headers.get('content-type'), 'image/png');
    assert.equal(fetchWithHeader.headers.get('accept-ranges'), 'bytes');
    const gotBytes = Buffer.from(await fetchWithHeader.arrayBuffer());
    assert.deepEqual(gotBytes, pngBytes);

    // Fetch with ?token= query param
    const fetchWithQuery = await fetch(
      `${baseUrl}${imgRes.json.media_url}?token=${encodeURIComponent(bobToken)}`
    );
    assert.equal(fetchWithQuery.status, 200);

    // Fetch without auth fails
    const fetchNoAuth = await fetch(`${baseUrl}${imgRes.json.media_url}`);
    assert.equal(fetchNoAuth.status, 401);

    // Path traversal blocked
    const traversal = await fetch(
      `${baseUrl}/api/media/..%2F.token_secret?token=${encodeURIComponent(bobToken)}`
    );
    assert.equal(traversal.status, 400);
  });

  it('uploads video and serves HTTP 206 Partial Content byte-range requests', async () => {
    uploadedVideoBytes = Buffer.alloc(64 * 1024);
    for (let i = 0; i < uploadedVideoBytes.length; i++) {
      uploadedVideoBytes[i] = i % 256;
    }

    const form = new FormData();
    form.append('file', new Blob([uploadedVideoBytes], { type: 'video/mp4' }), 'sample.mp4');
    form.append('type', 'video');

    const vidRes = await api('POST', `/api/conversations/${conversationId}/messages`, {
      token: bobToken,
      body: form,
    });
    assert.equal(vidRes.status, 201);
    assert.equal(vidRes.json.type, 'video');
    assert.equal(vidRes.json.media_mime, 'video/mp4');
    assert.equal(vidRes.json.media_size, uploadedVideoBytes.length);
    uploadedVideoFilename = path.basename(vidRes.json.media_url);

    // Closed byte range
    const rangeRes = await fetch(
      `${baseUrl}${vidRes.json.media_url}?token=${encodeURIComponent(aliceToken)}`,
      { headers: { Range: 'bytes=100-1099' } }
    );
    assert.equal(rangeRes.status, 206);
    assert.equal(rangeRes.headers.get('content-type'), 'video/mp4');
    assert.equal(rangeRes.headers.get('accept-ranges'), 'bytes');
    assert.equal(
      rangeRes.headers.get('content-range'),
      `bytes 100-1099/${uploadedVideoBytes.length}`
    );
    assert.equal(rangeRes.headers.get('content-length'), '1000');
    const slice = Buffer.from(await rangeRes.arrayBuffer());
    assert.deepEqual(slice, uploadedVideoBytes.subarray(100, 1100));

    // Open-ended byte range
    const openRes = await fetch(`${baseUrl}${vidRes.json.media_url}`, {
      headers: {
        Authorization: `Bearer ${aliceToken}`,
        Range: `bytes=${uploadedVideoBytes.length - 500}-`,
      },
    });
    assert.equal(openRes.status, 206);
    const tail = Buffer.from(await openRes.arrayBuffer());
    assert.deepEqual(tail, uploadedVideoBytes.subarray(uploadedVideoBytes.length - 500));

    // Unsatisfiable range returns 416
    const badRange = await fetch(`${baseUrl}${vidRes.json.media_url}`, {
      headers: {
        Authorization: `Bearer ${aliceToken}`,
        Range: `bytes=${uploadedVideoBytes.length + 10}-`,
      },
    });
    assert.equal(badRange.status, 416);
    assert.equal(
      badRange.headers.get('content-range'),
      `bytes */${uploadedVideoBytes.length}`
    );
  });

  it('deletes own message, removes media file, and broadcasts message_deleted', async () => {
    const history = await api('GET', `/api/conversations/${conversationId}/messages`, {
      token: aliceToken,
    });
    const imageMsg = history.json.messages.find((m) => m.type === 'image');
    const videoMsg = history.json.messages.find((m) => m.type === 'video');
    assert.ok(imageMsg && videoMsg);

    // Bob cannot delete Alice's image message
    const forbiddenDel = await api('DELETE', `/api/messages/${imageMsg.id}`, {
      token: bobToken,
    });
    assert.equal(forbiddenDel.status, 403);

    // Alice deletes her image message
    const deletedEventPromise = bobWs.waitFor(
      (m) => m.type === 'message_deleted' && m.message_id === imageMsg.id
    );
    const delRes = await api('DELETE', `/api/messages/${imageMsg.id}`, {
      token: aliceToken,
    });
    assert.equal(delRes.status, 200);
    assert.deepEqual(delRes.json, { deleted: true, id: imageMsg.id });

    const delEvent = await deletedEventPromise;
    assert.equal(delEvent.conversation_id, conversationId);

    // Media file should be removed from disk
    const imgDiskPath = path.join(tmpDir, 'uploads', uploadedImageFilename);
    assert.equal(fs.existsSync(imgDiskPath), false);

    // Video still exists
    const vidDiskPath = path.join(tmpDir, 'uploads', uploadedVideoFilename);
    assert.equal(fs.existsSync(vidDiskPath), true);

    // Fetching deleted message's media returns 404
    const missingMedia = await fetch(`${baseUrl}${imageMsg.media_url}`, {
      headers: { Authorization: `Bearer ${aliceToken}` },
    });
    assert.equal(missingMedia.status, 404);
  });

  it('supports message history pagination with limit and before', async () => {
    const all = await api('GET', `/api/conversations/${conversationId}/messages?limit=50`, {
      token: aliceToken,
    });
    assert.equal(all.status, 200);
    assert.equal(all.json.messages.length, 2); // text + video (image deleted)
    assert.ok(all.json.messages[0].created_at <= all.json.messages[1].created_at);

    const last = all.json.messages[all.json.messages.length - 1];
    const older = await api(
      'GET',
      `/api/conversations/${conversationId}/messages?limit=1&before=${last.created_at + 1}`,
      { token: aliceToken }
    );
    assert.equal(older.status, 200);
    assert.equal(older.json.messages.length, 1);
    assert.equal(older.json.messages[0].id, last.id);
  });

  it('broadcasts offline presence when a user disconnects', async () => {
    const offlinePromise = aliceWs.waitFor(
      (m) => m.type === 'presence' && m.user_id === bobUser.id && m.online === false
    );
    await closeWs(bobWs);
    bobWs = null;
    const offlineEvent = await offlinePromise;
    assert.equal(offlineEvent.online, false);
    assert.equal(typeof offlineEvent.last_seen, 'number');
  });
});
