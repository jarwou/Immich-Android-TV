import assert from 'node:assert/strict'
import { $, $$ } from '@wdio/globals'
import { Given, Then, When } from '@cucumber/cucumber'
import { clearAndLaunchApp } from '@giejay/android-e2e-runner/device'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byTag, byTagMatching, byText, dpadSelect, eventually, moveFocusTo, pressKey, waitForGone, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { api, immichUrl } from '../support/immich.js'
import { chooseApiKeySignIn, enterServerAndKey } from '../support/sign_in.js'
import type { ImmichWorld } from '../support/world.js'

const MAX_STARTUP_MS = 10_000

const startTimeByWorld = new WeakMap<ImmichWorld, number>()

Given('the app is signed in with all seeded albums selected for the screensaver', { timeout: 10 * 60_000 }, async function (this: ImmichWorld) {
  const albums = await api<Array<{ id: string }>>(immichUrl(), 'GET', '/albums', undefined, this.requireApiKey())
  assert.ok(albums.length >= 60, `Expected at least 60 seeded albums, found ${albums.length}`)
  if (process.env.E2E_OPTIMIZED === '1') {
    // The release APK intentionally does not accept debug authentication or preference extras.
    await chooseApiKeySignIn()
    await enterServerAndKey(this.serverUrlFromDevice, this.requireApiKey())
    await waitForVisible(byText('Albums'), 30_000)
    await openScreensaverSettings()
    await dpadSelect(byTag('pref_row_screensaver_albums'))
    await waitForVisible(byTag('albums_screen'), 60_000)
    await selectSeededAlbums(albums.map((album) => album.id))
    // Back from a scrolled grid first returns to its top, then closes the picker.
    await pressKey(Key.Back)
    await browser.pause(400)
    if (await $(byTag('albums_screen')).isDisplayed()) await pressKey(Key.Back)
    await waitForVisible(byTag('pref_row_screensaver_albums'))
    // The debug launch extras also set ALBUMS; reproduce that preference through the real UI.
    await dpadSelect(byTag('pref_row_screensaver_type'))
    await waitForVisible(byTag('pref_option_screensaver_type=ALBUMS'))
    await dpadSelect(byTag('pref_option_screensaver_type=ALBUMS'))
    await eventually('screensaver type is Albums', async () =>
      await $(byTag('pref_row_screensaver_type')).$(byText('Albums')).isExisting())
    await waitForVisible(byTag('pref_row_screensaver_albums'))
  } else {
    clearAndLaunchApp({
      extras: {
        e2e_host_name: this.serverUrlFromDevice,
        e2e_api_key: this.requireApiKey(),
        e2e_screensaver_albums: albums.map((a) => a.id).join(','),
      },
    })
    await waitForVisible(byText('Albums'), 30_000)
  }
})

async function openScreensaverSettings(): Promise<void> {
  if (await $(byTag('pref_row_screensaver_albums')).isDisplayed()) return
  await dpadSelect(byTag('nav_item_SETTINGS'))
  await waitForVisible(byTag('settings_hub_screen'))
  await dpadSelect(byTag('settings_category_SCREENSAVER'))
  await waitForVisible(byTag('pref_row_screensaver_albums'))
}

async function selectSeededAlbums(ids: string[]): Promise<void> {
  const remaining = new Set(ids.map((id) => `album_card_${id}`))
  // A wildcard matches multiple visible cards; use the collection rather than a strict single-element wait.
  await eventually('at least one album card is available', async () =>
    (await $$(byTagMatching('album_card_.*'))).length > 0, 30_000)
  let noProgress = 0
  // Keep each selection on the real picker. Its grid is lazy, so only use currently displayed cards.
  while (remaining.size > 0) {
    const before = remaining.size
    const cards = await $$(byTagMatching('album_card_.*'))
    const visibleTags: string[] = []
    for (const card of cards) {
      if (!(await card.isDisplayed())) continue
      const tag = await card.getAttribute('resource-id')
      if (tag && remaining.has(tag)) visibleTags.push(tag)
    }
    for (const tag of visibleTags) {
      await dpadSelect(byTag(tag))
      remaining.delete(tag)
    }
    if (remaining.size === 0) break
    noProgress = remaining.size === before ? noProgress + 1 : 0
    assert.ok(noProgress < 5, `Album picker stopped making progress with ${remaining.size} albums left`)
    await pressKey(Key.Down)
    await browser.pause(300)
  }
}

When('I open the Screensaver settings category', openScreensaverSettings)

When('I start the screensaver from Settings', async function (this: ImmichWorld) {
  const startNow = byTag('pref_row_screensaver_start_now')
  // Returning from the lazy album picker can leave Start now above the visible rows.
  if (!(await $(startNow).isDisplayed())) {
    await moveFocusTo(byTag('pref_row_screensaver_type'))
    for (let i = 0; i < 4 && !(await $(startNow).isDisplayed()); i++) {
      await pressKey(Key.Up)
    }
  }
  await waitForVisible(startNow)
  startTimeByWorld.set(this, Date.now())
  await dpadSelect(startNow)
})

Then('the screensaver slider appears quickly', async function (this: ImmichWorld) {
  const startedAt = startTimeByWorld.get(this)
  assert.ok(startedAt !== undefined, 'Expected screensaver start timestamp for this scenario')
  await waitForGone(byTag('settings_hub_screen'), MAX_STARTUP_MS)
  await waitForVisible(byTagMatching('.*:id/pager'), MAX_STARTUP_MS)
  const elapsedMs = Date.now() - startedAt
  console.log(`[screensaver-album-startup] screensaver slider appeared in ${elapsedMs} ms`)
  assert.ok(elapsedMs < MAX_STARTUP_MS, `Screensaver took ${elapsedMs} ms to start (limit ${MAX_STARTUP_MS} ms)`)
})
