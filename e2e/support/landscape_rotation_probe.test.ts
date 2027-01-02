import assert from 'node:assert/strict'
import { test } from 'node:test'
import { hasBlueLandscapeTop, hasCyanLandscapeTop, landscapeMarker, landscapeOrientation } from './landscape_rotation_probe.js'
import { orderedLandscapeClips } from './landscape_switch_order.js'
import type { Rgb, ScreenPixels } from './screen_pixels.js'

const BLUE = { r: 0, g: 0, b: 255 }
const ORANGE = { r: 255, g: 160, b: 0 }
const RED = { r: 255, g: 0, b: 0 }
const GREEN = { r: 0, g: 255, b: 0 }
const BLACK = { r: 0, g: 0, b: 0 }

function sample(top: Rgb, bottom: Rgb, marker: Rgb): ScreenPixels {
  return { at: (_x, y) => y < 0.4 ? top : y > 0.6 ? bottom : marker }
}

test('distinguishes baked upright pixels from unrotated inverted pixels at identical dimensions', () => {
  assert.equal(landscapeOrientation(sample(BLUE, ORANGE, RED)), 'upright')
  assert.equal(landscapeOrientation(sample(ORANGE, BLUE, RED)), 'inverted')
  assert.equal(landscapeOrientation(sample(BLACK, BLACK, RED)), 'unknown')
})

test('a sideways or mixed frame cannot pass the landscape orientation probe', () => {
  assert.equal(landscapeOrientation({ at: (x) => x < 0.5 ? BLUE : ORANGE }), 'unknown')
  assert.equal(landscapeOrientation(sample(BLUE, BLUE, RED)), 'unknown')
})

test('the moving marker is recognised in either orientation but not on blank or mixed frames', () => {
  assert.equal(landscapeMarker(sample(BLUE, ORANGE, RED)), 'red')
  assert.equal(landscapeMarker(sample(ORANGE, BLUE, GREEN)), 'green')
  assert.equal(landscapeMarker(sample(BLUE, ORANGE, BLACK)), 'unknown')
  assert.equal(landscapeMarker({ at: x => x < 0.5 ? RED : GREEN }), 'unknown')
})

test('blue and cyan clips cannot be mistaken for one another', () => {
  assert.equal(hasCyanLandscapeTop(sample({ r: 0, g: 255, b: 255 }, ORANGE, RED)), true)
  assert.equal(hasCyanLandscapeTop(sample(BLUE, ORANGE, RED)), false)
  assert.equal(hasCyanLandscapeTop(sample(BLACK, ORANGE, RED)), false)
  assert.equal(hasBlueLandscapeTop(sample(BLUE, ORANGE, RED)), true)
  assert.equal(hasBlueLandscapeTop(sample({ r: 0, g: 255, b: 255 }, ORANGE, RED)), false)
  assert.equal(hasBlueLandscapeTop(sample(BLACK, ORANGE, RED)), false)
  const mixed: ScreenPixels = { at: x => x < 0.5 ? BLUE : { r: 0, g: 255, b: 255 } }
  assert.equal(hasBlueLandscapeTop(mixed), false)
  assert.equal(hasCyanLandscapeTop(mixed), false)
})

test('cold destination follows actual album order rather than upload order', () => {
  const clips = [{ id: 'blue', cyan: false }, { id: 'cyan', cyan: true }]
  assert.deepEqual(orderedLandscapeClips(clips, ['cyan', 'blue']), [clips[1], clips[0]])
  assert.deepEqual(orderedLandscapeClips(clips, ['blue', 'cyan']), clips)
  assert.throws(() => orderedLandscapeClips(clips, ['blue', 'blue']), /duplicate/)
  assert.throws(() => orderedLandscapeClips(clips, ['blue', 'other']), /seeded fixtures/)
})
