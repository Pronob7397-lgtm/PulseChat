import os from 'node:os';
import { createPulseChatServer } from './app.js';

function getLanIpv4Addresses() {
  const interfaces = os.networkInterfaces();
  const addresses = [];
  for (const [name, list] of Object.entries(interfaces)) {
    if (!list) continue;
    for (const info of list) {
      if (info.family === 'IPv4' && !info.internal) {
        addresses.push({ name, address: info.address });
      }
    }
  }
  return addresses;
}

const instance = createPulseChatServer();

try {
  const { host, port } = await instance.start();
  const lanAddresses = getLanIpv4Addresses();

  console.log('');
  console.log('PulseChat server is running!');
  console.log(`  Listening: http://${host}:${port}`);
  console.log(`  Local:     http://localhost:${port}`);
  console.log(`  Emulator:  http://10.0.2.2:${port}  (Android Emulator)`);
  if (lanAddresses.length > 0) {
    console.log('  LAN URLs (enter one of these in the PulseChat Android app on the same Wi-Fi):');
    for (const { name, address } of lanAddresses) {
      console.log(`    • http://${address}:${port}  (${name})`);
    }
  } else {
    console.log('  LAN URLs:  (no non-loopback IPv4 interface detected)');
  }
  console.log(`  Data dir:  ${instance.config.dataDir}`);
  console.log('');
} catch (err) {
  console.error('Failed to start PulseChat server:', err);
  process.exit(1);
}

let shuttingDown = false;
async function shutdown(signal) {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log(`\nReceived ${signal}, shutting down PulseChat server...`);
  try {
    await instance.close();
  } finally {
    process.exit(0);
  }
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));
