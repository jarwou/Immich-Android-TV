import assert from 'node:assert/strict'
import { After, Given, Then } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { startCachedHlsProxy, startPreparedHlsProxy, type CachedHlsProxy } from '../support/cached_hls.js'
import { readRecordedHls } from '../support/recorded_hls.js'
import { deviceServerUrl, immichUrl } from '../support/immich.js'
import { seedSidewaysPortrait } from '../support/sideways_hls_fixture.js'
import type { ImmichWorld } from '../support/world.js'

const proxies = new WeakMap<ImmichWorld, CachedHlsProxy>()

Given('all live segments for the seeded stress clips have been prepared and cached', { timeout: 660_000 },
  async function (this: ImmichWorld) {
    const assets = this.seededAlbums.at(-1)?.assetIds
    assert.ok(assets?.length === 2, 'Expected the two original 4K stress clips')
    const device = new URL(deviceServerUrl())
    assert.equal(device.hostname, 'localhost', 'The cached HLS comparison requires an isolated adb reverse')
    const interval = Number(process.env.E2E_HLS_SEGMENT_INTERVAL_MS ?? '0')
    const recorded = process.env.E2E_RECORDED_HLS
    const proxy = recorded
      ? await startPreparedHlsProxy(immichUrl(), readRecordedHls(recorded, assets), 0, true)
      : await startCachedHlsProxy(immichUrl(), assets, this.requireApiKey(), interval)
    proxies.set(this, proxy)
    // Keep the original device-facing URL and auth; only the transport is intercepted.
    adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${proxy.port}`)
    log(recorded ? 'Replaying separately captured Immich HTTP response timing and exact HLS bytes' :
      `All HLS segments are cached; the original transcode sessions have been closed. Segment interval ${interval} ms`)
  },
)

Then('the player requested cached HLS segments for both stress clips', function (this: ImmichWorld) {
  const proxy = proxies.get(this)
  assert.ok(proxy, 'The completed HLS proxy is not active')
  const counts = [...proxy.segmentHits.values()]
  log(`Cached HLS media requests: ${counts.join(', ')}`)
  assert.ok(counts.length === 2 && counts.every(count => count > 0), 'Both clips must use cached HLS')
})

Given('the Immich server has album {string} with a sideways 1080p HLS stream for portrait orientation {int}',
  { timeout: 420_000 }, async function (this: ImmichWorld, name: string, orientation: number) {
    const { album, hls } = await seedSidewaysPortrait(name, orientation, this.requireApiKey())
    this.seededAlbums.push(album)
    const device = new URL(deviceServerUrl())
    assert.equal(device.hostname, 'localhost', 'The prepared HLS test requires isolated adb reverse')
    const proxy = await startPreparedHlsProxy(immichUrl(), [hls], 1000)
    proxies.set(this, proxy)
    adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${proxy.port}`)
  },
)

Then('the player requested the prepared sideways HLS video', function (this: ImmichWorld) {
  const counts = [...(proxies.get(this)?.segmentHits.values() ?? [])]
  assert.ok(counts.length === 1 && counts[0] > 0, 'The sideways HLS video must actually have been requested')
})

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
