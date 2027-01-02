import assert from 'node:assert/strict'
import { mkdirSync, writeFileSync } from 'node:fs'
import { After, Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { log } from '@giejay/android-e2e-runner/log'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byTagMatching, dpadSelect, eventually, pressKey } from '@giejay/android-e2e-runner/ui'
import { startPreparedHlsProxy, type CachedHlsProxy, type CachedAsset } from '../support/cached_hls.js'
import { deviceServerUrl, immichUrl } from '../support/immich.js'
import { seedLandscapeRotation, seedLandscapeSwitchAlbum, type LandscapeMode } from '../support/landscape_hls_fixture.js'
import { hasBlueLandscapeTop, hasCyanLandscapeTop, landscapeMarker, landscapeOrientation, type LandscapeOrientation } from '../support/landscape_rotation_probe.js'
import { captureScreenPixels, type CapturedScreenPixels } from '../support/screen_pixels.js'
import { identifyColdLandscapeSwitch, type LandscapeClip } from '../support/landscape_switch_order.js'
import type { ImmichWorld } from '../support/world.js'

const proxies = new WeakMap<ImmichWorld, CachedHlsProxy>()
const seededSwitchClips = new WeakMap<ImmichWorld, LandscapeClip[]>()
const switchStreams = new WeakMap<ImmichWorld, [string, string]>()
const switchDestinationCyan = new WeakMap<ImmichWorld, boolean>()
const modes = ['lost', 'retained', 'baked', 'normal', 'server-180', 'server-normal', 'direct-180', 'direct-normal', 'direct-1080', 'quality-native-30', 'startup-delayed', 'startup-switch-delayed']

Given('the Immich server has album {string} with landscape rotation case {string}',
  { timeout: 420_000 }, async function (this: ImmichWorld, albumName: string, mode: string) {
    assert.ok(modes.includes(mode) && mode !== 'startup-switch-delayed', `Unknown landscape test case ${mode}`)
    const { album, hls } = await seedLandscapeRotation(albumName, mode as LandscapeMode, this.requireApiKey())
    this.seededAlbums.push(album)
    if (!hls) return
    await installProxy(this, [hls], mode === 'startup-delayed')
  },
)

async function installProxy(world: ImmichWorld, streams: CachedAsset[], recordedTiming: boolean, nativeFailure?: 'error' | 'stall') {
  const device = new URL(deviceServerUrl())
  assert.equal(device.hostname, 'localhost', 'The test proxy requires isolated adb reverse')
  const proxy = await startPreparedHlsProxy(immichUrl(), streams, 0, recordedTiming, nativeFailure)
  proxies.set(world, proxy)
  adb(process.env.E2E_UDID || undefined, 'reverse', `tcp:${device.port}`, `tcp:${proxy.port}`)
}

Given('the Immich server has album {string} with a cold next landscape clip',
  { timeout: 600_000 }, async function (this: ImmichWorld, albumName: string) {
    const { album, clips } = await seedLandscapeSwitchAlbum(albumName, this.requireApiKey())
    this.seededAlbums.push(album)
    seededSwitchClips.set(this, clips.map(clip => ({ path: clip.hls.basePath, cyan: clip.cyan })))
    await installProxy(this, clips.map(clip => clip.hls), true)
  },
)

Given('the Immich server has album {string} with native original {string} rejection',
  { timeout: 420_000 }, async function (this: ImmichWorld, albumName: string, failure: string) {
    assert.ok(failure === 'error' || failure === 'stall')
    const { album, hls } = await seedLandscapeRotation(albumName, 'normal', this.requireApiKey())
    assert.ok(hls)
    this.seededAlbums.push(album)
    await installProxy(this, [hls], false, failure)
  },
)

