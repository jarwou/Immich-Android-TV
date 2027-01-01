import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import { Given, Then, When } from '@cucumber/cucumber'
import { adb, adbExecutable } from '@giejay/android-e2e-runner/adb'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byTagMatching, dpadSelect, eventually, holdKey, moveFocusTo, pressKey, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { log } from '@giejay/android-e2e-runner/log'
import { seedFrameStepVideo, seedLongReviewVideo, seedReviewVideoAlbum } from '../support/videos.js'
import { captureScreenPixels } from '../support/screen_pixels.js'
import { traceHeldFrames } from '../support/scrub_frame_trace.js'
import type { ImmichWorld } from '../support/world.js'

const control = (id: string) => byTagMatching(`.*:id/${id}`)
const speed = control('slider_ctrl_speed')
const scrub = control('slider_ctrl_scrub')
const play = control('slider_ctrl_play_pause')
const seek = control('slider_ctrl_seekbar')
const pos = control('slider_video_position')
const duration = control('slider_video_duration')

async function positionMs(): Promise<number> {
  const value = await $(pos).getText()
  const match = /^(\d+):(\d\d)\.(\d{1,3})$/.exec(value)
  assert.ok(match, `Expected fractional video time, got "${value}"`)
  return (Number(match[1]) * 60 + Number(match[2])) * 1000 + Number(match[3].padEnd(3, '0'))
}

async function expectPosition(expected: number, tolerance = 100): Promise<void> {
  await eventually(`video position near ${expected} ms`, async () => {
    return Math.abs(await positionMs() - expected) <= tolerance
  }, 8_000)
}

When('I wait for the live 1080p review clip to start', { timeout: 60_000 }, async () => {
  await eventually('live HLS has decoded 1920x1080 video', async () => {
    const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
    return logs.includes('Live video size: 1920x1080')
  }, 45_000)
})

When('I pause the review video', async () => {
  // Opening the overlay and resuming playback both leave the play/pause pill focused.
  // Use one remote press rather than re-discovering the whole moving accessibility tree.
  await eventually('playing review video has the pause button focused', async () => {
    const button = $(play)
    return await button.getAttribute('focused') === 'true' && await button.getAttribute('content-desc') === 'Pause'
  }, 5_000)
  await pressKey(Key.Center)
  await eventually('review video is paused', async () => {
    const description = await $(play).getAttribute('content-desc')
    return description === 'Play'
  }, 5_000)
})

When('I resume the review video', async () => {
  await dpadSelect(play)
  await eventually('review video is playing', async () => {
    return await $(play).getAttribute('content-desc') === 'Pause'
  }, 5_000)
})

When('I cycle the playback speed to {string}', async (expected: string) => {
  await dpadSelect(speed)
  await eventually(`speed button displays ${expected}`, async () => {
    return (await $(speed).getAttribute('content-desc'))?.includes(expected) === true
  }, 5_000)
})

Then('the seek bar moves forward and backward one frame at {int} fps while paused', { timeout: 60_000 },
  async (fps: number) => {
    await moveFocusTo(seek)
    await pressKey(Key.Right)
    const start = await settledPausedPosition()
    for (let i = 1; i <= 3; i++) {
      await pressKey(Key.Right)
      await expectPosition(start + i * 1000 / fps, 2)
    }
    for (let i = 2; i >= 0; i--) {
      await pressKey(Key.Left)
      await expectPosition(start + i * 1000 / fps, 2)
    }
  },
)

async function expectVideoColour(expected: 'blue' | 'orange'): Promise<void> {
  await eventually(`the paused video renders the ${expected} colour state`, async () => {
    const screen = captureScreenPixels()
    const top = screen.at(0.45, 0.35)
    const bottom = screen.at(0.45, 0.65)
    return expected === 'blue'
      ? top.b - top.r > 80 && bottom.r - bottom.b > 80
      : top.r - top.b > 80 && bottom.b - bottom.r > 80
  }, 12_000)
}

