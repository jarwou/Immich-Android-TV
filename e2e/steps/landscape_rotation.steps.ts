import assert from 'node:assert/strict'
import { mkdirSync } from 'node:fs'
import { After, Given, Then } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { eventually } from '@giejay/android-e2e-runner/ui'
import { startPreparedHlsProxy, type CachedHlsProxy } from '../support/cached_hls.js'
import { deviceServerUrl, immichUrl } from '../support/immich.js'
import { seedLandscapeRotation, type LandscapeMode } from '../support/landscape_hls_fixture.js'
import { landscapeMarker, landscapeOrientation, type LandscapeOrientation } from '../support/landscape_rotation_probe.js'
import { captureScreenPixels, type CapturedScreenPixels } from '../support/screen_pixels.js'
import type { ImmichWorld } from '../support/world.js'

const proxies = new WeakMap<ImmichWorld, CachedHlsProxy>()
const modes = ['lost', 'retained', 'baked', 'normal', 'server-180', 'server-normal', 'direct-180', 'direct-normal', 'direct-1080', 'startup-delayed']

Given('the Immich server has album {string} with landscape rotation case {string}',
  { timeout: 420_000 }, async function (this: ImmichWorld, albumName: string, mode: string) {
    assert.ok(modes.includes(mode), `Unknown landscape test case ${mode}`)
    const { album, hls } = await seedLandscapeRotation(albumName, mode as LandscapeMode, this.requireApiKey())
    this.seededAlbums.push(album)
    if (!hls) return
    const device = new URL(deviceServerUrl())
    assert.equal(device.hostname, 'localhost', 'The test proxy requires isolated adb reverse')
    // Replay actual server bytes or precisely constructed controls, without competing encoding.
    const proxy = await startPreparedHlsProxy(immichUrl(), [hls], 0, mode === 'startup-delayed')
    proxies.set(this, proxy)
    adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${proxy.port}`)
  },
)

Then('the landscape player actually requested the HLS media', function (this: ImmichWorld) {
  const hits = [...(proxies.get(this)?.segmentHits.values() ?? [])]
  assert.ok(hits.length === 1 && hits[0] > 0, 'Expected the inspected HLS bytes to be played')
})

Then('the landscape video preferred direct playback', () => {
  const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  assert.ok(!logs.includes('Preparing live video stream'), 'Direct-play control must not use live HLS')
  assert.ok(logs.includes('Preparing direct video'), 'Expected an actual direct video prepare')
})

Then('the direct landscape player has rendered a visible decoded frame', { timeout: 45_000 }, async () => {
  await eventually('the direct player rendered a frame instead of a poster', async () => {
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D', 'VideoPlaybackSource:D')
    return logs.includes('Selected visible decoded frame in') && logs.includes('Direct video size:')
  }, 35_000)
})

Then('the upright preview is visible before the first delayed live frame', { timeout: 15_000 },
  async function (this: ImmichWorld) {
    await eventually('upright preview displayed while no media segments have been served', async () => {
      const screen = captureScreenPixels()
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D', 'VideoPlaybackSource:D')
      const hits = [...(proxies.get(this)?.segmentHits.values() ?? [])]
      const poster = landscapeOrientation(screen) === 'upright' && landscapeMarker(screen) === 'red'
      if (poster && hits.length === 1 && hits[0] === 0 && !logs.includes('Live first frame in')) {
        captureOrientationEvidence(screen, 'startup-delayed', 'poster-before-video')
        log('STARTUP POSTER displayed before any HLS media segment or decoded frame')
        log(logs.split('\n').filter(line => line.includes('Selected visible poster in')).join('\n'))
        return true
      }
      return false
    }, 8_000)
  },
)

function captureOrientationEvidence(screen: CapturedScreenPixels, mode: string, marker: string): void {
  mkdirSync('reports/diagnostics', { recursive: true })
  screen.savePng(`reports/diagnostics/landscape-${mode}-${marker}.png`)
}

Then('the labelled landscape video {string} renders upright moving frames', { timeout: 105_000 },
  async (mode: string) => {
    assert.ok(modes.includes(mode))
    await eventually('a decoded video frame has replaced the preview', async () => {
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D')
      return logs.includes('Selected visible decoded frame in')
    }, 8_000)
    if (mode.startsWith('direct-')) {
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
      const expectedSize = mode === 'direct-1080' ? '1920x1080' : '3840x2160'
      assert.ok(logs.includes(`Direct video size: ${expectedSize}`), `Expected direct ${expectedSize} decode`)
      assert.ok(!logs.includes('Preparing live video stream'), 'Original control cannot fall back from live HLS')
    }
    const observed = new Map<string, LandscapeOrientation>()
    const started = Date.now()
    let screenshotCount = 0
    try {
      await eventually('both red and green markers on actual landscape video frames', async () => {
        const screen = captureScreenPixels()
        const orientation = landscapeOrientation(screen)
        const marker = landscapeMarker(screen)
        screenshotCount++
        if (mode.startsWith('direct-')) {
          log(`LANDSCAPE ROTATION ${mode} sample #${screenshotCount} at +${Date.now() - started}ms: ${marker}, ${orientation}`)
        }
        if (orientation !== 'unknown' && marker !== 'unknown' && !observed.has(marker)) {
          observed.set(marker, orientation)
          log(`LANDSCAPE ROTATION ${mode} rendered marker=${marker} orientation=${orientation}`)
          captureOrientationEvidence(screen, mode, marker)
        }
        // A static poster cannot produce the two different marker states.
        return observed.size === 2
      }, 70_000)
    } finally {
      log(`LANDSCAPE ROTATION ${mode} rendered evidence: ${JSON.stringify([...observed])}; ${screenshotCount} samples`)
      const startup = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D', 'VideoPlaybackSource:D', 'LandscapeRotation:D')
      log(startup.split('\n').filter(line => /Selected visible|frame comparison|first frame in|Direct state|Direct video size/.test(line)).join('\n'))
    }
    assert.ok([...observed.values()].every(value => value === 'upright'),
      `Landscape ${mode} displayed upside-down video: ${JSON.stringify([...observed])}`)
    const diagnostics = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'LandscapeRotation:D', 'VideoStartup:D')
    if (mode === 'lost') {
      assert.ok(diagnostics.includes('halfTurn=true'), 'Lost matrix requires guarded decoded-pixel evidence')
    }
    if (mode === 'startup-delayed') {
      const poster = /Selected visible poster in (\d+) ms/.exec(diagnostics)
      const decoded = /Selected visible decoded frame in (\d+) ms/.exec(diagnostics)
      assert.ok(poster && decoded, 'Expected independent selection-to-poster and selection-to-video timing')
      const posterMs = Number(poster[1])
      const frameMs = Number(decoded[1])
      log(`STARTUP TIMING selection-to-poster=${posterMs}ms selection-to-decoded-frame=${frameMs}ms`)
      assert.ok(posterMs <= 2_000, `Cold poster took ${posterMs}ms; expected at most 2000ms`)
      assert.ok(frameMs >= 10_000 && frameMs > posterMs, 'Delayed HLS must not count the poster as a decoded frame')
    }
  },
)

After(async function (this: ImmichWorld) {
  const proxy = proxies.get(this)
  if (!proxy) return
  try {
    const device = new URL(deviceServerUrl())
    adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${new URL(immichUrl()).port}`)
  } finally {
    proxies.delete(this)
    await proxy.close()
  }
})
