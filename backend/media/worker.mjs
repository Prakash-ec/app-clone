import { setTimeout as delay } from 'node:timers/promises';
import { loadLocalEnv } from '../server.mjs';
import { createMediaService } from './media-service.mjs';

loadLocalEnv();
const mediaService = createMediaService({ env: process.env });
if (!await mediaService.initialize()) {
  throw new Error('Media worker requires PostgreSQL and configured media object storage.');
}

let stopping = false;
for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => { stopping = true; });
}

process.stdout.write('WaveChord media worker started.\n');
while (!stopping) {
  try {
    const didWork = await mediaService.processOneJob();
    if (!didWork) await delay(2000);
  } catch (error) {
    process.stderr.write(`Media worker loop failed: ${String(error?.message || error).slice(0, 300)}\n`);
    await delay(5000);
  }
}

process.stdout.write('WaveChord media worker stopped.\n');
await mediaService.close();