Then('fine scrubbing crosses a colour transition accurately in both directions', { timeout: 120_000 }, async () => {
  await moveFocusTo(seek)
  // The 60 fps fixture switches from blue to orange at 3s. Batch the remote taps
  // needed to reach the boundary, then confirm the actual decoded image on either side.
  const target = 2_850
  const step = 1000 / 60
  let current = await settledPausedPosition()
  for (let attempt = 0; attempt < 8 && Math.abs(target - current) > step; attempt++) {
    const count = Math.min(100, Math.round(Math.abs(target - current) / step))
    const key = target > current ? 'KEYCODE_DPAD_RIGHT' : 'KEYCODE_DPAD_LEFT'
    adb(process.env.E2E_UDID || undefined, 'shell', 'input', 'keyevent', ...Array(count).fill(key))
    current = await settledPausedPosition()
  }
  await expectPosition(target, 25)
  await expectVideoColour('blue')
  for (let i = 0; i < 18; i++) await pressKey(Key.Right)
  await expectPosition(current + 18 * step, 3)
  await expectVideoColour('orange')
  for (let i = 0; i < 18; i++) await pressKey(Key.Left)
  await expectPosition(current, 3)
  await expectVideoColour('blue')
})

Then('holding the seek bar arrows moves the video and leaves it paused', { timeout: 45_000 }, async () => {
  await moveFocusTo(seek)
  const start = await settledPausedPosition()
  await holdKey(Key.Right)
  const forward = await settledPausedPosition()
  assert.ok(forward > start, `Forward hold did not move: ${start} -> ${forward}ms`)
  await holdKey(Key.Left)
  const backward = await settledPausedPosition()
  assert.ok(backward < forward, `Reverse hold did not move: ${forward} -> ${backward}ms`)
  assert.equal(await $(play).getAttribute('content-desc'), 'Play')
  assert.equal(await $(seek).getAttribute('focused'), 'true')
})

// A play/pause icon changes immediately, while the displayed clock updates on its own poll.
// Measure a settled pause rather than a stale timestamp from just before the pause.
async function settledPausedPosition(): Promise<number> {
  let latest: number | undefined
  let stableSince = Date.now()
  await eventually('paused review position has settled', async () => {
    const value = await positionMs()
    if (value !== latest || await $(play).getAttribute('content-desc') !== 'Play') {
      latest = value
      stableSince = Date.now()
      return false
    }
    return Date.now() - stableSince >= 750
  }, 8_000)
  assert.ok(latest !== undefined, 'Paused position was not sampled')
  return latest
}

Then('the remote D-pad moves forward and backward by {int} milliseconds while paused', { timeout: 45_000 },
  async (step: number) => {
    const start = await settledPausedPosition()
    const tolerance = step === 100 ? 0 : 100
    await pressKey(Key.Back)
    await pressKey(Key.Right)
    await browser.pause(400)
    await pressKey(Key.Center)
    await waitForVisible(pos, 5_000)
    await expectPosition(start + step, tolerance)
    await pressKey(Key.Back)
    await pressKey(Key.Left)
    await browser.pause(400)
    await pressKey(Key.Center)
    await waitForVisible(pos, 5_000)
    await expectPosition(start, tolerance)
  },
)

Then('video playback advances at about {float} times normal speed', async (multiplier: number) => {
  const start = await positionMs()
  const time = Date.now()
  await browser.pause(multiplier === 1 ? 3_500 : 2_500)
  const end = await positionMs()
  const seconds = (Date.now() - time) / 1000
  const actualRate = (end - start) / 1000 / seconds
  log(`measured review playback at ${actualRate.toFixed(2)}x (expected ${multiplier}x)`)
  // Polling is quantised to 500 ms; tolerate that plus UI/decoder scheduling jitter.
  assert.ok(actualRate > 0.04 && Math.abs(actualRate - multiplier) <= 0.17,
    `Expected ${multiplier}x, measured ${actualRate.toFixed(2)}x`)
})

Given('the Immich test server has an album {string} with two distinct review videos', { timeout: 180_000 },
  async function (this: ImmichWorld, albumName: string) {
    this.seededAlbums.push(await seedReviewVideoAlbum(albumName, this.requireApiKey()))
  },
)

Then('the centre button toggles playback while the seek bar stays focused', async () => {
  for (const expected of ['Pause', 'Play']) {
    assert.equal(await $(seek).getAttribute('focused'), 'true')
    await pressKey(Key.Center)
    await eventually('centre toggles playback on the seek bar', async () =>
      await $(play).getAttribute('content-desc') === expected &&
      await $(seek).getAttribute('focused') === 'true', 8_000)
  }
})

