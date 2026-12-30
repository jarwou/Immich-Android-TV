import assert from 'node:assert/strict'
import { performance } from 'node:perf_hooks'
import { Given, Then, When } from '@cucumber/cucumber'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byTag, byText, dpadSelect, eventually, FOCUSED, moveFocusTo, pressKey, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { immichUrl, seedAlbumWithPhotos } from '../support/immich.js'
import { readFrameStats, readMemoryKb, resetFrameStats, savePerformance, type PerformanceSample } from '../support/performance.js'
import type { ImmichWorld } from '../support/world.js'

const ALBUM = 'Performance Album'
const ROUNDS = 3
const SETTLE_MS = 300
const measurements = new WeakMap<ImmichWorld, PerformanceSample[]>()

Given('the performance test library has {int} photos', { timeout: 300_000 }, async function (this: ImmichWorld, count: number) {
  // Keep test content deterministic in size and wait for server previews before measuring the UI.
  const album = await seedAlbumWithPhotos(ALBUM, count, immichUrl(), this.requireApiKey(), { width: 640, height: 360 })
  this.seededAlbums.push(album)
  const pending = new Set(album.assetIds)
  const headers = { 'x-api-key': this.requireApiKey() }
  const deadline = Date.now() + 120_000
  while (pending.size > 0 && Date.now() < deadline) {
    const batch = [...pending]
    for (let i = 0; i < batch.length; i += 8) {
      await Promise.all(batch.slice(i, i + 8).map(async id => {
        const response = await fetch(immichUrl() + '/api/assets/' + id + '/thumbnail?size=preview', {
          headers, signal: AbortSignal.timeout(10_000),
        })
        await response.arrayBuffer()
        if (response.ok) pending.delete(id)
      }))
    }
    if (pending.size > 0) await new Promise(resolve => setTimeout(resolve, 1000))
  }
  assert.equal(pending.size, 0, 'Not all benchmark thumbnails were ready')
  measurements.set(this, [])
})

async function openSection(section: string, ready: string): Promise<number> {
  const started = performance.now()
  await dpadSelect(byTag('nav_item_' + section))
  await waitForVisible(byTag(ready), 20_000)
  const elapsed = performance.now() - started
  await browser.pause(SETTLE_MS)
  return Math.round(elapsed)
}

async function navigate(): Promise<number[]> {
  const samples: number[] = []
  for (let i = 0; i < 3; i += 1) {
    samples.push(await openSection('SETTINGS', 'settings_hub_screen'))
    samples.push(await openSection('ALBUMS', 'albums_grid'))
  }
  return samples
}

async function measure(world: ImmichWorld, name: string, workload: () => Promise<number[]>): Promise<void> {
  await workload() // Unmeasured warm-up: load code and caches before steady-state measurements.
  for (let round = 1; round <= ROUNDS; round += 1) {
    resetFrameStats()
    const responseMs = await workload()
    await browser.pause(SETTLE_MS)
    const frames = readFrameStats(name, round)
    const pssKb = readMemoryKb(name, round)
    const samples = measurements.get(world)
    assert.ok(samples)
    samples.push({ name, round, responseMs, frames, pssKb })
  }
}

When('I benchmark screen navigation', { timeout: 300_000 }, async function (this: ImmichWorld) {
  // Reduce automation's idle waits so it does not dominate the response measurements.
  await browser.updateSettings({ waitForIdleTimeout: 0, waitForSelectorTimeout: 100 })
  await openSection('ALBUMS', 'albums_grid')
  await measure(this, 'navigation', navigate)
})

async function focusedAsset(): Promise<string> {
  return (await $(FOCUSED).getAttribute('resource-id').catch(() => '')) ?? ''
}

async function moveAndMeasure(key: number): Promise<number> {
  const previous = await focusedAsset()
  assert.ok(previous.includes('asset_tile_'), 'Expected album tile focus, got ' + previous)
  const started = performance.now()
  await pressKey(key)
  await eventually('D-pad focused a different photo', async () => {
    const current = await focusedAsset()
    return current.includes('asset_tile_') && current !== previous
  }, 4000)
  const elapsed = performance.now() - started
  await browser.pause(SETTLE_MS)
  return Math.round(elapsed)
}

async function scroll(): Promise<number[]> {
  const samples: number[] = []
  for (const key of [Key.Down, Key.Up]) {
    for (let i = 0; i < 4; i += 1) samples.push(await moveAndMeasure(key))
  }
  return samples
}

When('I benchmark scrolling the performance album', { timeout: 300_000 }, async function (this: ImmichWorld) {
  await waitForVisible(byText(ALBUM))
  await dpadSelect(byText(ALBUM))
  await waitForVisible(byTag('asset_grid'), 20_000)
  const firstAsset = this.seededAlbums[0].assetIds[0]
  const firstTile = byTag('asset_tile_' + firstAsset)
  await waitForVisible(firstTile, 20_000)
  await moveFocusTo(firstTile)
  await browser.pause(SETTLE_MS)
  await measure(this, 'scroll', scroll)
})

Then('I save the Android UI performance measurements', function (this: ImmichWorld) {
  const samples = measurements.get(this)
  assert.ok(samples)
  savePerformance(samples)
})