When('I select video quality {string}', { timeout: 40_000 }, async (label: string) => {
  // The feature uses the same controls-opening step and timeout as the verified scrubbing suite.
  const output = 'reports/diagnostics'
  mkdirSync(output, { recursive: true })
  const mode = label.startsWith('Auto') ? 'auto' : 'original'
  captureScreenPixels().savePng(`${output}/quality-toolbar-${mode}.png`)
  writeFileSync(`${output}/quality-toolbar-${mode}.xml`, await browser.getPageSource())
  await dpadSelect(byTagMatching('.*:id/slider_ctrl_quality'))
  captureScreenPixels().savePng(`${output}/quality-dialog-${mode}.png`)
  // The initial mode is migrated Live. ListView owns selection rather than its radio
  // rows owning individual focus; drive the actual remote from the checked Live row.
  const live = $('android=new UiSelector().text("Live transcode")')
  await eventually('legacy Live choice is checked', async () => await live.getAttribute('checked') === 'true', 5_000)
  assert.ok(label === 'Original' || label.startsWith('Auto'), 'Expected a native quality choice')
  adb(process.env.E2E_UDID || undefined, 'logcat', '-c')
  await pressKey(Key.Up)
  if (label.startsWith('Auto')) await pressKey(Key.Up)
  captureScreenPixels().savePng(`${output}/quality-focused-${mode}.png`)
  writeFileSync(`${output}/quality-focused-${mode}.xml`, await browser.getPageSource())
  await pressKey(Key.Center)
  const quality = $(byTagMatching('.*:id/slider_ctrl_quality'))
  const play = $(byTagMatching('.*:id/slider_ctrl_play_pause'))
  await eventually('chosen quality is shown and playback remains paused', async () => {
    const description = await quality.getAttribute('content-desc')
    return description?.includes(mode === 'auto' ? 'Auto' : 'Original') === true &&
      await play.getAttribute('content-desc') === 'Play'
  }, 8_000)
})

When('I start, pause and resume the stalled native video', { timeout: 35_000 }, async () => {
  const playSelector = byTagMatching('.*:id/slider_ctrl_play_pause')
  const play = $(playSelector)
  const logs = () => adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  await dpadSelect(playSelector)
  await eventually('the buffering native player offers Pause before a frame', async () => {
    return await play.getAttribute('focused') === 'true' && await play.getAttribute('content-desc') === 'Pause'
  }, 5_000)
  assert.ok(!logs().includes('Auto native fallback:'), 'Must still be waiting for native video')
  assert.ok(!logs().includes('Direct first frame in'), 'The native fixture must still be stalled')
  await pressKey(Key.Center)
  await eventually('native buffering can be paused from the focused transport button', async () => {
    return await play.getAttribute('content-desc') === 'Play'
  }, 5_000)
  // Deliberately wait longer than the five-second native first-frame watchdog.
  await browser.pause(6_000)
  assert.ok(!logs().includes('Auto native fallback:'), 'Intentional pause must cancel the native watchdog')
  assert.equal(await play.getAttribute('content-desc'), 'Play')
  captureScreenPixels().savePng('reports/diagnostics/quality-stalled-paused.png')
  log('Native first-frame watchdog remained cancelled throughout intentional pause')
  await pressKey(Key.Center)
  await eventually('resumed native playback offers Pause while waiting for its first frame', async () => {
    return await play.getAttribute('content-desc') === 'Pause'
  }, 5_000)
})

Then('the native attempt falls back to rendered 1080p HLS after {string}', { timeout: 35_000 },
  async function (this: ImmichWorld, reason: string) {
    const proxy = proxies.get(this)
    assert.ok(proxy)
    await eventually('original request, explicit Auto fallback and genuine live decoded frame', async () => {
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D', 'VideoStartup:D')
      return proxy.originalRequests.size === 1 && logs.includes('Source route=ORIGINAL selection=AUTO') &&
        logs.includes(`Auto native fallback: ${reason}`) && logs.includes('Source route=LIVE selection=AUTO') &&
        logs.includes('Live video size: 1920x1080') && logs.includes('Live first frame in') &&
        logs.includes('Selected visible decoded frame in')
    }, 30_000)
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
    assert.equal((logs.match(/Source route=ORIGINAL selection=AUTO/g) ?? []).length, 1, 'No repeated native attempt')
    log(logs)
  },
)

Then('the selected original decodes at {int} by {int}', { timeout: 45_000 },
  async function (this: ImmichWorld, width: number, height: number) {
    const proxy = proxies.get(this)
    assert.ok(proxy)
    await eventually('actual original URI and decoded video size', async () => {
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D', 'VideoStartup:D')
      return proxy.originalRequests.size === 1 && logs.includes('Source route=ORIGINAL selection=ORIGINAL') &&
        logs.includes(`Direct video size: ${width}x${height}`) &&
        logs.includes('Direct first frame in') && logs.includes('Selected visible decoded frame in')
    }, 40_000)
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
    assert.ok(!logs.includes('Preparing live video stream'), 'Original must not request live transcoding')
    log(logs)
  },
)

