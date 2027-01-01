import assert from 'node:assert/strict'
import { Then } from '@cucumber/cucumber'
import { adb } from '@giejay/android-e2e-runner/adb'
import { eventually } from '@giejay/android-e2e-runner/ui'
import { log } from '@giejay/android-e2e-runner/log'

const logs = () => adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'SlideshowPreload:D')

Then('the next live slideshow clip is preloaded before selection', { timeout: 120_000 }, async () => {
  await eventually('the adjacent clip is prepared in background', async () =>
    logs().includes('Preloading adjacent clip index=1'), 100_000)
})

Then('the slideshow reuses that prepared clip', { timeout: 120_000 }, async () => {
  await eventually('the slideshow uses the existing preloaded player', async () =>
    logs().includes('Using prepared clip index=1'), 100_000)
  const evidence = logs()
  assert.ok(evidence.indexOf('Preloading adjacent clip index=1') < evidence.indexOf('Using prepared clip index=1'))
  assert.ok(!evidence.includes('Offscreen video failed'), 'A background decoder failed')
  const reused = /Using prepared clip index=1, bufferedMs=(\d+)/.exec(evidence)
  assert.ok(reused && Number(reused[1]) >= 1_000, 'The next clip was not buffered before selection')
  log(evidence)
})

Then('the prepared clip displays its decoded frame within two seconds of selection', { timeout: 20_000 }, async () => {
  const startup = () => adb(process.env.E2E_UDID || undefined, 'logcat', '-d', '-s', 'VideoStartup:D')
  const timings = () => [...startup().matchAll(/Selected visible decoded frame in (\d+) ms/g)].map(match => Number(match[1]))
  await eventually('selected initial and prepared clips both displayed a decoded frame', async () => timings().length >= 2, 10_000)
  const frames = timings()
  log(`PRELOAD STARTUP decoded-frame latencies: ${JSON.stringify(frames)} ms`)
  log(startup().split('\n').filter(line => line.includes('Selected visible poster in')).join('\n'))
  assert.ok(frames[1] <= 2_000, `Prepared clip took ${frames[1]}ms to display a decoded frame`)
})
