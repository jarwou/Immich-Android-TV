import assert from 'node:assert/strict'
import test from 'node:test'
import { shouldRequeuePreview } from './preview_provisioning.js'

test('requeues only a persistent missing preview', () => {
  assert.equal(shouldRequeuePreview(404, 29_999, false), false)
  assert.equal(shouldRequeuePreview(404, 30_000, false), true)
  assert.equal(shouldRequeuePreview(404, 120_000, true), false)
  assert.equal(shouldRequeuePreview(200, 60_000, false), false)
  assert.equal(shouldRequeuePreview(401, 60_000, false), false)
  assert.equal(shouldRequeuePreview(500, 60_000, false), false)
})