When('I select the cold next landscape clip', { timeout: 20_000 }, async function (this: ImmichWorld) {
  const clips = seededSwitchClips.get(this)
  const proxy = proxies.get(this)
  assert.ok(clips && proxy, 'Expected the two-clip test proxy')
  log(`COLD SWITCH: seeded=${JSON.stringify(clips)}, segment hits=${JSON.stringify([...proxy.segmentHits])}, requests=${JSON.stringify([...proxy.requestedAssets])}`)
  const [first, destination] = identifyColdLandscapeSwitch(clips, proxy.segmentHits, proxy.requestedAssets)
  const streams: [string, string] = [first.path, destination.path]
  const destinationCyan = destination.cyan
  switchStreams.set(this, streams)
  switchDestinationCyan.set(this, destinationCyan)
  log(`COLD SWITCH: actual first=${first.path}, cold destination=${destination.path}`)
  await eventually('first clip has replaced its preview with decoded video', async () => {
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D')
    if (!logs.includes('Selected visible decoded frame in')) return false
    const first = captureScreenPixels()
    return landscapeOrientation(first) === 'upright' && (destinationCyan ? hasBlueLandscapeTop(first) : hasCyanLandscapeTop(first))
  }, 8_000)
  assert.equal(proxy.segmentHits.get(streams[1]), 0, 'The destination must not have media cached')
  assert.ok(!proxy.requestedAssets.has(streams[1]), 'The destination must not have started its HLS clock')
  const preload = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'SlideshowPreload:D')
  assert.ok(!preload.includes('Preloading adjacent clip index=1'), 'Cold selection must not be a preloaded transition')
  // Start a fresh diagnostic window immediately before navigating with the actual remote key.
  adb(process.env.E2E_UDID || undefined, 'logcat', '-c')
  await pressKey(Key.Right)
})

Then('the distinct destination preview is visible before its first delayed segment', { timeout: 15_000 },
  async function (this: ImmichWorld) {
    const streams = switchStreams.get(this)
    const proxy = proxies.get(this)
    assert.ok(streams && proxy)
    const destinationCyan = switchDestinationCyan.get(this)
    assert.notEqual(destinationCyan, undefined, 'Expected destination colour')
    await eventually('new clip preview displayed during its cold HLS wait', async () => {
      const screen = captureScreenPixels()
      const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D', 'VideoPlaybackSource:D')
      if ((destinationCyan ? hasCyanLandscapeTop(screen) : hasBlueLandscapeTop(screen)) && landscapeOrientation(screen) === 'upright' &&
          landscapeMarker(screen) === 'red' && proxy.segmentHits.get(streams[1]) === 0 &&
          !logs.includes('Live first frame in') && !logs.includes('Selected visible decoded frame in')) {
        captureOrientationEvidence(screen, 'startup-switch-delayed', 'poster-before-video')
        log('COLD SWITCH: destination preview displayed before receiving its HLS media')
        return true
      }
      return false
    }, 8_000)
  },
)

Then('both landscape clips requested their own HLS media', function (this: ImmichWorld) {
  const streams = switchStreams.get(this)
  const proxy = proxies.get(this)
  assert.ok(streams && proxy)
  assert.ok(streams.every(path => (proxy.segmentHits.get(path) ?? 0) > 0))
})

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
  async function (this: ImmichWorld, mode: string) {
    assert.ok(modes.includes(mode))
    const destinationCyan = switchDestinationCyan.get(this)
    if (mode === 'startup-switch-delayed') assert.notEqual(destinationCyan, undefined, 'Expected destination colour')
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
        if (mode === 'startup-switch-delayed' && !(destinationCyan ? hasCyanLandscapeTop(screen) : hasBlueLandscapeTop(screen))) return false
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
      log(startup.split('\n').filter(line => /Selected visible|frame comparison|LandscapeRotation|first frame in|Direct state|Direct video size/.test(line)).join('\n'))
    }
    assert.ok([...observed.values()].every(value => value === 'upright'),
      `Landscape ${mode} displayed upside-down video: ${JSON.stringify([...observed])}`)
    const diagnostics = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'LandscapeRotation:D', 'VideoStartup:D')
    if (mode === 'lost') {
      assert.ok(diagnostics.includes('halfTurn=true'), 'Lost matrix requires guarded decoded-pixel evidence')
    }
    if (mode === 'startup-delayed' || mode === 'startup-switch-delayed') {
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
    seededSwitchClips.delete(this)
    switchStreams.delete(this)
    switchDestinationCyan.delete(this)
    await proxy.close()
  }
})
