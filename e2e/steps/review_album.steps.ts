import assert from 'node:assert/strict'
import { Given, Then, When } from '@cucumber/cucumber'
import { byTag, byTagMatching, dpadSelect, eventually, waitForGone, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { api, immichUrl } from '../support/immich.js'
import type { ImmichWorld } from '../support/world.js'

const reviewButton = byTagMatching('.*:id/slider_ctrl_album_review')
const reviewSheet = byTag('review_album_sheet')
const destinations = new WeakMap<ImmichWorld, { id: string; name: string }>()

Given('the Immich test server has an empty review destination {string}', async function (this: ImmichWorld, name: string) {
  const album = await api<{ id: string; albumName: string }>(
    immichUrl(), 'POST', '/albums', { albumName: name, assetIds: [] }, this.requireApiKey(),
  )
  destinations.set(this, { id: album.id, name })
  this.seededAlbums.push({ id: album.id, name, assetIds: [] })
})

When('I open the review album picker', async () => {
  await dpadSelect(reviewButton)
  await waitForVisible(reviewSheet, 15_000)
})

When('I choose review destination {string}', async function (this: ImmichWorld, name: string) {
  const album = destinations.get(this)
  assert.ok(album)
  assert.equal(album.name, name)
  const item = byTag('review_album_' + album.id)
  await waitForVisible(item, 15_000)
  await dpadSelect(item)
  await waitForGone(reviewSheet, 15_000)
})

Then('the review destination contains {int} original review clips', async function (this: ImmichWorld, count: number) {
  const destination = destinations.get(this)
  const source = this.seededAlbums.find(album => album.name === 'Album Review Source')
  assert.ok(destination && source)
  assert.equal(source.assetIds.length, 2)
  await waitForGone(reviewSheet, 15_000)
  await eventually('the destination contains the expected original source assets', async () => {
    const memberships = await Promise.all(source.assetIds.map(assetId =>
      api<Array<{ id: string }>>(immichUrl(), 'GET', '/albums?assetId=' + assetId, undefined, this.requireApiKey()),
    ))
    assert.ok(memberships.every(albums => albums.some(album => album.id === source.id)),
      'Review must not remove assets from the source album')
    const assigned = memberships.filter(albums => albums.some(album => album.id === destination.id)).length
    return assigned === count
  }, 10_000)
})

Then('the review album button has focus', async () => {
  await eventually('the add-to-album action remains ready for the next clip', async () =>
    await $(reviewButton).getAttribute('focused') === 'true', 5_000)
})
