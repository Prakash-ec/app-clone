import fs from 'node:fs';
import fsp from 'node:fs/promises';
import { createReadStream, createWriteStream } from 'node:fs';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { pipeline } from 'node:stream/promises';
import { spawn } from 'node:child_process';
import os from 'node:os';
import { Pool } from 'pg';
import { OAuth2Client } from 'google-auth-library';
import {
  GetObjectCommand,
  HeadObjectCommand,
  PutObjectCommand,
  S3Client,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';

const VALID_AUTHORIZATION = new Set(['OWNED', 'LICENSED', 'PUBLIC_DOMAIN', 'DOWNLOAD_ALLOWED', 'STREAM_ONLY']);
const DOWNLOADABLE_AUTHORIZATION = new Set(['OWNED', 'LICENSED', 'PUBLIC_DOMAIN', 'DOWNLOAD_ALLOWED']);
const SHAREABLE_AUTHORIZATION = new Set(['LICENSED', 'PUBLIC_DOMAIN', 'DOWNLOAD_ALLOWED', 'STREAM_ONLY']);
const MIME_TYPES = new Set(['video/mp4', 'video/webm', 'video/quicktime', 'video/x-matroska']);
// S3 PutObject has a 5 GiB ceiling; larger originals require a multipart-upload flow.
const MAX_UPLOAD_BYTES = 5 * 1024 * 1024 * 1024;
const BODY_LIMIT_BYTES = 64 * 1024;
const SCHEMA_PATH = fileURLToPath(new URL('./001_media_schema.sql', import.meta.url));

function safePublicMedia(row) {
  return {
    mediaId: row.media_id,
    title: row.title,
    description: row.description,
    thumbnailUrl: null,
    durationMs: Number(row.duration_ms),
    authorization: row.authorization_state,
    authorizationVerified: row.authorization_verified,
    downloadAllowed: row.authorization_verified && DOWNLOADABLE_AUTHORIZATION.has(row.authorization_state),
    processingStatus: row.processing_status,
    variants: (row.variants || []).map(({ objectKey: _objectKey, ...variant }) => variant),
    createdAt: row.created_at,
  };
}

function parseJsonRequest(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    let body = '';
    req.setEncoding('utf8');
    req.on('data', (chunk) => {
      size += Buffer.byteLength(chunk);
      if (size > BODY_LIMIT_BYTES) {
        reject(Object.assign(new Error('Request body too large.'), { statusCode: 413 }));
        req.destroy();
        return;
      }
      body += chunk;
    });
    req.on('end', () => {
      try {
        resolve(JSON.parse(body || '{}'));
      } catch {
        reject(Object.assign(new Error('Invalid JSON body.'), { statusCode: 400 }));
      }
    });
    req.on('error', reject);
  });
}

function makeLocalStorage(root) {
  const baseDir = path.resolve(root);
  const objectPath = (key) => {
    if (!/^[0-9a-f-]{36}\/(?:original|variants\/[A-Za-z0-9._/-]+)$/.test(key) || key.includes('..')) throw new Error('Invalid media object key.');
    const target = path.resolve(baseDir, key);
    if (!target.startsWith(`${baseDir}${path.sep}`)) throw new Error('Invalid media object key.');
    return target;
  };
  return {
    mode: 'local',
    async createUploadUrl(mediaId, objectKey) {
      return { uploadUrl: `/api/media/uploads/${mediaId}/content`, uploadMethod: 'PUT' };
    },
    async putStream(objectKey, request) {
      const target = objectPath(objectKey);
      await fsp.mkdir(path.dirname(target), { recursive: true });
      await new Promise((resolve, reject) => {
        const output = fs.createWriteStream(target, { flags: 'wx' });
        request.pipe(output);
        request.on('error', reject);
        output.on('error', reject);
        output.on('finish', resolve);
      });
    },
    async head(objectKey) {
      const stat = await fsp.stat(objectPath(objectKey));
      return { sizeBytes: stat.size };
    },
    async readText(objectKey) {
      return fsp.readFile(objectPath(objectKey), 'utf8');
    },
    async openStream(objectKey, range = null) {
      const filePath = objectPath(objectKey);
      const stat = await fsp.stat(filePath);
      const start = range?.start ?? 0;
      const end = range?.end ?? stat.size - 1;
      return { body: createReadStream(filePath, { start, end }), sizeBytes: stat.size, start, end };
    },
    async downloadToFile(objectKey, targetPath) {
      await fsp.copyFile(objectPath(objectKey), targetPath);
    },
    async uploadFile(objectKey, sourcePath) {
      const target = objectPath(objectKey);
      await fsp.mkdir(path.dirname(target), { recursive: true });
      await fsp.copyFile(sourcePath, target);
      return { sizeBytes: (await fsp.stat(target)).size };
    },
    async createDownloadUrl(objectKey) {
      return { downloadUrl: null, objectPath: objectPath(objectKey) };
    },
  };
}

