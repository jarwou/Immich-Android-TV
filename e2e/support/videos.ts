import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { log } from '@giejay/android-e2e-runner/log'
import { api, immichUrl, seedAlbumWithPhotos, type SeededAlbum } from './immich.js'
import { previewRequeueRequest, shouldRequeuePreview } from './preview_provisioning.js'

const FIXTURES_DIR = path.resolve(import.meta.dirname, '..', 'fixtures')
const TRANSCODE_TIMEOUT_MS = 90_000

/**
 * Both hold 640x360 frames with a -90 degree display matrix. Immich's default policy transcodes
 * HEVC (baking the rotation into the frames) and serves small H.264 files unchanged.
 */
export const VERTICAL_HEVC = 'portrait-hevc-rotated.mp4'
export const VERTICAL_H264 = 'portrait-h264-rotated.mp4'

/** 640x360 H.264 without rotation, long enough to use the controls before it ends. */
const SHORT_LANDSCAPE = 'landscape-15s.mp4'

/** Seeds an album holding one video and waits until playback serves the expected version of it. */
export async function seedVideoAlbum(
  albumName: string,
  fixture: string,
  expectTranscode: boolean,
  apiKey: string,
  baseUrl = immichUrl(),
  processingTimeoutMs = TRANSCODE_TIMEOUT_MS,
): Promise<SeededAlbum> {
  const id = await uploadVideo(fixture, new Date(), expectTranscode, apiKey, baseUrl, processingTimeoutMs)
  const album = await api<{ id: string; albumName: string }>(baseUrl, 'POST', '/albums', { albumName, assetIds: [id] }, apiKey)
  log(`seeded video album "${albumName}" (${fixture}, transcoded: ${expectTranscode})`)
  return { id: album.id, name: album.albumName, assetIds: [id] }
}

/** Two distinct, synthetic clips, both served unchanged. */
export async function seedTrashVideoAlbum(
  albumName: string,
  apiKey: string,
  baseUrl = immichUrl(),
): Promise<SeededAlbum> {
  const first = await uploadVideo(SHORT_LANDSCAPE, new Date(), false, apiKey, baseUrl)
  const second = await uploadVideo(VERTICAL_H264, new Date(Date.now() - 60_000), false, apiKey, baseUrl)
  const assetIds = [first, second]
  const album = await api<{ id: string; albumName: string }>(baseUrl, 'POST', '/albums', { albumName, assetIds }, apiKey)
  return { id: album.id, name: album.albumName, assetIds }
}

