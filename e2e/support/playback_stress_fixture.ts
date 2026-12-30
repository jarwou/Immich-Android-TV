import { execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { log } from '@giejay/android-e2e-runner/log'
import { api, immichUrl, type SeededAlbum } from './immich.js'
import { uploadVideo } from './videos.js'

// Motion throughout the frame, unlike the solid colour compatibility fixtures.
// The 720p pattern is upscaled before encoding to exercise real 4K decoding
// without the expense of synthesising every pixel procedurally.
export async function seedPlaybackStressAlbum(albumName: string, apiKey: string): Promise<SeededAlbum> {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-playback-stress-'))
  const clips = [
    { name: 'avc-4k60', duration: 30, rate: '60000/1001', encoder: 'libx264' },
    { name: 'hevc-4k30', duration: 36, rate: '30000/1001', encoder: 'libx265' },
  ]
  const assetIds: string[] = []
  try {
    for (const [index, clip] of clips.entries()) {
      const output = path.join(directory, clip.name + '.mp4')
      const extra = clip.encoder === 'libx265'
        ? ['-x265-params', 'pools=2:frame-threads=2:log-level=error', '-tag:v', 'hvc1']
        : []
      execFileSync('ffmpeg', [
        '-hide_banner', '-loglevel', 'error', '-y',
        '-f', 'lavfi', '-i', `testsrc2=size=1280x720:rate=${clip.rate}:duration=${clip.duration}`,
        '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo',
        '-vf', 'scale=3840:2160:flags=fast_bilinear,setsar=1',
        '-c:v', clip.encoder, '-preset', 'ultrafast', '-threads', '4', ...extra,
        '-b:v', '14M', '-maxrate', '18M', '-bufsize', '36M', '-pix_fmt', 'yuv420p',
        '-c:a', 'aac', '-shortest', '-movflags', '+faststart', output,
      ], { timeout: 300_000 })
      log(`Generated moving 4K fixture: ${clip.name}, ${clip.duration}s`)
      assetIds.push(await uploadVideo(output, new Date(Date.now() - index * 60_000), false, apiKey, immichUrl()))
    }
    const album = await api<{ id: string; albumName: string }>(
      immichUrl(), 'POST', '/albums', { albumName, assetIds }, apiKey,
    )
    return { id: album.id, name: album.albumName, assetIds }
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}
