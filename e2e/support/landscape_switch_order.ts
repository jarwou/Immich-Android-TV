import assert from 'node:assert/strict'

export type LandscapeClip = { path: string; cyan: boolean }

/** Identify the actual selected clip using media traffic, not API or upload order. */
export function identifyColdLandscapeSwitch(clips: readonly LandscapeClip[], hits: ReadonlyMap<string, number>,
  requested: ReadonlySet<string>): [LandscapeClip, LandscapeClip] {
  assert.equal(clips.length, 2, 'Expected exactly two seeded landscape clips')
  assert.notEqual(clips[0].path, clips[1].path, 'Expected distinct HLS paths')
  assert.notEqual(clips[0].cyan, clips[1].cyan, 'Expected distinct clip colours')
  const active = clips.filter(clip => (hits.get(clip.path) ?? 0) > 0)
  assert.equal(active.length, 1, 'Exactly one clip must have received HLS media')
  const first = active[0]
  const destination = clips.find(clip => clip.path !== first.path)!
  assert.ok(requested.has(first.path), 'The active clip must have requested its own stream')
  assert.ok(!requested.has(destination.path), 'Destination must not have requested HLS before selection')
  return [first, destination]
}
