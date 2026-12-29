import { After, Given, Then, When } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { api, immichUrl } from '../support/immich.js'
import type { ImmichWorld } from '../support/world.js'

type StreamingConfig = Record<string, unknown> & {
  ffmpeg: Record<string, unknown> & {
    realtime: { enabled: boolean; resolutions: number[]; videoCodecs: string[] }
  }
}

// These changes are made only to the isolated e2e server and restored after each scenario.
const originalConfigs = new WeakMap<ImmichWorld, StreamingConfig>()

Given(/^the Immich test server has live video (enabled|disabled)$/, async function (this: ImmichWorld, state: string) {
  const key = this.requireApiKey()
  const config = await api<StreamingConfig>(immichUrl(), 'GET', '/system-config', undefined, key)
  originalConfigs.set(this, config)
  await api(immichUrl(), 'PUT', '/system-config', {
    ...config,
    ffmpeg: {
      ...config.ffmpeg,
      realtime: { enabled: state === 'enabled', resolutions: [480], videoCodecs: ['h264'] },
    },
  }, key)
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
