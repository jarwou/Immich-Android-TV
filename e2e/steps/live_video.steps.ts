import { After, Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { eventually } from '@giejay/android-e2e-runner/ui'
import { captureScreenPixels } from '../support/screen_pixels.js'
import { seed4kLiveVideoAlbum } from '../support/live_video_fixture.js'
import { api, immichUrl } from '../support/immich.js'
import type { ImmichWorld } from '../support/world.js'

type StreamingConfig = Record<string, unknown> & {
  ffmpeg: Record<string, unknown> & {
    realtime: { enabled: boolean; resolutions: number[]; videoCodecs: string[] }
  }
}

// These changes are made only to the isolated e2e server and restored after each scenario.
const originalConfigs = new WeakMap<ImmichWorld, StreamingConfig>()

async function configureStreaming(world: ImmichWorld, enabled: boolean, resolution: number, liveOnly = false, codec = 'h264', encoderThreads = 0) {
  const key = world.requireApiKey()
  const config = await api<StreamingConfig>(immichUrl(), 'GET', '/system-config', undefined, key)
  originalConfigs.set(world, config)
  await api(immichUrl(), 'PUT', '/system-config', {
    ...config,
    ffmpeg: {
      ...config.ffmpeg,
      ...(liveOnly ? { transcode: 'disabled' } : {}),
      ...(encoderThreads > 0 ? { threads: encoderThreads } : {}),
      realtime: { enabled, resolutions: [resolution], videoCodecs: [codec] },
    },
  }, key)
  const updated = await api<StreamingConfig>(immichUrl(), 'GET', '/system-config', undefined, key)
  if (updated.ffmpeg.realtime.enabled !== enabled || (enabled && !updated.ffmpeg.realtime.resolutions.includes(resolution))) {
    throw new Error('The test server did not save the expected real-time transcoding settings')
  }
  if (enabled && !updated.ffmpeg.realtime.videoCodecs.includes(codec)) throw new Error('Unexpected live video codec')
  if (liveOnly && updated.ffmpeg.transcode !== 'disabled') throw new Error('Offline transcoding is still enabled')
  if (encoderThreads > 0 && updated.ffmpeg.threads !== encoderThreads) {
    throw new Error('The test server did not apply the expected encoder thread count')
  }
}

Given(/^the Immich test server has live video (enabled|disabled)$/, async function (this: ImmichWorld, state: string) {
  await configureStreaming(this, state === 'enabled', 480)
})

Given('the Immich test server uses the stress-test live streaming profile', async function (this: ImmichWorld) {
  const codec = process.env.E2E_STRESS_CODEC ?? 'h264'
  const resolution = Number(process.env.E2E_STRESS_RESOLUTION ?? '1080')
  if (!['h264', 'hevc'].includes(codec) || ![480, 720, 1080].includes(resolution)) {
    throw new Error('Unexpected stress-test streaming profile')
  }
  const threads = Number(process.env.E2E_STRESS_ENCODER_THREADS ?? '0')
  if (!Number.isInteger(threads) || threads < 0) throw new Error('Invalid stress encoder thread count')
  await configureStreaming(this, true, resolution, true, codec, threads)
  log(`Stress profile: ${codec} ${resolution}p, offline transcoding disabled, encoder threads ${threads || 'default'}`)
})

Given('the Immich test server has 1080p live video enabled without offline transcoding', async function (this: ImmichWorld) {
  await configureStreaming(this, true, 1080, true)
})

Given(
  'the Immich test server has an album {string} containing a 4K 60 fps test clip',
  { timeout: 300_000 },
  async function (this: ImmichWorld, albumName: string) {
    this.seededAlbums.push(await seed4kLiveVideoAlbum(albumName, this.requireApiKey()))
  },
)


async function verifyHlsSegment(url: string, headers: Record<string, string>, expectedBox: string) {
  const result = await fetch(url, { headers, signal: AbortSignal.timeout(30_000) })
  if (!result.ok) throw new Error(`HLS segment HTTP ${result.status}: ${(await result.text()).slice(0, 400)}`)
  const bytes = Buffer.from(await result.arrayBuffer())
  if (!bytes.includes(Buffer.from(expectedBox))) throw new Error(`HLS segment did not contain an MP4 ${expectedBox} box`)
  log(`HLS segment verified: ${expectedBox}, ${bytes.length} bytes`)
}

// Verify the actual server endpoint independently of the Android player; allow time
// for background keyframe indexing after a new upload. Close the probe session.
Given('the server can supply an HLS playlist for the seeded video', { timeout: 150_000 }, async function (this: ImmichWorld) {
  const assetId = this.seededAlbums.at(-1)?.assetIds[0]
  if (!assetId) throw new Error('No video has been seeded')
  const base = `${immichUrl()}/api/assets/${assetId}/video/stream/`
  const headers = { 'x-api-key': this.requireApiKey() }
  const deadline = Date.now() + 45_000
  let master = ''
  while (Date.now() < deadline) {
    const res = await fetch(`${base}main.m3u8`, { headers, signal: AbortSignal.timeout(20_000) })
    master = await res.text()
    if (res.ok) break
    log(`HLS master HTTP ${res.status}: ${master.slice(0, 400)}`)
    if (res.status !== 404 || !master.includes('metadata')) {
      throw new Error(`Server HLS master returned HTTP ${res.status}: ${master.slice(0, 400)}`)
    }
    await new Promise((resolve) => setTimeout(resolve, 1000))
  }
  const variant = master.split('\n').find((line) => /^[0-9a-f-]{36}\/\d+\/playlist\.m3u8$/.test(line.trim()))?.trim()
  if (!master.startsWith('#EXTM3U') || !variant) throw new Error(`No HLS variants were ready: ${master.slice(0, 400)}`)
  const sessionId = variant.split('/')[0]
  try {
    const res = await fetch(`${base}${variant}`, { headers: { ...headers, 'x-immich-hls-pos': '0' }, signal: AbortSignal.timeout(20_000) })
    const media = await res.text()
    if (!res.ok || !media.includes('#EXT-X-MAP:')) {
      throw new Error(`Server HLS media playlist HTTP ${res.status}: ${media.slice(0, 400)}`)
    }
    log(`HLS server master and media playlists verified: ${master.split('\n').find((line) => line.startsWith('#EXT-X-STREAM-INF:'))}`)
    const segmentBase = new URL('.', `${base}${variant}`).href
    await verifyHlsSegment(`${segmentBase}init.mp4`, { ...headers, 'x-immich-hls-init-segment': '0' }, 'ftyp')
    await verifyHlsSegment(`${segmentBase}seg_0.m4s`, headers, 'moof')
  } finally {
    const closed = await fetch(`${base}${sessionId}`, { method: 'DELETE', headers, signal: AbortSignal.timeout(10_000) })
    if (!closed.ok) log(`HLS probe session close returned HTTP ${closed.status}`)
  }
})

Then('the live test clip changes colours during playback', { timeout: 90_000 }, async () => {
  const states: string[] = []
  await eventually('three different consecutive colour states of the video', async () => {
    const screen = captureScreenPixels()
    const top = screen.at(0.45, 0.35)
    const bottom = screen.at(0.45, 0.65)
    const blueAbove = top.b - top.r > 80 && bottom.r - bottom.b > 80
    const orangeAbove = top.r - top.b > 80 && bottom.b - bottom.r > 80
    const current = blueAbove ? 'blue' : orangeAbove ? 'orange' : null
    if (current && states.at(-1) !== current) states.push(current)
    return states.length >= 3
  }, 70_000)
})

After(async function (this: ImmichWorld) {
  const original = originalConfigs.get(this)
  if (!original) return
  await api(immichUrl(), 'PUT', '/system-config', original, this.requireApiKey())
  originalConfigs.delete(this)
})

When('I clear live video playback logs', () => {
  adb(process.env.E2E_UDID || undefined, 'logcat', '-c')
})

Then(/^live video playback (fell back|did not fall back) to normal playback$/, { timeout: 45_000 }, async (expected: string) => {
  let logs = ''
  const expectFallback = expected === 'fell back'
  const fallbackMessage = 'Live video stream failed; falling back to normal playback'
  try {
    // A retained thumbnail can satisfy the pixel assertion before HLS even
    // receives its first response. Wait for the decoder of the expected route.
    await eventually(`HLS playback ${expected} with a decoded frame`, async () => {
      logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
      const attempted = logs.indexOf('Preparing live video stream')
      const fallback = logs.indexOf(fallbackMessage)
      if (attempted < 0) return false
      if (expectFallback) {
        const direct = logs.indexOf('Preparing direct video', fallback)
        return fallback > attempted && direct > fallback &&
          logs.indexOf('Direct first frame in', direct) > direct
      }
      return fallback < 0 && logs.indexOf('Live first frame in', attempted) > attempted
    }, 35_000)
  } catch (error) {
    throw new Error(`Expected HLS playback ${expected} to normal playback with a decoded frame:\n${logs}`, { cause: error })
  }
  log(`Verified HLS playback ${expected}:\n${logs}`)
})

Then('the live player reports a {int} by {int} video', (width: number, height: number) => {
  const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  if (!logs.includes(`Live video size: ${width}x${height}`)) {
    throw new Error(`The live player did not report a ${width}x${height} video:\n${logs}`)
  }
})

Then('the live player has rendered a first frame', { timeout: 45_000 }, async () => {
  await eventually('the live decoder rendered a first frame', async () => {
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
    return logs.includes('Live first frame in')
  }, 35_000)
})

Then('the direct player has rendered a first frame', { timeout: 45_000 }, async () => {
  await eventually('the direct decoder rendered a first frame', async () => {
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
    return logs.includes('Direct first frame in')
  }, 35_000)
})
