import crypto from 'node:crypto';
import { EventEmitter } from 'node:events';

const WS_GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';
const MAX_FRAME_PAYLOAD = 1024 * 1024; // 1 MB max client WS message

export const WS_STATE = {
  CONNECTING: 0,
  OPEN: 1,
  CLOSING: 2,
  CLOSED: 3,
};

function encodeFrame(opcode, payloadBuf) {
  const payload = Buffer.isBuffer(payloadBuf) ? payloadBuf : Buffer.from(payloadBuf);
  const len = payload.length;
  let header;

  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }

  return Buffer.concat([header, payload]);
}

/**
 * Lightweight RFC 6455 WebSocket connection wrapper around a raw net.Socket.
 */
class WsConnection extends EventEmitter {
  constructor(socket, head) {
    super();
    this.socket = socket;
    this.readyState = WS_STATE.OPEN;
    this.buffer = head && head.length ? Buffer.from(head) : Buffer.alloc(0);
    this.fragments = [];
    this.fragmentOpcode = null;
    this.fragmentSize = 0;

    socket.setNoDelay(true);

    socket.on('data', (chunk) => this.#onData(chunk));
    socket.on('error', (err) => this.emit('error', err));
    socket.on('close', () => {
      if (this.readyState !== WS_STATE.CLOSED) {
        this.readyState = WS_STATE.CLOSED;
        this.emit('close');
      }
    });

    if (this.buffer.length) {
      queueMicrotask(() => this.#processBuffer());
    }
  }

  send(data) {
    if (this.readyState !== WS_STATE.OPEN) return;
    const payload = typeof data === 'string' ? Buffer.from(data, 'utf8') : data;
    const opcode = typeof data === 'string' ? 0x1 : 0x2;
    this.socket.write(encodeFrame(opcode, payload));
  }

  ping() {
    if (this.readyState !== WS_STATE.OPEN) return;
    this.socket.write(encodeFrame(0x9, Buffer.alloc(0)));
  }

  pong(payload = Buffer.alloc(0)) {
    if (this.readyState !== WS_STATE.OPEN) return;
    this.socket.write(encodeFrame(0xa, payload));
  }

  close(code = 1000, reason = '') {
    if (this.readyState >= WS_STATE.CLOSING) return;
    this.readyState = WS_STATE.CLOSING;
    const reasonBuf = Buffer.from(reason, 'utf8').subarray(0, 123);
    const payload = Buffer.alloc(2 + reasonBuf.length);
    payload.writeUInt16BE(code, 0);
    reasonBuf.copy(payload, 2);
    try {
      this.socket.end(encodeFrame(0x8, payload));
    } catch {
      this.socket.destroy();
    }
  }

  terminate() {
    this.readyState = WS_STATE.CLOSED;
    this.socket.destroy();
  }

  #onData(chunk) {
    this.buffer = this.buffer.length ? Buffer.concat([this.buffer, chunk]) : chunk;
    this.#processBuffer();
  }

  #processBuffer() {
    while (this.readyState === WS_STATE.OPEN && this.buffer.length >= 2) {
      const b0 = this.buffer[0];
      const b1 = this.buffer[1];
      const fin = (b0 & 0x80) !== 0;
      const opcode = b0 & 0x0f;
      const masked = (b1 & 0x80) !== 0;
      let payloadLen = b1 & 0x7f;
      let offset = 2;

      if (!masked) {
        this.close(1002, 'Client frames must be masked');
        return;
      }

      if (payloadLen === 126) {
        if (this.buffer.length < 4) return;
        payloadLen = this.buffer.readUInt16BE(2);
        offset = 4;
      } else if (payloadLen === 127) {
        if (this.buffer.length < 10) return;
        const bigLen = this.buffer.readBigUInt64BE(2);
        if (bigLen > BigInt(MAX_FRAME_PAYLOAD)) {
          this.close(1009, 'Message too big');
          return;
        }
        payloadLen = Number(bigLen);
        offset = 10;
      }

      if (payloadLen > MAX_FRAME_PAYLOAD) {
        this.close(1009, 'Message too big');
        return;
      }

      const frameTotal = offset + 4 + payloadLen;
      if (this.buffer.length < frameTotal) return;

      const maskKey = this.buffer.subarray(offset, offset + 4);
      const maskedPayload = this.buffer.subarray(offset + 4, frameTotal);
      const payload = Buffer.allocUnsafe(payloadLen);
      for (let i = 0; i < payloadLen; i++) {
        payload[i] = maskedPayload[i] ^ maskKey[i & 3];
      }

      this.buffer = this.buffer.subarray(frameTotal);

      // Control frames (close, ping, pong)
      if (opcode === 0x8) {
        this.close(1000);
        return;
      }
      if (opcode === 0x9) {
        this.pong(payload);
        continue;
      }
      if (opcode === 0xa) {
        this.emit('pong', payload);
        continue;
      }

      // Data frames (text, binary, continuation)
      if (opcode === 0x0) {
        if (this.fragmentOpcode === null) {
          this.close(1002, 'Unexpected continuation frame');
          return;
        }
        this.fragmentSize += payload.length;
        if (this.fragmentSize > MAX_FRAME_PAYLOAD) {
          this.close(1009, 'Message too big');
          return;
        }
        this.fragments.push(payload);
        if (fin) {
          const full = Buffer.concat(this.fragments);
          this.fragments = [];
          this.fragmentOpcode = null;
          this.fragmentSize = 0;
          this.emit('message', full);
        }
      } else if (opcode === 0x1 || opcode === 0x2) {
        if (fin) {
          this.emit('message', payload);
        } else {
          this.fragmentOpcode = opcode;
          this.fragments = [payload];
          this.fragmentSize = payload.length;
        }
      } else {
        this.close(1003, 'Unsupported opcode');
        return;
      }
    }
  }
}

/**
 * Performs the RFC 6455 HTTP Upgrade handshake and returns a WsConnection,
 * or writes an HTTP 400 and returns null if headers are invalid.
 */
export function acceptWebSocketUpgrade(req, socket, head) {
  const upgrade = String(req.headers.upgrade ?? '').toLowerCase();
  const key = req.headers['sec-websocket-key'];
  const version = req.headers['sec-websocket-version'];

  if (upgrade !== 'websocket' || typeof key !== 'string' || !key || version !== '13') {
    socket.write('HTTP/1.1 400 Bad Request\r\nConnection: close\r\nContent-Length: 0\r\n\r\n');
    socket.destroy();
    return null;
  }

  const accept = crypto.createHash('sha1').update(`${key}${WS_GUID}`).digest('base64');
  socket.write(
    [
      'HTTP/1.1 101 Switching Protocols',
      'Upgrade: websocket',
      'Connection: Upgrade',
      `Sec-WebSocket-Accept: ${accept}`,
      '',
      '',
    ].join('\r\n')
  );

  return new WsConnection(socket, head);
}
