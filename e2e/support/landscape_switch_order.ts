import assert from 'node:assert/strict'

/** The album search order, not upload order, determines which clip starts cold. */
export function orderedLandscapeClips<T extends { id: string }>(clips: readonly T[], ids: readonly string[]): [T, T] {
  assert.equal(clips.length, 2, 'Expected exactly two distinct landscape fixtures')
  assert.equal(ids.length, 2, 'Expected exactly two assets from album search')
  assert.notEqual(ids[0], ids[1], 'Album search returned duplicate assets')
  const first = clips.find(clip => clip.id === ids[0])
  const second = clips.find(clip => clip.id === ids[1])
  assert.ok(first && second, 'Album search did not return the two seeded fixtures')
  return [first, second]
}
