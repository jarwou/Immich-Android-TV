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
export async function seedPlaybackStressAlbum(
  albumName: string, apiKey: string, preparedCodec?: 'h264' | 'hevc',
): Promise<SeededAlbum> {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-playback-stress-'))
  const hevc60 = process.env.E2E_STRESS_HEVC_60 === '1'
  const clips = [
    { name: 'avc-4k60', duration: 30, rate: '60000/1001', encoder: 'libx264' },
    { name: hevc60 ? 'hevc-4k60' : 'hevc-4k30', duration: 36, rate: hevc60 ? '60000/1001' : '30000/1001', encoder: 'libx265' },
  ]
  const assetIds: string[] = []
  try {
    for (const [index, clip] of clips.entries()) {
      const encoder = preparedCodec === 'h264' ? 'libx264' : preparedCodec === 'hevc' ? 'libx265' : clip.encoder
      const output = path.join(directory, clip.name + (preparedCodec ? `-prepared-${preparedCodec}` : '') + '.mp4')
      const extra = encoder === 'libx265'
        ? ['-x265-params', 'pools=2:frame-threads=2:log-level=error', '-tag:v', 'hvc1']
        : []
      const scale = preparedCodec ? '1920:1080' : '3840:2160'
      const bitrate = preparedCodec
        ? ['-b:v', '3104k', '-maxrate', '4500k', '-bufsize', '9000k', '-bf', '7', '-refs', '5', '-g', clip.rate === '60000/1001' ? '120' : '60']
        : ['-b:v', '14M', '-maxrate', '18M', '-bufsize', '36M']
      execFileSync('ffmpeg', [
        '-hide_banner', '-loglevel', 'error', '-y',
        '-f', 'lavfi', '-i', `testsrc2=size=1280x720:rate=${clip.rate}:duration=${clip.duration}`,
        '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo',
        '-vf', `scale=${scale}:flags=fast_bilinear,setsar=1`,
        '-c:v', encoder, '-preset', preparedCodec ? 'veryfast' : 'ultrafast', '-threads', '4', ...extra,
        ...bitrate, '-pix_fmt', 'yuv420p',
        '-c:a', 'aac', '-shortest', '-movflags', '+faststart', output,
      ], { timeout: 300_000 })
      log(`Generated moving ${scale} fixture: ${encoder}, ${clip.rate} fps, ${clip.duration}s`)
      // Fixture provisioning is not a playback timing assertion. Heavy synthetic clips can
      // take longer to generate a preview on an emulator runner; still require the exact original.
      assetIds.push(await uploadVideo(output, new Date(Date.now() - index * 60_000), false, apiKey, immichUrl(), 180_000))
    }
    const album = await api<{ id: string; albumName: string }>(
      immichUrl(), 'POST', '/albums', { albumName, assetIds }, apiKey,
    )
    return { id: album.id, name: album.albumName, assetIds }
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}
