import assert from 'node:assert/strict'
import { mkdirSync, writeFileSync } from 'node:fs'
import { Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { byTagMatching, dpadSelect, eventually } from '@giejay/android-e2e-runner/ui'
import { captureScreenPixels } from '../support/screen_pixels.js'
import { seedPlaybackStressAlbum } from '../support/playback_stress_fixture.js'
import type { ImmichWorld } from '../support/world.js'

const control = (id: string) => byTagMatching(`.*:id/${id}`)
const pos = control('slider_video_position')
const duration = control('slider_video_duration')
const play = control('slider_ctrl_play_pause')
const speed = control('slider_ctrl_speed')
const SWITCH_TIMEOUT_MS = 90_000
const SAMPLE_WINDOW_MS = 8_000

function timeMs(value: string): number {
  const m = /^(\d+):(\d\d)\.(\d)$/.exec(value)
  assert.ok(m, `Expected fractional timeline value, got "${value}"`)
  return (Number(m[1]) * 60 + Number(m[2])) * 1000 + Number(m[3]) * 100
}

async function positionMs(): Promise<number> {
  return timeMs(await $(pos).getText())
}

function movingFrameSignature(): string {
  const screen = captureScreenPixels()
  const pixels: string[] = []
  // Avoid the date and lower transport overlay. Quantise colours to reduce noise.
  for (let y = 2; y < 10; y++) {
    for (let x = 1; x < 20; x++) {
      const { r, g, b } = screen.at(x / 20, y / 13)
      pixels.push(`${r >> 4},${g >> 4},${b >> 4}`)
    }
  }
  return pixels.join(';')
}

async function waitForMovingTimeline(previousDuration?: number): Promise<number> {
  const start = performance.now()
  let actualDuration = 0
  await eventually('a distinct stress clip is playing at normal speed', async () => {
    actualDuration = timeMs(await $(duration).getText())
    const different = previousDuration === undefined || Math.abs(actualDuration - previousDuration) > 4_000
    return actualDuration >= 29_000 && different &&
      await $(play).getAttribute('content-desc') === 'Pause' &&
      (await $(speed).getAttribute('content-desc'))?.includes('1×') === true &&
      await positionMs() >= 500
  }, SWITCH_TIMEOUT_MS)
  log(`Playback timeline ready after ${Math.round(performance.now() - start)} ms; duration ${actualDuration} ms`)
  return actualDuration
}

Given('the Immich test server has an album {string} with moving 4K AVC and HEVC clips', { timeout: 660_000 },
  async function (this: ImmichWorld, albumName: string) {
    this.seededAlbums.push(await seedPlaybackStressAlbum(albumName, this.requireApiKey()))
  })

Given('the Immich test server has an album {string} with prepared 1080p stress clips', { timeout: 660_000 },
  async function (this: ImmichWorld, albumName: string) {
    const codec = process.env.E2E_STRESS_CODEC
    assert.ok(codec === 'h264' || codec === 'hevc', 'Unknown prepared codec')
    this.seededAlbums.push(await seedPlaybackStressAlbum(albumName, this.requireApiKey(), codec))
  })

Then('the prepared stress profile remained active', () => {
  const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  assert.ok(!logs.includes('Preparing live video stream'), 'The prepared control must play directly without HLS')
})

Then('the first stress clip is playing at normal speed', { timeout: 120_000 }, async () => {
  await waitForMovingTimeline()
})

When('I switch to the other stress clip', { timeout: 120_000 }, async () => {
  const before = timeMs(await $(duration).getText())
  const start = performance.now()
  await dpadSelect(control('slider_ctrl_next'))
  await waitForMovingTimeline(before)
  log(`Clip transition took ${Math.round(performance.now() - start)} ms including remote selection`)
})

Then('the stress clip moves smoothly for eight seconds', { timeout: 90_000 }, async function (this: ImmichWorld) {
  // A raw screencap on the software GPU can itself interfere with video rendering.
  // Measure uninterrupted playback using only lightweight timeline reads.
  const beforeFrame = movingFrameSignature()
  const samples: Array<{ wallMs: number; mediaMs: number }> = []
  const start = performance.now()
  do {
    const mediaMs = await positionMs()
    const wallMs = performance.now() - start
    samples.push({ wallMs, mediaMs })
    await browser.pause(500)
  } while (performance.now() - start < SAMPLE_WINDOW_MS || samples.length < 4)
  const first = samples[0]
  const last = samples.at(-1)!
  const rate = (last.mediaMs - first.mediaMs) / (last.wallMs - first.wallMs)
  let lastMovement = first.wallMs
  let longestStall = 0
  for (const [index, sample] of samples.entries()) {
    if (index > 0 && sample.mediaMs > samples[index - 1].mediaMs) lastMovement = sample.wallMs
    else longestStall = Math.max(longestStall, sample.wallMs - lastMovement)
  }
  const afterFrame = movingFrameSignature()
  const distinctFrames = beforeFrame === afterFrame ? 1 : 2
  const maxSampleGap = Math.max(...samples.slice(1).map((sample, index) => sample.wallMs - samples[index].wallMs))
  const profile = `${process.env.E2E_STRESS_MODE ?? 'live'}-${process.env.E2E_STRESS_CODEC}-${process.env.E2E_STRESS_RESOLUTION}`
  mkdirSync('reports/playback-stress', { recursive: true })
  const output = { profile, durationMs: timeMs(await $(duration).getText()), rate, longestStall, maxSampleGap, distinctFrames, samples }
  writeFileSync(`reports/playback-stress/${profile}-${Date.now()}.json`, JSON.stringify(output, null, 2))
  log(`STRESS RESULT ${JSON.stringify(output)}`)
  // This is a coarse freeze/rate check, not a frame-accurate 60 fps benchmark.
  assert.ok(rate >= 0.8 && rate <= 1.2, `Playback advanced at ${rate.toFixed(2)}x rather than 1x`)
  assert.ok(longestStall <= 2_500, `Playback stalled for ${Math.round(longestStall)} ms`)
  assert.ok(distinctFrames === 2, 'The rendered video did not change between the two captures')
})

Then('the live stress profile remained active', () => {
  const lines = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  const resolution = Number(process.env.E2E_STRESS_RESOLUTION ?? '1080')
  const width = Math.round(resolution * 16 / 9 / 2) * 2
  assert.ok(lines.includes(`Live video size: ${width}x${resolution}`), 'Expected live transcode dimensions were not seen')
  assert.ok(!lines.includes('Live video stream failed; falling back to normal playback'), 'Live stream fell back to the original')
  const firstFrames = [...lines.matchAll(/Live first frame in (\d+) ms/g)].map(match => Number(match[1]))
  assert.ok(firstFrames.length >= 2, 'Both live clips must render a first frame')
  log(`Live first-frame latency (${resolution}p): ${firstFrames.join(', ')} ms`)
})

Then('I collect decoder metrics from the test device', () => {
  try {
    const metrics = adb(process.env.E2E_UDID || undefined, 'shell', 'dumpsys', 'media.metrics')
    mkdirSync('reports/playback-stress', { recursive: true })
    writeFileSync('reports/playback-stress/media-metrics.txt', metrics)
    log(metrics.split('\n').filter(line => /frames-dropped|frames-rendered|frame-rate|dropped-frames/i.test(line)).slice(-20).join('\n'))
  } catch (error) {
    log(`Optional Android decoder metrics unavailable: ${String(error)}`)
  }
})