function makeS3Storage(env) {
  const bucket = env.MEDIA_S3_BUCKET?.trim();
  const endpoint = env.MEDIA_S3_ENDPOINT?.trim();
  const accessKeyId = env.MEDIA_S3_ACCESS_KEY_ID?.trim();
  const secretAccessKey = env.MEDIA_S3_SECRET_ACCESS_KEY?.trim();
  if (!bucket || !accessKeyId || !secretAccessKey) {
    throw new Error('S3 media storage is missing required configuration.');
  }
  const endpointUrl = endpoint ? new URL(endpoint) : null;
  if (env.NODE_ENV === 'production' && endpointUrl && endpointUrl.protocol !== 'https:') {
    throw new Error('Production S3-compatible endpoints must use HTTPS.');
  }
  const client = new S3Client({
    region: env.MEDIA_S3_REGION?.trim() || 'us-east-1',
    endpoint: endpointUrl?.toString(),
    forcePathStyle: Boolean(endpoint),
    credentials: { accessKeyId, secretAccessKey },
  });
  return {
    mode: 's3',
    async createUploadUrl(_mediaId, objectKey, mimeType, sizeBytes) {
      const command = new PutObjectCommand({
        Bucket: bucket,
        Key: objectKey,
        ContentType: mimeType,
        ContentLength: sizeBytes,
      });
      return {
        uploadUrl: await getSignedUrl(client, command, { expiresIn: 900 }),
        uploadMethod: 'PUT',
        requiredHeaders: { 'Content-Type': mimeType },
      };
    },
    async putStream() {
      throw new Error('S3 uploads must use the short-lived signed upload URL.');
    },
    async head(objectKey) {
      const result = await client.send(new HeadObjectCommand({ Bucket: bucket, Key: objectKey }));
      return { sizeBytes: Number(result.ContentLength || 0) };
    },
    async readText(objectKey) {
      const result = await client.send(new GetObjectCommand({ Bucket: bucket, Key: objectKey }));
      return result.Body.transformToString('utf-8');
    },
    async openStream(objectKey, range = null) {
      const result = await client.send(new GetObjectCommand({
        Bucket: bucket,
        Key: objectKey,
        Range: range ? `bytes=${range.start}-${range.end}` : undefined,
      }));
      return {
        body: result.Body,
        sizeBytes: Number(result.ContentLength || 0),
        contentRange: result.ContentRange || null,
      };
    },
    async downloadToFile(objectKey, targetPath) {
      const result = await client.send(new GetObjectCommand({ Bucket: bucket, Key: objectKey }));
      await pipeline(result.Body, createWriteStream(targetPath));
    },
    async uploadFile(objectKey, sourcePath, mimeType) {
      const stat = await fsp.stat(sourcePath);
      await client.send(new PutObjectCommand({
        Bucket: bucket,
        Key: objectKey,
        Body: createReadStream(sourcePath),
        ContentLength: stat.size,
        ContentType: mimeType,
      }));
      return { sizeBytes: stat.size };
    },
    async createDownloadUrl(objectKey, expiresIn = 300) {
      const command = new GetObjectCommand({ Bucket: bucket, Key: objectKey });
      return { downloadUrl: await getSignedUrl(client, command, { expiresIn }) };
    },
  };
}

function runBinary(binary, args) {
  return new Promise((resolve, reject) => {
    const child = spawn(binary, args, { stdio: ['ignore', 'pipe', 'pipe'] });
    let stdout = '';
    let stderr = '';
    child.stdout.setEncoding('utf8').on('data', (chunk) => { stdout += chunk; });
    child.stderr.setEncoding('utf8').on('data', (chunk) => { stderr = (stderr + chunk).slice(-4000); });
    child.on('error', reject);
    child.on('close', (code) => code === 0 ? resolve(stdout) : reject(new Error(stderr.trim() || `${path.basename(binary)} exited ${code}`)));
  });
}

