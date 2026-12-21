# PulseChat

A local, self-hosted Android messaging app built with **Kotlin + Jetpack Compose (Material 3)** and a zero-dependency **Node.js 22** backend for connecting users by **@username** and exchanging text messages, photos, and videos in real time.

## Project Structure

```text
PulseChat/
├── server/     # Zero-dependency Node.js 22 backend (HTTP REST + WebSocket + SQLite + media Range streaming)
└── android/    # Native Android app (Kotlin 2.0.21, Jetpack Compose, Material 3, Coil, Media3/ExoPlayer)
```

## Features

- **Username discovery & auth**: Register/sign in with a `@username`, search other users on your server, edit display name and bio, and switch server URLs anytime.
- **Real-time messaging**: Instant WebSocket delivery, online presence dots, typing indicators, unread count badges, and sent/read ticks synced across devices.
- **Photos & videos**:
  - Pick from gallery via the Android Photo Picker (`PickVisualMedia`) or capture straight from the camera (`FileProvider` with optional camera feature & runtime permission handling).
  - Review photos/videos with an optional caption before sending, with live streaming upload progress.
  - Fullscreen pinch-to-zoom photo viewer and Media3/ExoPlayer video player backed by HTTP `206 Partial Content` byte-range streaming.
  - Long-press menu to copy text, view media, or delete your own messages.
- **Android-optimized UI**: Edge-to-edge layout, `imePadding()` + `navigationBarsPadding()`, Material 3 emerald-teal light/dark theme, pull-to-refresh, search filter, and 48dp+ touch targets.
- **Zero-dependency self-hosted server**: Uses only Node.js 22 built-ins (`node:http`, `node:sqlite`, `node:crypto`) — no `npm install` or external database required.

## 1. Run the Self-Hosted Server

Requires **Node.js 22+**.

```bash
cd /home/antigravity/PulseChat/server
npm start
```

On startup, the server creates `server/data/` (SQLite DB + `uploads/` + persisted `.token_secret`) and prints the URLs to enter in the app:

- **Android Emulator**: `http://10.0.2.2:3000` (app default)
- **Physical Android phone on the same Wi-Fi**: `http://<your-computer-lan-ip>:3000`
- **Health check**: `GET /api/health`

Run the automated integration test suite (uses an isolated temp directory and ephemeral port):

```bash
cd /home/antigravity/PulseChat/server
npm test
```

## 2. Build & Run the Android App

- Open `/home/antigravity/PulseChat/android` in **Android Studio** (or build from the command line when Maven/Google repository access is available):

```bash
cd /home/antigravity/PulseChat/android
./gradlew assembleDebug
```

Configuration notes:
- `compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`, Gradle `8.8`, AGP `8.6.1`, Kotlin `2.0.21`.
- `local.properties` points to `/opt/android-sdk` (update `sdk.dir` if building on another machine).
- `network_security_config.xml` allows cleartext HTTP so local self-hosted servers on `10.0.2.2` and LAN Wi-Fi IPs work out of the box.

## 3. Connect Two Devices

1. Start the server on your computer.
2. Install PulseChat on two Android devices (or an emulator + phone on the same Wi-Fi).
3. On the sign-in screen, expand **Server Connection**, enter the printed URL (`http://10.0.2.2:3000` for emulator or `http://<LAN-IP>:3000` for phones), and tap **Test Connection**.
4. Create two accounts (e.g., `@alice` and `@bob`).
5. Tap **New chat**, search for the other user's username, and start sending text, photos, and videos.

## Key API Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/health` | Health check and user count |
| `POST` | `/api/auth/register` | Create account (`username`, `display_name`, `password`) |
| `POST` | `/api/auth/login` | Sign in and receive bearer token |
| `GET` / `PATCH` | `/api/users/me` | View / update profile |
| `GET` | `/api/users/search?q=` | Search users by username or display name |
| `GET` / `POST` | `/api/conversations` | List or open/create 1:1 DM by `username` |
| `GET` / `POST` | `/api/conversations/:id/messages` | Fetch paginated history or send text / multipart photo/video |
| `POST` | `/api/conversations/:id/read` | Mark conversation read & emit read receipt |
| `DELETE` | `/api/messages/:id` | Delete own message and remove media file |
| `GET` | `/api/media/:filename` | Stream photo/video (`Authorization` header or `?token=`, HTTP `206` Range support) |
| `WS` | `/ws?token=` | Real-time events: `connected`, `presence`, `message_new`, `message_deleted`, `typing`, `read_receipt` |
