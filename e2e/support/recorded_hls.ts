/** Transfer actual HLS bytes and HTTP response timing between isolated CI runners. */
import assert from 'node:assert/strict'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import type { RecordedAsset } from './cached_hls.js'

type RecordedFile = { relativePath: string; contentType: string; readyMs: number }
type RecordedClip = { session: string; files: RecordedFile[] }
type Manifest = { version: 1; clips: RecordedClip[] }

function relativePath(asset: RecordedAsset, name: string): string {
  assert.ok(name.startsWith(asset.basePath), 'Recorded HLS path was outside its asset')
  return name.slice(asset.basePath.length)
}

function validateFile(session: string, file: RecordedFile): void {
  assert.match(session, /^[0-9a-f-]{36}$/)
  assert.ok(file.relativePath === 'main.m3u8' ||
    (file.relativePath.startsWith(session + '/') &&
      /^\d+\/(playlist\.m3u8|init\.mp4|seg_\d+\.m4s)$/.test(file.relativePath.slice(session.length + 1))),
  'Unexpected recorded HLS file')
  assert.ok(Number.isFinite(file.readyMs) && file.readyMs >= 0, 'Invalid recorded response time')
  assert.ok(['application/vnd.apple.mpegurl', 'video/mp4'].includes(file.contentType), 'Unexpected HLS content type')
}

export function writeRecordedHls(directory: string, assets: RecordedAsset[]): void {
  mkdirSync(directory, { recursive: true })
  const clips = assets.map((asset, clipIndex) => {
    const session = relativePath(asset, asset.sessionPath)
    const folder = path.join(directory, String(clipIndex))
    mkdirSync(folder, { recursive: true })
    const files = [...asset.files.entries()].map(([name, response], fileIndex) => {
      const readyMs = asset.availabilityMs.get(name)
      assert.ok(readyMs !== undefined, 'Missing recorded HLS response time')
      const file = { relativePath: relativePath(asset, name), contentType: response.contentType, readyMs }
      validateFile(session, file)
      assert.ok(response.bytes.length > 0, 'Empty recorded HLS file')
      writeFileSync(path.join(folder, String(fileIndex)), response.bytes)
      return file
    })
    return { session, files }
  })
  const manifest: Manifest = { version: 1, clips }
  writeFileSync(path.join(directory, 'manifest.json'), JSON.stringify(manifest, null, 2))
}

/** Rebind the producer's relative HLS URLs to the newly seeded consumer-side album. */
export function readRecordedHls(directory: string, assetIds: string[]): RecordedAsset[] {
  const manifest = JSON.parse(readFileSync(path.join(directory, 'manifest.json'), 'utf8')) as Manifest
  assert.equal(manifest.version, 1, 'Unknown recorded HLS format')
  assert.equal(manifest.clips.length, assetIds.length, 'Recorded HLS clip count does not match the album')
  return manifest.clips.map((clip, clipIndex) => {
    const basePath = '/api/assets/' + encodeURIComponent(assetIds[clipIndex]) + '/video/stream/'
    const files: RecordedAsset['files'] = new Map()
    const availabilityMs = new Map<string, number>()
    const folder = path.join(directory, String(clipIndex))
    clip.files.forEach((file, fileIndex) => {
      validateFile(clip.session, file)
      const name = basePath + file.relativePath
      assert.ok(!files.has(name), 'Duplicate recorded HLS file')
      const bytes = readFileSync(path.join(folder, String(fileIndex)))
      assert.ok(bytes.length > 0, 'Empty recorded HLS file')
      files.set(name, { bytes, contentType: file.contentType })
      availabilityMs.set(name, file.readyMs)
    })
    assert.ok(files.has(basePath + 'main.m3u8'), 'Recorded HLS is missing the master playlist')
    return { basePath, sessionPath: basePath + clip.session, files, availabilityMs }
  })
}
