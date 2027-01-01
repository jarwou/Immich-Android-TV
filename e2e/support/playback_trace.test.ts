import assert from 'node:assert/strict'
import test from 'node:test'
import { measurePlaybackWindow, parsePlaybackWindow } from './playback_trace.js'

const line = (wall: number, media: number, player = '1') =>
  `sample player=${player} wall=${wall} media=${media} duration=30000 buffered=20000 state=3`
const makeLogs = (rows: string[]) => ['begin-test', ...rows, 'end-test'].join('\n')

test('measures actual progression across the whole marked interval', () => {
  const rows = Array.from({ length: 17 }, (_, i) => line(i * 500, 3000 + i * 500))
  const samples = parsePlaybackWindow([line(1, 1), makeLogs(rows), line(99000, 99000)].join('\n'), 'test')
  assert.deepEqual(measurePlaybackWindow(samples), { spanMs: 8000, rate: 1, longestStall: 0, maxSampleGap: 500 })
})

test('reports slow playback and a freeze without dropping the stalled samples', () => {
  const rows = Array.from({ length: 17 }, (_, i) => line(i * 500, 1000 + Math.max(0, i - 6) * 500))
  const measurement = measurePlaybackWindow(parsePlaybackWindow(makeLogs(rows), 'test'))
  assert.equal(measurement.rate, 0.625)
  assert.equal(measurement.longestStall, 3000)
})

test('rejects a partial trace or a change to another clip', () => {
  assert.throws(() => parsePlaybackWindow('begin-test\nend-test', 'test'), /Too few/)
  assert.throws(() => parsePlaybackWindow(makeLogs([line(0, 0), line(500, 500), line(1000, 1000), line(1500, 1500, '2')]), 'test'),
    /changed clips/)
  assert.throws(() => parsePlaybackWindow('begin-test', 'test'), /Missing/)
})