async function transcodeVideo({ row, repository, storageAdapter, env }) {
  const workDir = await fsp.mkdtemp(path.join(os.tmpdir(), 'wavechord-media-'));
  try {
    const sourcePath = path.join(workDir, 'source');
    await storageAdapter.downloadToFile(row.original_object_key, sourcePath);
    const probeText = await runBinary(env.FFPROBE_PATH || 'ffprobe', [
      '-v', 'error', '-show_entries', 'format=duration:stream=codec_type,width,height', '-of', 'json', sourcePath,
    ]);
    const probe = JSON.parse(probeText);
    const videoStream = (probe.streams || []).find((stream) => stream.codec_type === 'video');
    if (!videoStream?.width || !videoStream?.height) throw new Error('Uploaded file contains no readable video stream.');
    const durationMs = Math.max(0, Math.round((Number(probe.format?.duration) || 0) * 1000));
    const maxOutputHeight = Math.max(144, Math.min(Number(env.MEDIA_MAX_OUTPUT_HEIGHT) || 1080, 2160));
    const profiles = [144, 240, 360, 480, 720, 1080, 1440, 2160]
      .filter((height) => height <= videoStream.height && height <= maxOutputHeight);
    if (!profiles.length) profiles.push(videoStream.height);

    const variants = [];
    const hlsEntries = [];
    for (const height of profiles) {
      const id = `${height}p`;
      const mp4Path = path.join(workDir, `${id}.mp4`);
      await runBinary(env.FFMPEG_PATH || 'ffmpeg', [
        '-hide_banner', '-nostdin', '-y', '-i', sourcePath, '-map', '0:v:0', '-map', '0:a:0?',
        '-vf', `scale=-2:min(ih\\,${height})`, '-c:v', 'libx264', '-preset', env.FFMPEG_PRESET || 'veryfast',
        '-crf', env.FFMPEG_CRF || '20', '-c:a', 'aac', '-b:a', '128k', '-movflags', '+faststart', mp4Path,
      ]);
      const mp4Key = `${row.media_id}/variants/${id}.mp4`;
      const mp4 = await storageAdapter.uploadFile(mp4Key, mp4Path, 'video/mp4');
      variants.push({
        id,
        width: Math.min(videoStream.width, Math.round(videoStream.width * Math.min(1, height / videoStream.height)) / 2) * 2,
        height: Math.min(videoStream.height, height),
        mimeType: 'video/mp4',
        sizeBytes: mp4.sizeBytes,
        objectKey: mp4Key,
        streamType: 'PROGRESSIVE',
      });

      const hlsDir = path.join(workDir, `hls-${id}`);
      await fsp.mkdir(hlsDir);
      await runBinary(env.FFMPEG_PATH || 'ffmpeg', [
        '-hide_banner', '-nostdin', '-y', '-i', mp4Path, '-c', 'copy', '-f', 'hls', '-hls_time', '6',
        '-hls_playlist_type', 'vod', '-hls_segment_filename', path.join(hlsDir, 'segment_%05d.ts'),
        path.join(hlsDir, 'index.m3u8'),
      ]);
      for (const name of await fsp.readdir(hlsDir)) {
        const mimeType = name.endsWith('.m3u8') ? 'application/vnd.apple.mpegurl' : 'video/mp2t';
        await storageAdapter.uploadFile(`${row.media_id}/variants/hls/${id}/${name}`, path.join(hlsDir, name), mimeType);
      }
      hlsEntries.push({ id, height: Math.min(videoStream.height, height), width: variants.at(-1).width });
    }

    const masterPath = path.join(workDir, 'master.m3u8');
    const masterLines = ['#EXTM3U', '#EXT-X-VERSION:3'];
    hlsEntries.forEach((entry) => {
      masterLines.push(`#EXT-X-STREAM-INF:BANDWIDTH=${Math.max(300_000, entry.height * entry.width * 3)},RESOLUTION=${entry.width}x${entry.height}`);
      masterLines.push(`${entry.id}/index.m3u8`);
    });
    await fsp.writeFile(masterPath, `${masterLines.join('\n')}\n`, 'utf8');
    const hlsMasterKey = `${row.media_id}/variants/hls/master.m3u8`;
    await storageAdapter.uploadFile(hlsMasterKey, masterPath, 'application/vnd.apple.mpegurl');
    variants.push({ id: 'hls-adaptive', width: videoStream.width, height: videoStream.height,
      mimeType: 'application/vnd.apple.mpegurl', objectKey: hlsMasterKey, streamType: 'HLS' });

    const thumbnailPath = path.join(workDir, 'thumbnail.jpg');
    await runBinary(env.FFMPEG_PATH || 'ffmpeg', [
      '-hide_banner', '-nostdin', '-y', '-ss', '1', '-i', sourcePath, '-frames:v', '1', '-vf', 'scale=480:-2', thumbnailPath,
    ]);
    const thumbnailKey = `${row.media_id}/variants/thumbnail.jpg`;
    await storageAdapter.uploadFile(thumbnailKey, thumbnailPath, 'image/jpeg');
    await repository.query(
      `UPDATE wavechord_media SET processing_status = 'READY', duration_ms = $2,
        variants = $3::jsonb, thumbnail_key = $4, updated_at = NOW() WHERE media_id = $1`,
      [row.media_id, durationMs, JSON.stringify(variants), thumbnailKey],
    );
    return variants;
  } finally {
    await fsp.rm(workDir, { recursive: true, force: true });
  }
}

