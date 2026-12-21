# PulseChat Server

Zero-config local self-hosted messaging backend for PulseChat built strictly with **Node.js 22 built-ins** (`node:http`, `node:sqlite`, `node:crypto`, custom RFC 6455 WebSocket hub, and streaming RFC 7578 `multipart/form-data` disk parser). No `npm install` or native compilation required.

## Quick Start

```bash
npm start
```

The server listens on `0.0.0.0:3000` by default and prints your local LAN IPv4 URLs so Android phones on the same Wi-Fi network can connect.

### Environment Variables

| Variable   | Default   | Description                         |
| ---------- | --------- | ----------------------------------- |
| `PORT`     | `3000`    | TCP port to listen on               |
| `HOST`     | `0.0.0.0` | Network interface to bind           |
| `DATA_DIR` | `./data`  | Directory for SQLite DB and uploads |

## Tests

```bash
npm test
```

Runs integration tests against an isolated temporary data directory and ephemeral port using Node's built-in `node:test`, `fetch`, `FormData`, and `WebSocket`.
