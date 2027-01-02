import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { log } from '@giejay/android-e2e-runner/log'
import type { CachedAsset } from './cached_hls.js'
import { api, immichUrl, type SeededAlbum } from './immich.js'
import { seedVideoAlbum, VERTICAL_H264 } from './videos.js'

/**
 * Reproduce the QSV failure independently of runner hardware: the actual Immich asset has
 * a portrait display matrix, but the provided 1080p HLS stream contains its unrotated
 * landscape pixels and no matrix. Raw frames between the FFmpeg invocations guarantee
 * that no container rotation metadata survives.
 */
export async function seedSidewaysPortrait(
  albumName: string, orientation: number, apiKey: string,
): Promise<{ album: SeededAlbum; hls: CachedAsset }> {
  assert.ok(orientation === 6 || orientation === 8)
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-sideways-hls-'))
  try {
    const original = path.resolve(import.meta.dirname, '..', 'fixtures', VERTICAL_H264)
    const fixture = orientation === 6 ? original : path.join(dir, 'counter-clockwise.mp4')
    if (orientation === 8) {
      ffmpeg(['-display_rotation:v:0', '90', '-i', original, '-map', '0', '-c', 'copy', fixture])
    }
    const album = await seedVideoAlbum(albumName, fixture, false, apiKey)
    const id = album.assetIds[0]
    const asset = await api<{ width: number; height: number; exifInfo: { orientation: string | number } }>(
      immichUrl(), 'GET', `/assets/${id}`, undefined, apiKey,
    )
    assert.equal(Number(asset.exifInfo.orientation), orientation, 'Source rotation metadata must come from Immich')
    assert.ok(asset.height > asset.width, 'Immich must identify the original as a portrait')
    const hls = prepareLandscapeHls(dir, original, id)
    log(`Prepared unrotated 1920x1080 HLS for portrait orientation ${orientation}`)
    return { album, hls }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

function ffmpeg(args: string[]): void {
  execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { timeout: 120_000 })
}

function prepareLandscapeHls(dir: string, original: string, assetId: string): CachedAsset {
  const raw = path.join(dir, 'frames.raw')
  // The committed portrait fixture is 640x360 at 10fps; preserve every frame as stored.
  ffmpeg(['-noautorotate', '-i', original, '-map', '0:v:0', '-pix_fmt', 'yuv420p', '-f', 'rawvideo', raw])
  ffmpeg([
    '-f', 'rawvideo', '-pixel_format', 'yuv420p', '-video_size', '640x360', '-framerate', '10', '-i', raw,
    '-vf', 'scale=1920:1080', '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2',
    '-pix_fmt', 'yuv420p', '-g', '20', '-sc_threshold', '0',
    '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0', '-hls_segment_type', 'fmp4',
    '-hls_segment_filename', path.join(dir, 'seg_%d.m4s'), path.join(dir, 'playlist.m3u8'),
  ])
  const probe = JSON.parse(execFileSync('ffprobe', [
    '-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height:stream_side_data=rotation',
    '-of', 'json', path.join(dir, 'init.mp4'),
  ], { encoding: 'utf8', timeout: 15_000 })) as {
    streams: { width: number; height: number; side_data_list?: { rotation?: number }[] }[]
  }
  const stream = probe.streams[0]
  assert.equal(stream.width, 1920)
  assert.equal(stream.height, 1080)
  assert.ok(!stream.side_data_list?.some(data => data.rotation), 'HLS fixture unexpectedly retained rotation')
  const basePath = `/api/assets/${assetId}/video/stream/`
  const sessionPath = basePath + randomUUID()
  const variantPath = sessionPath + '/0/'
  const playlistType = 'application/vnd.apple.mpegurl'
  const files: CachedAsset['files'] = new Map()
  const master = `#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080\n${variantPath.slice(basePath.length)}playlist.m3u8\n`
  files.set(basePath + 'main.m3u8', { bytes: Buffer.from(master), contentType: playlistType })
  const media = readFileSync(path.join(dir, 'playlist.m3u8'))
  files.set(variantPath + 'playlist.m3u8', { bytes: media, contentType: playlistType })
  const segments = media.toString().split('\n').filter(line => /^seg_\d+\.m4s$/.test(line))
  assert.ok(segments.length > 1, 'Expected multiple HLS segments')
  for (const filename of ['init.mp4', ...segments]) {
    files.set(variantPath + filename, { bytes: readFileSync(path.join(dir, filename)), contentType: 'video/mp4' })
  }
  return { basePath, sessionPath, files }
}
