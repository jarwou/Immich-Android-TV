/** Capture a real 4K60 AVC/HEVC -> 1080p H264 HLS session with no emulator running. */
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { captureAsset, type RecordedAsset } from './cached_hls.js'
import { api, ensureAdminAndApiKey, immichUrl } from './immich.js'
import { seedPlaybackStressAlbum } from './playback_stress_fixture.js'
import { writeRecordedHls } from './recorded_hls.js'

type Profile = Record<string, unknown> & { ffmpeg: Record<string, unknown> & {
  realtime: { enabled: boolean; resolutions: number[]; videoCodecs: string[] }
} }

async function setProducerProfile(base: string, key: string, original: Profile) {
  await api(base, 'PUT', '/system-config', {
    ...original,
    ffmpeg: {
      ...original.ffmpeg, transcode: 'disabled', threads: 2,
      realtime: { enabled: true, resolutions: [1080], videoCodecs: ['h264'] },
    },
  }, key)
  const actual = await api<Profile>(base, 'GET', '/system-config', undefined, key)
  assert.equal(actual.ffmpeg.transcode, 'disabled')
  assert.equal(actual.ffmpeg.threads, 2)
  assert.deepEqual(actual.ffmpeg.realtime.resolutions, [1080])
  assert.deepEqual(actual.ffmpeg.realtime.videoCodecs, ['h264'])
  assert.ok(actual.ffmpeg.realtime.enabled)
}

function inspectCapture(asset: RecordedAsset, clip: string, expectedSeconds: number) {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-recorded-hls-'))
  try {
    const variant = [...asset.files.keys()].find(name => name.endsWith('/playlist.m3u8'))
    assert.ok(variant)
    const variantBase = path.posix.dirname(variant) + '/'
    for (const [name, file] of asset.files) {
      if (name.startsWith(variantBase)) writeFileSync(path.join(directory, path.basename(name)), file.bytes)
    }
    const raw = execFileSync('ffprobe', [
      '-v', 'error', '-select_streams', 'v:0', '-show_entries',
      'stream=codec_name,width,height,avg_frame_rate,r_frame_rate', '-of', 'json',
      path.join(directory, 'playlist.m3u8'),
    ], { encoding: 'utf8', timeout: 60_000 })
    const video = JSON.parse(raw).streams[0]
    assert.equal(video.codec_name, 'h264')
    assert.equal(video.width, 1920)
    assert.equal(video.height, 1080)
    assert.ok([video.avg_frame_rate, video.r_frame_rate].some(value => {
      const [n, d] = String(value).split('/').map(Number)
      return Math.abs(n / d - 60000 / 1001) <= 0.1
    }), 'Captured HLS did not preserve 60 fps')
    const playlist = asset.files.get(variant)!.bytes.toString()
    const durations = [...playlist.matchAll(/^#EXTINF:([\d.]+),/gm)].map(match => Number(match[1]))
    const ready = durations.map((_, index) => asset.availabilityMs.get(variantBase + 'seg_' + index + '.m4s'))
    assert.ok(ready.length > 1 && ready.every(value => value !== undefined), 'Missing segment response times')
    const times = ready as number[]
    const mediaSeconds = durations.reduce((sum, value) => sum + value, 0)
    assert.ok(Math.abs(mediaSeconds - expectedSeconds) < 0.2, 'Incomplete captured video')
    const gaps = times.slice(1).map((time, index) => time - times[index])
    const rate = durations.slice(1).reduce((sum, value) => sum + value, 0) * 1000 /
      (times[times.length - 1] - times[0])
    console.log('RECORDED LIVE ' + JSON.stringify({
      clip, video, mediaSeconds, segments: times.length, firstSegmentMs: times[0],
      lastSegmentMs: times[times.length - 1], steadyMediaRate: rate, maxSegmentGapMs: Math.max(...gaps),
      segmentResponseMs: times,
    }))
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

const output = process.argv[2]
assert.ok(output, 'Expected a capture output directory')
const base = immichUrl()
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname), 'Only an isolated local test server may be modified')
assert.equal(process.env.E2E_STRESS_HEVC_60, '1', 'Both source clips must be 4K60')
const key = await ensureAdminAndApiKey(base)
const original = await api<Profile>(base, 'GET', '/system-config', undefined, key)
try {
  await setProducerProfile(base, key, original)
  const album = await seedPlaybackStressAlbum('Recorded moving 4K60', key)
  assert.equal(album.assetIds.length, 2)
  const assets: RecordedAsset[] = []
  for (const [index, id] of album.assetIds.entries()) {
    const captured = await captureAsset(base, id, key)
    inspectCapture(captured, index === 0 ? 'avc-4k60' : 'hevc-4k60', index === 0 ? 30 : 36)
    assets.push(captured)
  }
  writeRecordedHls(output, assets)
} finally {
  await api(base, 'PUT', '/system-config', original, key)
}
