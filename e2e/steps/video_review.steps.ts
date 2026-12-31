import assert from 'node:assert/strict'
import { Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byTagMatching, dpadSelect, eventually, pressKey, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { log } from '@giejay/android-e2e-runner/log'
import { seedReviewVideoAlbum } from '../support/videos.js'
import type { ImmichWorld } from '../support/world.js'

const control = (id: string) => byTagMatching(`.*:id/${id}`)
const speed = control('slider_ctrl_speed')
const play = control('slider_ctrl_play_pause')
const seek = control('slider_ctrl_seekbar')
const pos = control('slider_video_position')
const duration = control('slider_video_duration')

async function positionMs(): Promise<number> {
  const value = await $(pos).getText()
  const match = /^(\d+):(\d\d)\.(\d)$/.exec(value)
  assert.ok(match, `Expected fractional video time, got "${value}"`)
  return (Number(match[1]) * 60 + Number(match[2])) * 1000 + Number(match[3]) * 100
}

async function expectPosition(expected: number): Promise<void> {
  await eventually(`video position near ${expected} ms`, async () => {
    return Math.abs(await positionMs() - expected) <= 100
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

Then('the seek bar moves forward and backward by half a second while paused', async () => {
  // The focus is on the speed pill. Up opens the seek bar, whose Android key increment is one tick.
  await pressKey(Key.Up)
  await eventually('seek bar has focus', async () => await $(seek).getAttribute('focused') === 'true', 3_000)
  await pressKey(Key.Right)
  await browser.pause(1_000)
  // The first seek snaps the arbitrary paused time onto a half-second grid.
  const start = await positionMs()
  await pressKey(Key.Right)
  await expectPosition(start + 500)
  await pressKey(Key.Left)
  await expectPosition(start)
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

Then('the remote D-pad moves forward and backward by half a second while paused', async () => {
  const start = await settledPausedPosition()
  await pressKey(Key.Back)
  await pressKey(Key.Right)
  await browser.pause(400)
  await pressKey(Key.Center)
  await waitForVisible(pos, 5_000)
  await expectPosition(start + 500)
  await pressKey(Key.Back)
  await pressKey(Key.Left)
  await browser.pause(400)
  await pressKey(Key.Center)
  await waitForVisible(pos, 5_000)
  await expectPosition(start)
})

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