When('I move to the {string} review clip keeping {string} speed', async (direction: string, expected: string) => {
  assert.ok(['next', 'previous'].includes(direction))
  await eventually('current clip duration is known', async () =>
    ['0:20.0', '0:24.0'].includes(await $(duration).getText()), 10_000)
  const previousDuration = await $(duration).getText()
  await dpadSelect(control(direction === 'next' ? 'slider_ctrl_next' : 'slider_ctrl_prev'))
  await eventually('a distinct clip is playing at the retained speed', async () => {
    const actualDuration = await $(duration).getText()
    return ['0:20.0', '0:24.0'].includes(actualDuration) &&
      actualDuration !== previousDuration &&
      await $(play).getAttribute('content-desc') === 'Pause' &&
      (await $(speed).getAttribute('content-desc'))?.includes(expected) === true
  }, 15_000)
})

Given('the Immich test server has an album {string} with a {int} fps frame-number video', { timeout: 180_000 },
  async function (this: ImmichWorld, albumName: string, fps: number) {
    this.seededAlbums.push(await seedFrameStepVideo(albumName, fps, this.requireApiKey()))
  },
)

function renderedFrame(): number | undefined {
  const screen = captureScreenPixels()
  const band = (i: number) => screen.at((i + 0.5) / 8, 0.43).r
  if (band(0) < 200 || band(7) > 50) return undefined
  let frame = 0
  for (let i = 1; i < 7; i++) {
    const sample = band(i)
    if (sample > 200) frame |= 1 << (i - 1)
    else if (sample > 50) return undefined
  }
  return frame
}

Then('each forward and backward timeline tap renders the neighbouring numbered frame', { timeout: 120_000 },
  async () => {
    await moveFocusTo(seek)
    await pressKey(Key.Right)
    await settledPausedPosition()
    let frame: number | undefined
    await eventually('the numbered video frame is visible', async () => {
      frame = renderedFrame()
      return frame !== undefined
    }, 10_000)
    assert.notEqual(frame, undefined)
    const initial = frame!
    // Keep the clip paused; require a distinct, adjacent decoded frame for every tap.
    for (const direction of [1, -1]) {
      for (let i = 0; i < 4; i++) {
        const next = (frame! + direction + 64) % 64
        await pressKey(direction === 1 ? Key.Right : Key.Left)
        await eventually(`rendered adjacent frame ${next}`, async () => renderedFrame() === next, 8_000)
        frame = next
      }
    }
    assert.equal(frame, initial)
    assert.equal(await $(seek).getAttribute('focused'), 'true')
    assert.equal(await $(play).getAttribute('content-desc'), 'Play')
  },
)

Then('double-pressing the hidden remote arrows moves to the previous and next clip', { timeout: 60_000 },
  async () => {
    await eventually('the two review clips have distinct durations', async () =>
      ['0:20.0', '0:24.0'].includes(await $(duration).getText()), 10_000)
    const initial = await $(duration).getText()
    for (const [key, expected] of [
      ['KEYCODE_DPAD_LEFT', initial === '0:20.0' ? '0:24.0' : '0:20.0'],
      ['KEYCODE_DPAD_RIGHT', initial],
    ]) {
      await pressKey(Key.Back)
      adb(process.env.E2E_UDID || undefined, 'shell', 'input', 'keyevent', key, key)
      await browser.pause(400)
      await pressKey(Key.Center)
      await eventually(`double-press navigates to clip of duration ${expected}`, async () =>
        await $(duration).getText() === expected, 10_000)
    }
  },
)


