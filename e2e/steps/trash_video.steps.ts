import assert from 'node:assert/strict'
import { Given, Then, When } from '@cucumber/cucumber'
import { byTag, byTagMatching, dpadSelect, eventually, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { api, immichUrl } from '../support/immich.js'
import { seedTrashVideoAlbum } from '../support/videos.js'
import type { ImmichWorld } from '../support/world.js'

const trashButton = byTagMatching('.*:id/slider_ctrl_trash')

async function countTrashed(world: ImmichWorld): Promise<number> {
  const ids = world.seededAlbums.at(-1)?.assetIds ?? []
  assert.equal(ids.length, 2)
  const assets = await Promise.all(ids.map(id =>
    api<{ isTrashed: boolean }>(immichUrl(), 'GET', `/assets/${id}`, undefined, world.requireApiKey()),
  ))
  return assets.filter(asset => asset.isTrashed).length
}

Given(
  'the Immich test server has an album {string} with two disposable videos',
  { timeout: 180_000 },
  async function (this: ImmichWorld, albumName: string) {
    const flags = await api<{ trash: boolean }>(immichUrl(), 'GET', '/server/features', undefined, this.requireApiKey())
    assert.equal(flags.trash, true)
    this.seededAlbums.push(await seedTrashVideoAlbum(albumName, this.requireApiKey()))
  },
)

When('I select the Move to Trash button', async () => {
  await dpadSelect(trashButton)
})

Then('exactly one seeded video is in Trash', async function (this: ImmichWorld) {
  await eventually('one video was trashed', async () => (await countTrashed(this)) === 1, 10_000)
})

Then('the next video has the Move to Trash button focused', async () => {
  await eventually('bin remains focused on the next video', async () => {
    const button = await $(trashButton)
    return await button.isExisting() && await button.getAttribute('focused') === 'true'
  }, 5_000)
})

Then('both seeded videos are in Trash and the album grid is visible', async function (this: ImmichWorld) {
  await eventually('both videos were trashed', async () => (await countTrashed(this)) === 2, 10_000)
  await waitForVisible(byTag('album_details_screen'), 15_000)
})

Then('both videos can be restored from Trash', async function (this: ImmichWorld) {
  const ids = this.seededAlbums.at(-1)?.assetIds ?? []
  await api(immichUrl(), 'POST', '/trash/restore/assets', { ids }, this.requireApiKey())
  await eventually('both videos were restored', async () => (await countTrashed(this)) === 0, 10_000)
})
