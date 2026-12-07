CREATE TABLE IF NOT EXISTS wavechord_media (
  media_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_user_id TEXT NOT NULL,
  title TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  thumbnail_key TEXT,
  duration_ms BIGINT NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
  authorization_state TEXT NOT NULL CHECK (authorization_state IN (
    'OWNED', 'LICENSED', 'PUBLIC_DOMAIN', 'DOWNLOAD_ALLOWED', 'STREAM_ONLY', 'YOUTUBE_EMBEDDED'
  )),
  authorization_verified BOOLEAN NOT NULL DEFAULT FALSE,
  authorization_evidence TEXT,
  processing_status TEXT NOT NULL DEFAULT 'UPLOADING' CHECK (processing_status IN (
    'UPLOADING', 'QUEUED', 'PROCESSING', 'READY', 'FAILED'
  )),
  original_object_key TEXT NOT NULL,
  original_mime_type TEXT NOT NULL,
  original_size_bytes BIGINT NOT NULL CHECK (original_size_bytes > 0),
  variants JSONB NOT NULL DEFAULT '[]'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS wavechord_media_owner_idx ON wavechord_media (owner_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS wavechord_media_ready_idx ON wavechord_media (processing_status, authorization_state);

CREATE TABLE IF NOT EXISTS wavechord_media_jobs (
  job_id BIGSERIAL PRIMARY KEY,
  media_id UUID NOT NULL REFERENCES wavechord_media(media_id) ON DELETE CASCADE,
  job_type TEXT NOT NULL CHECK (job_type IN ('TRANSCODE')),
  status TEXT NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'PROCESSING', 'FAILED', 'COMPLETED')),
  attempts INTEGER NOT NULL DEFAULT 0,
  available_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  locked_at TIMESTAMPTZ,
  last_error TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  UNIQUE (media_id, job_type)
);

CREATE INDEX IF NOT EXISTS wavechord_media_jobs_queue_idx ON wavechord_media_jobs (status, available_at, created_at);