/** Distinct durations make it possible to prove that the player moved to a different clip. */
export async function seedReviewVideoAlbum(
  albumName: string,
  apiKey: string,
  baseUrl = immichUrl(),
): Promise<SeededAlbum> {
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-review-speed-'))
  try {
    const assetIds: string[] = []
    const fixtures = [{ seconds: 20, colour: 'blue' }, { seconds: 24, colour: 'orange' }]
    for (const [index, fixture] of fixtures.entries()) {
      const output = path.join(dir, `review-${fixture.seconds}.mp4`)
      execFileSync('ffmpeg', [
        '-hide_banner', '-loglevel', 'error', '-y',
        '-f', 'lavfi', '-i', `color=c=${fixture.colour}:s=640x360:r=30:d=${fixture.seconds}`,
        '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo',
        '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2', '-pix_fmt', 'yuv420p',
        '-c:a', 'aac', '-shortest', '-movflags', '+faststart', output,
      ], { timeout: 30_000 })
      assetIds.push(await uploadVideo(output, new Date(Date.now() - index * 60_000), false, apiKey, baseUrl))
    }
    const album = await api<{ id: string; albumName: string }>(baseUrl, 'POST', '/albums', { albumName, assetIds }, apiKey)
    return { id: album.id, name: album.albumName, assetIds }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

/** A full 30-minute 30 fps seekable clip without a long encode or large upload. */
export async function seedLongReviewVideo(albumName: string, apiKey: string): Promise<SeededAlbum> {
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-long-review-'))
  try {
    const source = path.join(dir, 'two-seconds.mp4')
    const output = path.join(dir, 'thirty-minutes.mp4')
    execFileSync('ffmpeg', [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-f', 'lavfi', '-i', 'color=c=blue:s=320x180:r=30:d=2',
      '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2', '-pix_fmt', 'yuv420p',
      '-g', '60', '-movflags', '+faststart', source,
    ], { timeout: 30_000 })
    execFileSync('ffmpeg', [
      '-hide_banner', '-loglevel', 'error', '-y', '-stream_loop', '899', '-i', source,
      '-c', 'copy', '-t', '1800', '-movflags', '+faststart', output,
    ], { timeout: 30_000 })
    return await seedVideoAlbum(albumName, output, false, apiKey)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

/** Frame-number barcode: six payload bands plus white/black guard bands. */
export async function seedFrameStepVideo(albumName: string, fps: number, apiKey: string): Promise<SeededAlbum> {
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-frame-step-'))
  try {
    const width = 320
    const height = 180
    const count = fps * 12
    const pixels = Buffer.alloc(width * height * count)
    for (let frame = 0; frame < count; frame++) {
      const row = Buffer.alloc(width)
      for (let band = 0; band < 8; band++) {
        const lit = band === 0 || (band < 7 && (frame & (1 << (band - 1))) !== 0)
        row.fill(lit ? 255 : 0, band * width / 8, (band + 1) * width / 8)
      }
      for (let y = 0; y < height; y++) row.copy(pixels, (frame * height + y) * width)
    }
    const output = path.join(dir, `frames-${fps}.mp4`)
    execFileSync('ffmpeg', [
      '-hide_banner', '-loglevel', 'error', '-y', '-f', 'rawvideo', '-pixel_format', 'gray',
      '-video_size', `${width}x${height}`, '-framerate', String(fps), '-i', 'pipe:0',
      '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2', '-pix_fmt', 'yuv420p',
      '-g', String(fps * 2), '-movflags', '+faststart', output,
    ], { input: pixels, timeout: 30_000 })
    return await seedVideoAlbum(albumName, output, false, apiKey)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

/** Seeds an album that shows a photo, a video and another photo, in that order. */
export async function seedVideoBetweenPhotos(
  albumName: string,
  apiKey: string,
  baseUrl = immichUrl(),
): Promise<SeededAlbum> {
  const album = await seedAlbumWithPhotos(albumName, 2, baseUrl, apiKey)
  // The two photos are taken a minute apart, so this one falls between them.
  const takenAt = new Date(Date.now() - 30_000)
  const id = await uploadVideo(SHORT_LANDSCAPE, takenAt, false, apiKey, baseUrl)
  await api(baseUrl, 'PUT', `/albums/${album.id}/assets`, { ids: [id] }, apiKey)
  log(`added a video between the photos of "${albumName}"`)
  return { ...album, assetIds: [...album.assetIds, id] }
}

export async function uploadVideo(
  fixture: string,
  takenAt: Date,
  expectTranscode: boolean,
  apiKey: string,
  baseUrl: string,
  processingTimeoutMs = TRANSCODE_TIMEOUT_MS,
): Promise<string> {
  const original = readFileSync(path.resolve(FIXTURES_DIR, fixture))
  const timestamp = takenAt.toISOString()
  const form = new FormData()
  form.append('deviceAssetId', `e2e-video-${Date.now()}`)
  form.append('deviceId', 'e2e-device')
  form.append('fileCreatedAt', timestamp)
  form.append('fileModifiedAt', timestamp)
  form.append('assetData', new Blob([original], { type: 'video/mp4' }), path.basename(fixture))
  const { id } = await api<{ id: string }>(baseUrl, 'POST', '/assets', form, apiKey)
  await waitForVideoProcessing(baseUrl, apiKey, id, original, expectTranscode, processingTimeoutMs)
  return id
}

async function waitForVideoProcessing(
  baseUrl: string,
  apiKey: string,
  assetId: string,
  original: Buffer,
  expectTranscode: boolean,
  processingTimeoutMs: number,
): Promise<void> {
  const headers = { 'x-api-key': apiKey }
  const start = Date.now()
  const deadline = start + processingTimeoutMs
  let previewRequeued = false
  let thumbnailStatus: number | undefined
  let playbackStatus: number | undefined
  while (Date.now() < deadline) {
    const thumbnail = await fetch(`${baseUrl}/api/assets/${assetId}/thumbnail?size=preview`, { headers })
    thumbnailStatus = thumbnail.status
    await thumbnail.arrayBuffer()
    if (processingTimeoutMs > TRANSCODE_TIMEOUT_MS &&
        shouldRequeuePreview(thumbnail.status, Date.now() - start, previewRequeued)) {
      // The isolated Immich server can miss a background thumbnail job after upload.
      // Ask it to generate the real preview for this single synthetic asset; still
      // require HTTP success and an exact-original playback match before starting.
      await api(baseUrl, 'POST', '/assets/jobs', previewRequeueRequest(assetId), apiKey)
      previewRequeued = true
      log(`Requeued missing stress-test preview for ${assetId}`)
    }
    // A preview is required anyway. Do not repeatedly download a large original
    // while the server is still generating its thumbnail.
    if (thumbnail.ok) {
      const playback = await fetch(`${baseUrl}/api/assets/${assetId}/video/playback`, { headers })
      playbackStatus = playback.status
      const served = Buffer.from(await playback.arrayBuffer())
      const isTranscoded = playback.ok && !served.equals(original)
      if (playback.ok && isTranscoded === expectTranscode) return
    }
    await new Promise((resolve) => setTimeout(resolve, 1000))
  }
  throw new Error(
    `Immich did not serve ${expectTranscode ? 'a transcode of' : 'the original'} video ${assetId} within ${processingTimeoutMs} ms` +
    ` (preview HTTP ${thumbnailStatus ?? 'not requested'}, playback HTTP ${playbackStatus ?? 'not requested'})`,
  )
}