export function createMediaService({ env = process.env, pool = null, storage = null, verifyGoogleIdToken = null } = {}) {
  const databaseUrl = env.DATABASE_URL?.trim();
  const sslMode = env.DATABASE_SSL?.toLowerCase();
  const databaseSsl = sslMode === 'disable' ? false : { rejectUnauthorized: true };
  const repository = pool || (databaseUrl ? new Pool({ connectionString: databaseUrl, ssl: databaseSsl }) : null);
  let storageAdapter = storage;
  const googleVerifierClient = new OAuth2Client();
  const googleVerifier = verifyGoogleIdToken || (async (idToken) => {
    const audience = env.GOOGLE_SERVER_CLIENT_ID?.trim() || env.GOOGLE_OAUTH_ANDROID_CLIENT_ID?.trim();
    if (!audience) return null;
    return googleVerifierClient.verifyIdToken({ idToken, audience });
  });
  let initializePromise = null;
  if (!storageAdapter) {
    const provider = env.MEDIA_STORAGE_PROVIDER?.trim() || (env.NODE_ENV === 'production' ? 's3' : 'local');
    if (provider === 'local') {
      storageAdapter = makeLocalStorage(env.MEDIA_STORAGE_ROOT || path.resolve('data/wavechord/media'));
    } else if (provider === 's3') {
      try { storageAdapter = makeS3Storage(env); } catch { storageAdapter = null; }
    }
  }

  async function initialize() {
    if (!repository || !storageAdapter) return false;
    if (!initializePromise) {
      initializePromise = fsp.readFile(SCHEMA_PATH, 'utf8').then((schemaSql) => repository.query(schemaSql));
    }
    await initializePromise;
    return true;
  }

  async function processOneJob() {
    if (!await initialize()) return false;
    const claimed = await repository.query(
      `WITH next_job AS (
         SELECT job_id FROM wavechord_media_jobs
         WHERE (status = 'QUEUED' AND available_at <= NOW())
            OR (status = 'PROCESSING' AND locked_at < NOW() - INTERVAL '20 minutes')
         ORDER BY available_at, created_at
         FOR UPDATE SKIP LOCKED LIMIT 1
       )
       UPDATE wavechord_media_jobs j SET status = 'PROCESSING', attempts = attempts + 1, locked_at = NOW()
       FROM next_job WHERE j.job_id = next_job.job_id RETURNING j.*`,
    );
    if (!claimed.rowCount) return false;
    const job = claimed.rows[0];
    try {
      const media = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1', [job.media_id]);
      if (!media.rowCount) throw new Error('Media row disappeared before processing.');
      await repository.query("UPDATE wavechord_media SET processing_status = 'PROCESSING', updated_at = NOW() WHERE media_id = $1", [job.media_id]);
      await transcodeVideo({ row: media.rows[0], repository, storageAdapter, env });
      await repository.query("UPDATE wavechord_media_jobs SET status = 'COMPLETED', locked_at = NULL, last_error = NULL WHERE job_id = $1", [job.job_id]);
    } catch (error) {
      const retry = Number(job.attempts) < 5;
      const delaySeconds = Math.min(3600, 15 * (2 ** Math.max(0, Number(job.attempts) - 1)));
      await repository.query(
        `UPDATE wavechord_media_jobs SET status = $2, locked_at = NULL, last_error = $3,
          available_at = NOW() + ($4 * INTERVAL '1 second') WHERE job_id = $1`,
        [job.job_id, retry ? 'QUEUED' : 'FAILED', String(error?.message || 'Transcoding failed').slice(0, 500), retry ? delaySeconds : 0],
      );
      await repository.query(
        "UPDATE wavechord_media SET processing_status = $2, updated_at = NOW() WHERE media_id = $1",
        [job.media_id, retry ? 'QUEUED' : 'FAILED'],
      );
    }
    return true;
  }

  async function authenticate(req) {
    const match = /^Bearer\s+(.+)$/i.exec(req.headers.authorization || '');
    if (!match) return null;
    const expectedAudience = env.GOOGLE_SERVER_CLIENT_ID?.trim() || env.GOOGLE_OAUTH_ANDROID_CLIENT_ID?.trim();
    if (!expectedAudience) return null;
    try {
      const ticket = await googleVerifier(match[1]);
      const identity = ticket?.getPayload?.();
      const issuer = identity?.iss;
      if (!identity?.sub || identity.aud !== expectedAudience || !['accounts.google.com', 'https://accounts.google.com'].includes(issuer)) return null;
      return String(identity.sub);
    } catch {
      return null;
    }
  }

  const canAccess = (row, userId) => row.owner_user_id === userId ||
    (row.authorization_verified && SHAREABLE_AUTHORIZATION.has(row.authorization_state));

  function parseByteRange(header, fileSize) {
    if (!header) return null;
    const match = /^bytes=(\d*)-(\d*)$/.exec(header);
    if (!match) return false;
    let start = match[1] ? Number(match[1]) : 0;
    let end = match[2] ? Number(match[2]) : fileSize - 1;
    if (!match[1] && match[2]) {
      start = Math.max(0, fileSize - Number(match[2]));
      end = fileSize - 1;
    }
    if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start < 0 || end < start || start >= fileSize) return false;
    end = Math.min(end, fileSize - 1);
    return { start, end };
  }

  async function handle(req, res, reqUrl, { sendJson, fetchWithTimeout }) {
    const pathname = reqUrl.pathname;
    const uploadMatch = /^\/api\/media\/uploads\/([0-9a-f-]{36})(?:\/(content|complete))?$/.exec(pathname);
    const mediaMatch = /^\/api\/media\/([0-9a-f-]{36})(?:\/(download-link|stream-link|authorize))?$/.exec(pathname);
    const progressiveMatch = /^\/api\/media\/([0-9a-f-]{36})\/stream\/([A-Za-z0-9_-]+)$/.exec(pathname);
    const hlsMatch = /^\/api\/media\/([0-9a-f-]{36})\/stream\/hls(?:\/(.*))?$/.exec(pathname);
    if (!uploadMatch && !mediaMatch && !hlsMatch && !progressiveMatch && pathname !== '/api/media/uploads') return false;
    if (!await initialize()) {
      sendJson(res, 503, { error: 'WaveChord media storage is not configured.' });
      return true;
    }
    const isAdminApproval = mediaMatch?.[2] === 'authorize' && req.method === 'POST';
    const userId = isAdminApproval ? 'admin' : await authenticate(req);
    if (!userId) {
      sendJson(res, 401, { error: 'A valid WaveChord account token is required.' });
      return true;
    }

    if (req.method === 'POST' && pathname === '/api/media/uploads') {
      const body = await parseJsonRequest(req);
      const title = String(body.title || '').trim().slice(0, 240);
      const mimeType = String(body.mimeType || '').trim().toLowerCase();
      const sizeBytes = Number(body.sizeBytes);
      if (!title || !MIME_TYPES.has(mimeType) || !Number.isSafeInteger(sizeBytes) || sizeBytes < 1 || sizeBytes > MAX_UPLOAD_BYTES) {
        sendJson(res, 400, { error: 'Valid title, supported video MIME type, and file size are required.' });
        return true;
      }
      if (body.rightsAttestation !== true) {
        sendJson(res, 403, { error: 'Confirm you own or are authorized to distribute this video.' });
        return true;
      }
      const mediaId = randomUUID();
      const objectKey = `${mediaId}/original`;
      const description = String(body.description || '').slice(0, 10_000);
      await repository.query(
        `INSERT INTO wavechord_media (media_id, owner_user_id, title, description, duration_ms, authorization_state, authorization_verified, authorization_evidence, processing_status, original_object_key, original_mime_type, original_size_bytes)
         VALUES ($1, $2, $3, $4, $5, 'OWNED', FALSE, 'user upload rights attestation', 'UPLOADING', $6, $7, $8)`,
        [mediaId, userId, title, description, Math.max(0, Number(body.durationMs) || 0), objectKey, mimeType, sizeBytes],
      );
      const upload = await storageAdapter.createUploadUrl(mediaId, objectKey, mimeType, sizeBytes);
      sendJson(res, 201, { mediaId, authorization: 'OWNED', uploadExpiresInSeconds: 900, ...upload });
      return true;
    }

    if (uploadMatch && req.method === 'PUT' && uploadMatch[2] === 'content' && storageAdapter.mode === 'local') {
      const row = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND owner_user_id = $2', [uploadMatch[1], userId]);
      if (!row.rowCount || row.rows[0].processing_status !== 'UPLOADING') {
        sendJson(res, 404, { error: 'Upload session not found.' });
        return true;
      }
      const expectedSize = Number(row.rows[0].original_size_bytes);
      const contentLength = Number(req.headers['content-length']);
      if (contentLength !== expectedSize || expectedSize > MAX_UPLOAD_BYTES || req.headers['content-type'] !== row.rows[0].original_mime_type) {
        sendJson(res, 400, { error: 'Upload size does not match the authorized upload session.' });
        return true;
      }
      await storageAdapter.putStream(row.rows[0].original_object_key, req);
      res.writeHead(204, { 'Cache-Control': 'no-store' });
      res.end();
      return true;
    }

    if (uploadMatch && req.method === 'POST' && uploadMatch[2] === 'complete') {
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND owner_user_id = $2', [uploadMatch[1], userId]);
      if (!result.rowCount) {
        sendJson(res, 404, { error: 'Upload session not found.' });
        return true;
      }
      const row = result.rows[0];
      if (row.processing_status !== 'UPLOADING') {
        sendJson(res, 409, { error: 'Upload is not awaiting completion.' });
        return true;
      }
      const stored = await storageAdapter.head(row.original_object_key);
      if (stored.sizeBytes !== Number(row.original_size_bytes)) {
        sendJson(res, 409, { error: 'Uploaded file size does not match the authorized file size.' });
        return true;
      }
      const client = await repository.connect();
      let updated;
      try {
        await client.query('BEGIN');
        updated = await client.query(
          `UPDATE wavechord_media SET processing_status = 'QUEUED', authorization_verified = TRUE,
            authorization_evidence = COALESCE(authorization_evidence, 'authenticated owner attested at upload completion'), updated_at = NOW()
           WHERE media_id = $1 AND owner_user_id = $2 RETURNING *`,
          [uploadMatch[1], userId],
        );
        await client.query(
          `INSERT INTO wavechord_media_jobs (media_id, job_type) VALUES ($1, 'TRANSCODE')
           ON CONFLICT (media_id, job_type) DO UPDATE SET status = 'QUEUED', attempts = 0, available_at = NOW(), locked_at = NULL, last_error = NULL`,
          [uploadMatch[1]],
        );
        await client.query('COMMIT');
      } catch (error) {
        await client.query('ROLLBACK');
        throw error;
      } finally {
        client.release();
      }
      sendJson(res, 202, safePublicMedia(updated.rows[0]));
      return true;
    }

    if (hlsMatch && req.method === 'GET') {
      const objectPath = hlsMatch[2] || 'master.m3u8';
      if (!/^(?:master\.m3u8|[0-9]+p\/(?:index\.m3u8|segment_[0-9]{5}\.ts))$/.test(objectPath)) {
        sendJson(res, 404, { error: 'HLS asset not found.' });
        return true;
      }
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND processing_status = \'READY\'', [hlsMatch[1]]);
      if (!result.rowCount || !canAccess(result.rows[0], userId)) {
        sendJson(res, 404, { error: 'WaveChord video not found.' });
        return true;
      }
      const row = result.rows[0];
      const key = `${row.media_id}/variants/hls/${objectPath}`;
      if (objectPath.endsWith('.m3u8')) {
        let playlist;
        try { playlist = await storageAdapter.readText(key); } catch {
          sendJson(res, 404, { error: 'HLS playlist is unavailable.' });
          return true;
        }
        const basePath = path.posix.dirname(objectPath);
        const rewritten = playlist.split(/\r?\n/).map((line) => {
          if (!line || line.startsWith('#')) return line;
          const relative = path.posix.normalize(path.posix.join(basePath === '.' ? '' : basePath, line));
          if (!/^(?:master\.m3u8|[0-9]+p\/(?:index\.m3u8|segment_[0-9]{5}\.ts))$/.test(relative)) throw new Error('Invalid HLS asset reference.');
          return `/api/media/${row.media_id}/stream/hls/${relative}`;
        }).join('\n');
        res.writeHead(200, {
          'Content-Type': 'application/vnd.apple.mpegurl',
          'Cache-Control': 'private, no-store',
          'Access-Control-Allow-Origin': env.ALLOWED_ORIGINS || '*',
        });
        res.end(rewritten);
        return true;
      }
      const head = await storageAdapter.head(key);
      const range = parseByteRange(req.headers.range, head.sizeBytes);
      if (range === false) {
        res.writeHead(416, { 'Content-Range': `bytes */${head.sizeBytes}`, 'Cache-Control': 'private, no-store' });
        res.end();
        return true;
      }
      const asset = await storageAdapter.openStream(key, range);
      const start = range?.start ?? 0;
      const end = range?.end ?? head.sizeBytes - 1;
      const headers = {
        'Content-Type': 'video/mp2t',
        'Accept-Ranges': 'bytes',
        'Content-Length': String(end - start + 1),
        'Cache-Control': 'private, no-store',
        'Access-Control-Allow-Origin': env.ALLOWED_ORIGINS || '*',
      };
      if (range) headers['Content-Range'] = `bytes ${start}-${end}/${head.sizeBytes}`;
      res.writeHead(range ? 206 : 200, headers);
      await pipeline(asset.body, res);
      return true;
    }

    if (mediaMatch && req.method === 'GET' && !mediaMatch[2]) {
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1', [mediaMatch[1]]);
      if (!result.rowCount || result.rows[0].processing_status !== 'READY' || !canAccess(result.rows[0], userId)) {
        sendJson(res, 404, { error: 'WaveChord video not found or not ready.' });
        return true;
      }
      sendJson(res, 200, safePublicMedia(result.rows[0]));
      return true;
    }

    if (mediaMatch && req.method === 'POST' && mediaMatch[2] === 'download-link') {
      const body = await parseJsonRequest(req);
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND processing_status = \'READY\'', [mediaMatch[1]]);
      if (!result.rowCount) {
        sendJson(res, 404, { error: 'WaveChord video not found or not ready.' });
        return true;
      }
      const row = result.rows[0];
      if (!canAccess(row, userId)) {
        sendJson(res, 404, { error: 'WaveChord video not found.' });
        return true;
      }
      if (!row.authorization_verified || !DOWNLOADABLE_AUTHORIZATION.has(row.authorization_state)) {
        sendJson(res, 403, { error: 'This video is not authorized for offline download.' });
        return true;
      }
      const variant = (row.variants || []).find((item) => item.id === body.variantId);
      if (!variant?.objectKey || (!variant.mimeType?.startsWith('video/') && variant.streamType !== 'HLS')) {
        sendJson(res, 404, { error: 'Requested video quality is not available.' });
        return true;
      }
      if (variant.streamType === 'HLS') {
        sendJson(res, 200, {
          mediaId: row.media_id,
          variantId: variant.id,
          expiresInSeconds: 24 * 60 * 60,
          downloadUrl: `${reqUrl.origin}/api/media/${row.media_id}/stream/hls/master.m3u8`,
        });
        return true;
      }
      // Give long downloads enough time; the scoped signed URL is persisted by Media3's queue.
      const link = await storageAdapter.createDownloadUrl(variant.objectKey, 24 * 60 * 60);
      sendJson(res, 200, {
        mediaId: row.media_id,
        variantId: variant.id,
        expiresInSeconds: 24 * 60 * 60,
        downloadUrl: link.downloadUrl || `${reqUrl.origin}/api/media/${row.media_id}/stream/${variant.id}`,
      });
      return true;
    }

    if (mediaMatch && req.method === 'POST' && mediaMatch[2] === 'stream-link') {
      const body = await parseJsonRequest(req);
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND processing_status = \'READY\'', [mediaMatch[1]]);
      if (!result.rowCount || !canAccess(result.rows[0], userId)) {
        sendJson(res, 404, { error: 'WaveChord video not found or not ready.' });
        return true;
      }
      const row = result.rows[0];
      const variant = (row.variants || []).find((item) => item.id === body.variantId);
      if (!variant?.objectKey || (!variant.mimeType?.startsWith('video/') && variant.streamType !== 'HLS')) {
        sendJson(res, 404, { error: 'Requested video quality is not available.' });
        return true;
      }
      if (variant.streamType === 'HLS') {
        sendJson(res, 200, {
          mediaId: row.media_id,
          variantId: variant.id,
          expiresInSeconds: 24 * 60 * 60,
          streamUrl: `${reqUrl.origin}/api/media/${row.media_id}/stream/hls/master.m3u8`,
        });
        return true;
      }
      const link = await storageAdapter.createDownloadUrl(variant.objectKey, 24 * 60 * 60);
      sendJson(res, 200, {
        mediaId: row.media_id,
        variantId: variant.id,
        expiresInSeconds: 24 * 60 * 60,
        streamUrl: link.downloadUrl || `${reqUrl.origin}/api/media/${row.media_id}/stream/${variant.id}`,
      });
      return true;
    }

    if (progressiveMatch && req.method === 'GET') {
      const result = await repository.query('SELECT * FROM wavechord_media WHERE media_id = $1 AND processing_status = \'READY\'', [progressiveMatch[1]]);
      if (!result.rowCount || !canAccess(result.rows[0], userId)) {
        sendJson(res, 404, { error: 'WaveChord video not found or not ready.' });
        return true;
      }
      const variant = (result.rows[0].variants || []).find((item) => item.id === progressiveMatch[2] && item.mimeType?.startsWith('video/'));
      if (!variant?.objectKey) {
        sendJson(res, 404, { error: 'Requested video quality is not available.' });
        return true;
      }
      if (storageAdapter.mode === 's3') {
        const link = await storageAdapter.createDownloadUrl(variant.objectKey);
        res.writeHead(302, { Location: link.downloadUrl, 'Cache-Control': 'private, no-store' });
        res.end();
        return true;
      }
      const head = await storageAdapter.head(variant.objectKey);
      const range = parseByteRange(req.headers.range, head.sizeBytes);
      if (range === false) {
        res.writeHead(416, { 'Content-Range': `bytes */${head.sizeBytes}` });
        res.end();
        return true;
      }
      const start = range?.start ?? 0;
      const end = range?.end ?? head.sizeBytes - 1;
      const asset = await storageAdapter.openStream(variant.objectKey, range);
      res.writeHead(range ? 206 : 200, {
        'Content-Type': variant.mimeType,
        'Accept-Ranges': 'bytes',
        'Content-Length': String(end - start + 1),
        ...(range ? { 'Content-Range': `bytes ${start}-${end}/${head.sizeBytes}` } : {}),
        'Cache-Control': 'private, no-store',
      });
      await pipeline(asset.body, res);
      return true;
    }

    if (mediaMatch && req.method === 'POST' && mediaMatch[2] === 'authorize') {
      const provided = /^Bearer\s+(.+)$/i.exec(req.headers.authorization || '')?.[1] || '';
      const expected = env.MEDIA_ADMIN_TOKEN || '';
      if (!expected || provided !== expected) {
        sendJson(res, 403, { error: 'Administrative media approval is required.' });
        return true;
      }
      const body = await parseJsonRequest(req);
      const state = String(body.authorization || '').toUpperCase();
      const evidence = String(body.evidence || '').trim().slice(0, 2000);
      if (!VALID_AUTHORIZATION.has(state) || !evidence || state === 'YOUTUBE_EMBEDDED') {
        sendJson(res, 400, { error: 'Valid authorization state and evidence are required.' });
        return true;
      }
      const verified = true;
      const updated = await repository.query(
        `UPDATE wavechord_media SET authorization_state = $2, authorization_verified = $3,
          authorization_evidence = $4, updated_at = NOW() WHERE media_id = $1 RETURNING *`,
        [mediaMatch[1], state, verified, evidence],
      );
      if (!updated.rowCount) {
        sendJson(res, 404, { error: 'WaveChord video not found.' });
        return true;
      }
      sendJson(res, 200, safePublicMedia(updated.rows[0]));
      return true;
    }

    sendJson(res, 405, { error: 'Method not allowed for WaveChord media.' });
    return true;
  }

  return {
    isConfigured: () => Boolean(repository && storageAdapter),
    handle,
    initialize,
    processOneJob,
    close: async () => { if (typeof repository?.end === 'function') await repository.end(); },
  };
}
