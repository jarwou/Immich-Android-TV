import { execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { seedVideoAlbum } from './videos.js'
import type { SeededAlbum } from './immich.js'

/** A short 4K60 H.264 clip with changing colours, generated rather than stored in git. */
export async function seed4kLiveVideoAlbum(albumName: string, apiKey: string): Promise<SeededAlbum> {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-4k60-'))
  const fixture = path.join(directory, 'test-4k60.mp4')
  try {
    // Blue above orange, then orange above blue, repeatedly. A static poster cannot show both.
    const switchColours = "enable='between(t,3,6)+between(t,9,12)'"
    const filters = [
      'drawbox=x=0:y=ih/2:w=iw:h=ih/2:color=orange:t=fill',
      `drawbox=x=0:y=0:w=iw:h=ih/2:color=orange:t=fill:${switchColours}`,
      `drawbox=x=0:y=ih/2:w=iw:h=ih/2:color=blue:t=fill:${switchColours}`,
    ].join(',')
    execFileSync('ffmpeg', [
      '-hide_banner', '-loglevel', 'error', '-y',
      '-f', 'lavfi', '-i', 'color=c=blue:s=3840x2160:r=60:d=15',
      '-f', 'lavfi', '-i', 'anullsrc=r=48000:cl=stereo',
      '-vf', filters, '-c:v', 'libx264', '-preset', 'ultrafast', '-crf', '24',
      '-threads', '4', '-pix_fmt', 'yuv420p',
      '-c:a', 'aac', '-shortest', '-movflags', '+faststart', fixture,
    ], { timeout: 180_000 })
    // With offline conversion disabled, the normal playback endpoint must return the original.
    return await seedVideoAlbum(albumName, fixture, false, apiKey)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}
