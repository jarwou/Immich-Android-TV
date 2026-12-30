import assert from 'node:assert/strict'
import { After, Given, Then } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { startCachedHlsProxy, type CachedHlsProxy } from '../support/cached_hls.js'
import { deviceServerUrl, immichUrl } from '../support/immich.js'
import type { ImmichWorld } from '../support/world.js'

const proxies = new WeakMap<ImmichWorld, CachedHlsProxy>()

Given('all live segments for the seeded stress clips have been prepared and cached', { timeout: 660_000 },
  async function (this: ImmichWorld) {
    const assets = this.seededAlbums.at(-1)?.assetIds
    assert.ok(assets?.length === 2, 'Expected the two original 4K stress clips')
    const device = new URL(deviceServerUrl())
    assert.equal(device.hostname, 'localhost', 'The cached HLS comparison requires an isolated adb reverse')
    const interval = Number(process.env.E2E_HLS_SEGMENT_INTERVAL_MS ?? '0')
    const proxy = await startCachedHlsProxy(immichUrl(), assets, this.requireApiKey(), interval)
    proxies.set(this, proxy)
    // Keep the original device-facing URL and auth; only the transport is intercepted.
    adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${proxy.port}`)
    log(`All HLS segments are cached; the original transcode sessions have been closed. Segment interval ${interval} ms`)
  },
)

Then('the player requested cached HLS segments for both stress clips', function (this: ImmichWorld) {
  const proxy = proxies.get(this)
  assert.ok(proxy, 'The completed HLS proxy is not active')
  const counts = [...proxy.segmentHits.values()]
  log(`Cached HLS media requests: ${counts.join(', ')}`)
  assert.ok(counts.length === 2 && counts.every(count => count > 0), 'Both clips must use cached HLS')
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
