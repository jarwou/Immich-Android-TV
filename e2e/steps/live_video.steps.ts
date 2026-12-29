import { After, Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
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

async function configureStreaming(world: ImmichWorld, enabled: boolean, resolution: number, liveOnly = false) {
  const key = world.requireApiKey()
  const config = await api<StreamingConfig>(immichUrl(), 'GET', '/system-config', undefined, key)
  originalConfigs.set(world, config)
  await api(immichUrl(), 'PUT', '/system-config', {
    ...config,
    ffmpeg: {
      ...config.ffmpeg,
      ...(liveOnly ? { transcode: 'disabled' } : {}),
      realtime: { enabled, resolutions: [resolution], videoCodecs: ['h264'] },
    },
  }, key)
}

Given(/^the Immich test server has live video (enabled|disabled)$/, async function (this: ImmichWorld, state: string) {
  await configureStreaming(this, state === 'enabled', 480)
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

Then(/^live video playback (fell back|did not fall back) to normal playback$/, (expected: string) => {
  const logs = adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoPlaybackSource:D')
  if (!logs.includes('Preparing live video stream')) {
    throw new Error('The player did not try an HLS stream')
  }
  const fellBack = logs.includes('Live video stream failed; falling back to normal playback')
  if (fellBack !== (expected === 'fell back')) {
    throw new Error(`Expected HLS playback ${expected} to normal playback`)
  }
})
