import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import { After, Given, Then } from '@cucumber/cucumber'
import { adb, adbExecutable } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { eventually } from '@giejay/android-e2e-runner/ui'
import { startPreparedHlsProxy, type CachedHlsProxy } from '../support/cached_hls.js'
import { deviceServerUrl, immichUrl } from '../support/immich.js'
import { seedLandscapeRotation, type LandscapeMode } from '../support/landscape_hls_fixture.js'
import { landscapeMarker, landscapeOrientation, type LandscapeOrientation } from '../support/landscape_rotation_probe.js'
import { captureScreenPixels } from '../support/screen_pixels.js'
import type { ImmichWorld } from '../support/world.js'

const proxies = new WeakMap<ImmichWorld, CachedHlsProxy>()
const modes = ['lost', 'retained', 'baked', 'normal', 'server-180', 'server-normal', 'direct-180']

Given('the Immich server has album {string} with landscape rotation case {string}',
  { timeout: 420_000 }, async function (this: ImmichWorld, albumName: string, mode: string) {
    assert.ok(modes.includes(mode), `Unknown landscape test case ${mode}`)
    const { album, hls } = await seedLandscapeRotation(albumName, mode as LandscapeMode, this.requireApiKey())
    this.seededAlbums.push(album)
    if (!hls) return
    const device = new URL(deviceServerUrl())
    assert.equal(device.hostname, 'localhost', 'The test proxy requires isolated adb reverse')
    // Replay actual server bytes or precisely constructed controls, without competing encoding.
    const proxy = await startPreparedHlsProxy(immichUrl(), [hls])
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
})

function captureOrientationEvidence(mode: string, marker: string): void {
  mkdirSync('reports/diagnostics', { recursive: true })
  const udid = process.env.E2E_UDID
  writeFileSync(`reports/diagnostics/landscape-${mode}-${marker}.png`, execFileSync(
    adbExecutable(), [...(udid ? ['-s', udid] : []), 'exec-out', 'screencap', '-p'],
    { maxBuffer: 64 * 1024 * 1024, timeout: 30_000 },
  ))
}

Then('the labelled landscape video {string} renders upright moving frames', { timeout: 105_000 },
  async (mode: string) => {
    assert.ok(modes.includes(mode))
    const observed = new Map<string, LandscapeOrientation>()
    try {
      await eventually('both red and green markers on actual landscape video frames', async () => {
        const screen = captureScreenPixels()
        const orientation = landscapeOrientation(screen)
        const marker = landscapeMarker(screen)
        if (orientation !== 'unknown' && marker !== 'unknown' && !observed.has(marker)) {
          observed.set(marker, orientation)
          log(`LANDSCAPE ROTATION ${mode} rendered marker=${marker} orientation=${orientation}`)
          captureOrientationEvidence(mode, marker)
        }
        // A static poster cannot produce the two different marker states.
        return observed.size === 2
      }, 70_000)
    } finally {
      log(`LANDSCAPE ROTATION ${mode} rendered evidence: ${JSON.stringify([...observed])}`)
    }
    assert.ok([...observed.values()].every(value => value === 'upright'),
      `Landscape ${mode} displayed upside-down video: ${JSON.stringify([...observed])}`)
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
