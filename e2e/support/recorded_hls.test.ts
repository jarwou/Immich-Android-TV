import assert from 'node:assert/strict'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import test from 'node:test'
import { startPreparedHlsProxy, type RecordedAsset } from './cached_hls.js'
import { readRecordedHls, writeRecordedHls } from './recorded_hls.js'

function asset(id = 'producer'): RecordedAsset {
  const basePath = `/api/assets/${id}/video/stream/`
  const sessionPath = basePath + '12345678-1234-1234-1234-123456789abc'
  const master = basePath + 'main.m3u8'
  const segment = sessionPath + '/8/seg_0.m4s'
  return {
    basePath, sessionPath,
    files: new Map([
      [master, { bytes: Buffer.from('#EXTM3U\nrelative playlist'), contentType: 'application/vnd.apple.mpegurl' }],
      [segment, { bytes: Buffer.from([0, 255, 1, 128]), contentType: 'video/mp4' }],
    ]),
    availabilityMs: new Map([[master, 0], [segment, 150]]),
  }
}

test('rebinds exact captured bytes and corresponding response times to a new asset', () => {
  const directory = mkdtempSync(path.join(tmpdir(), 'recorded-hls-test-'))
  try {
    const source = asset()
    writeRecordedHls(directory, [source])
    const [rebound] = readRecordedHls(directory, ['consumer'])
    assert.equal(rebound.basePath, '/api/assets/consumer/video/stream/')
    assert.equal(rebound.sessionPath, source.sessionPath.replace('producer', 'consumer'))
    assert.deepEqual([...rebound.files.values()], [...source.files.values()])
    assert.deepEqual([...rebound.availabilityMs.values()], [0, 150])
    assert.throws(() => readRecordedHls(directory, ['one', 'two']), /clip count/)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
})

test('rejects missing capture timing rather than substituting an immediately available response', async () => {
  const source = asset()
  source.availabilityMs.clear()
  await assert.rejects(startPreparedHlsProxy('http://127.0.0.1:1', [source], 0, true), /availability time/)
  const directory = mkdtempSync(path.join(tmpdir(), 'recorded-hls-test-'))
  try {
    assert.throws(() => writeRecordedHls(directory, [source]), /response time/)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
})

test('replays measured response availability instead of serving the entire stream at once', async () => {
  const source = asset()
  const proxy = await startPreparedHlsProxy('http://127.0.0.1:1', [source], 0, true)
  try {
    const base = 'http://127.0.0.1:' + proxy.port
    const start = performance.now()
    assert.equal((await fetch(base + source.basePath + 'main.m3u8')).status, 200)
    const response = await fetch(base + source.sessionPath + '/8/seg_0.m4s')
    assert.equal(response.status, 200)
    assert.ok(performance.now() - start >= 120, 'Segment was delivered earlier than its recorded time')
    assert.deepEqual(Buffer.from(await response.arrayBuffer()), Buffer.from([0, 255, 1, 128]))
    assert.equal(proxy.segmentHits.get(source.basePath), 1)
  } finally {
    await proxy.close()
  }
})

test('tracks the first HLS GET before media and starts each clip clock independently', async () => {
  const first = asset('first')
  const second = asset('second')
  const proxy = await startPreparedHlsProxy('http://127.0.0.1:1', [first, second], 0, true)
  try {
    const base = 'http://127.0.0.1:' + proxy.port
    assert.equal((await fetch(base + first.basePath + 'main.m3u8')).status, 200)
    assert.deepEqual([...proxy.requestedAssets], [first.basePath])
    assert.equal(proxy.segmentHits.get(first.basePath), 0)
    assert.equal((await fetch(base + first.sessionPath + '/8/seg_0.m4s')).status, 200)
    assert.equal(proxy.segmentHits.get(first.basePath), 1)
    assert.equal(proxy.segmentHits.get(second.basePath), 0)
    assert.ok(!proxy.requestedAssets.has(second.basePath))
    const started = performance.now()
    assert.equal((await fetch(base + second.basePath + 'main.m3u8')).status, 200)
    assert.ok(proxy.requestedAssets.has(second.basePath))
    assert.equal(proxy.segmentHits.get(second.basePath), 0)
    assert.equal((await fetch(base + second.sessionPath + '/8/seg_0.m4s')).status, 200)
    assert.ok(performance.now() - started >= 120, 'Second stream clock must start on its own request')
    assert.equal((await fetch(base + second.sessionPath, { method: 'DELETE' })).status, 204)
    assert.ok(proxy.requestedAssets.has(second.basePath), 'Closing the session must not hide prior traffic')
  } finally {
    await proxy.close()
  }
})