Then('holding each timeline arrow at half speed renders several moving previews before release',
  { timeout: 90_000 }, async () => {
    await moveFocusTo(seek)
    const heldMs = 2_400
    const expectedDelta = (heldMs - 400) * 0.5
    for (const direction of [1, -1]) {
      const before = await settledPausedPosition()
      const frames = await traceHeldFrames(direction > 0 ? 'KEYCODE_DPAD_RIGHT' : 'KEYCODE_DPAD_LEFT', heldMs)
      const after = await settledPausedPosition()
      const distance = direction * (after - before)
      log(`hold ${direction > 0 ? 'forward' : 'reverse'}: ${frames.length} distinct rendered frames, ${distance}ms travelled`)
      assert.ok(new Set(frames.map(frame => frame.ptsUs)).size >= 5,
        `Only ${frames.length} distinct frames released to the surface during the hold`)
      for (let i = 1; i < frames.length; i++) {
        const delta = (frames[i].ptsUs - frames[i - 1].ptsUs) * direction
        assert.ok(delta > 0, `Unexpected preview direction ${frames[i - 1].ptsUs} -> ${frames[i].ptsUs}`)
      }
      assert.ok(frames.at(-1)!.releaseUs - frames[0].releaseUs >= 500_000,
        'Preview frames must continue rendering during the hold, not arrive in one burst')
      assert.ok(Math.abs(distance - expectedDelta) <= 300,
        `Configured 0.5x hold should move ${expectedDelta}ms; moved ${distance}ms`)
      assert.equal(await $(play).getAttribute('content-desc'), 'Play')
    }
  },
)

Then('single-pressing the hidden remote arrows moves to the next and previous clip', { timeout: 60_000 },
  async () => {
    await eventually('the two review clips have distinct durations', async () =>
      ['0:20.0', '0:24.0'].includes(await $(duration).getText()), 10_000)
    const initial = await $(duration).getText()
    for (const [key, expected] of [
      ['KEYCODE_DPAD_RIGHT', initial === '0:20.0' ? '0:24.0' : '0:20.0'],
      ['KEYCODE_DPAD_LEFT', initial],
    ]) {
      await pressKey(Key.Back)
      adb(process.env.E2E_UDID || undefined, 'shell', 'input', 'keyevent', key)
      await browser.pause(400)
      await pressKey(Key.Center)
      await eventually(`a single arrow navigates to clip of duration ${expected}`, async () =>
        await $(duration).getText() === expected, 10_000)
    }
  },
)

Given('the Immich test server has an album {string} with a thirty-minute review video', { timeout: 150_000 },
  async function (this: ImmichWorld, albumName: string) {
    this.seededAlbums.push(await seedLongReviewVideo(albumName, this.requireApiKey()))
  },
)

When('I set timeline scrubbing to {string}', { timeout: 45_000 }, async (mode: string) => {
  const expected = `Scrub: ${mode}`
  const previous = await $(scrub).getAttribute('content-desc')
  if (previous !== expected) await dpadSelect(scrub)
  await eventually(`timeline shows ${expected}`, async () =>
    await $(scrub).getAttribute('content-desc') === expected, 5_000)
  const udid = process.env.E2E_UDID
  mkdirSync('reports/diagnostics', { recursive: true })
  writeFileSync(`reports/diagnostics/timeline-scrub-${mode.toLowerCase()}.png`, execFileSync(
    adbExecutable(), [...(udid ? ['-s', udid] : []), 'exec-out', 'screencap', '-p'],
    { maxBuffer: 64 * 1024 * 1024, timeout: 30_000 },
  ))
})

Then('timeline scrubbing remains {string}', async (mode: string) => {
  assert.ok(['On', 'Off'].includes(mode))
  await eventually(`timeline retains Scrub: ${mode} after clip navigation`, async () =>
    await $(scrub).getAttribute('content-desc') === `Scrub: ${mode}`, 5_000)
})

Then('ten coarse timeline taps move fifteen minutes while paused', { timeout: 120_000 }, async () => {
  await moveFocusTo(seek)
  await eventually('thirty-minute video duration is known', async () =>
    await $(duration).getText() === '30:00.0', 10_000)
  const start = await settledPausedPosition()
  const startedAt = Date.now()
  for (let tap = 1; tap <= 10; tap++) {
    await pressKey(Key.Right)
    await expectPosition(start + tap * 90_000, 100)
  }
  const end = await settledPausedPosition()
  assert.ok(Math.abs(end - start - 900_000) <= 100, `Coarse seek moved ${end - start}ms`)
  assert.ok(Date.now() - startedAt < 60_000, 'Coarse navigation took over a minute')
  await holdKey(Key.Left)
  const back = await settledPausedPosition()
  assert.ok(end - back >= 90_000, `Coarse reverse hold moved only ${end - back}ms`)
  assert.equal(await $(play).getAttribute('content-desc'), 'Play')
  assert.equal(await $(seek).getAttribute('focused'), 'true')
})
