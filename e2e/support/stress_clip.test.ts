import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import test from 'node:test'
import { generateStressClip } from './stress_clip.js'

test('generates 4K60 AVC and HEVC while allowing HTTP socket callbacks to run', async () => {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-stress-fixture-test-'))
  try {
    for (const encoder of ['libx264', 'libx265'] as const) {
      const output = path.join(directory, encoder + '.mp4')
      let eventLoopServiced = false
      const timer = setTimeout(() => { eventLoopServiced = true }, 20)
      try {
        await generateStressClip({ name: encoder, duration: 0.5, rate: '60000/1001', encoder }, output)
        assert.ok(eventLoopServiced, 'Encoder blocked connection and timer callbacks')
      } finally {
        clearTimeout(timer)
      }
      const stream = JSON.parse(execFileSync('ffprobe', [
        '-v', 'error', '-select_streams', 'v:0', '-show_entries',
        'stream=codec_name,width,height,avg_frame_rate', '-of', 'json', output,
      ], { encoding: 'utf8', timeout: 15_000 })).streams[0]
      assert.equal(stream.codec_name, encoder === 'libx264' ? 'h264' : 'hevc')
      assert.equal(stream.width, 3840)
      assert.equal(stream.height, 2160)
      assert.equal(stream.avg_frame_rate, '60000/1001')
    }
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
})
