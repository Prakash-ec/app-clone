# WaveChord media deployment

The API stores metadata and job state in PostgreSQL. Original files, variants, HLS playlists, and thumbnails live in S3-compatible object storage. `MEDIA_STORAGE_PROVIDER=local` is only for local development: Render's service filesystem is not the durable media store. Transcoding runs in the separate `wavechord-media-worker` service, using the same Docker image with FFmpeg installed.

## Configure before deploying

Set the same values on the web service and worker for `DATABASE_URL`, `DATABASE_SSL`, `MEDIA_STORAGE_PROVIDER`, `MEDIA_S3_BUCKET`, `MEDIA_S3_REGION`, `MEDIA_S3_ENDPOINT` (blank for AWS), `MEDIA_S3_ACCESS_KEY_ID`, and `MEDIA_S3_SECRET_ACCESS_KEY`. Also set both Google client IDs to the audience used by WaveChord Google sign-in. Set `MEDIA_ADMIN_TOKEN` on the web service to a long random secret. Never put credentials in the Android app or source control.

The owner upload endpoint records an authenticated Google account and an explicit rights attestation. It is a claim by the uploader, not independent proof of copyright. Non-owner licensed/public-domain submissions must be reviewed and approved with `MEDIA_ADMIN_TOKEN` before they become shareable/downloadable. YouTube IDs are not accepted as WaveChord media.

The worker creates 144p–1080p MP4 variants only where the source has enough pixels, plus an HLS master and thumbnail. `MEDIA_MAX_OUTPUT_HEIGHT` caps the ladder; raise it only after sizing worker CPU/memory and object storage. Uploads currently cap at 5 GiB to stay within S3 single PUT limits; larger originals require a multipart upload implementation. For local development, install `ffmpeg` and set `MEDIA_STORAGE_PROVIDER=local` plus `MEDIA_STORAGE_ROOT`.

## Persistent resources and costs

The Render Blueprint uses a small web service and a 2 CPU / 4 GB worker. Render currently lists the `2c-4g` plan at $85/month; the worker runs continuously, so this is the dominant fixed cost before PostgreSQL. Use a smaller plan only for test media and expect 4K transcodes to need more memory/time. Render lists managed PostgreSQL compute from $6/month, with storage billed separately. S3 storage is usage-based and also bills requests and data transfer; at the commonly listed US Standard rate of about $0.023/GiB-month, 100 GiB costs about $2.30/month and 1 TiB about $23.55/month before requests/egress. Actual totals depend on region, output-to-original size ratio, CDN/egress, retention, upload volume, and worker runtime. Recheck the [Render pricing page](https://render.com/pricing) and [AWS S3 pricing calculator](https://calculator.aws/#/createCalculator/S3) for the chosen region and traffic.

No cloud service was provisioned or deployed as part of this source change. Configure the synced secret values, PostgreSQL, and object bucket in Render before enabling uploads.
