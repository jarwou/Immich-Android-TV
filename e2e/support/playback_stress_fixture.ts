import { mkdtempSync, rmSync, statSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { log } from '@giejay/android-e2e-runner/log'
import { api, immichUrl, type SeededAlbum } from './immich.js'
import { uploadVideo } from './videos.js'
import { generateStressClip, type StressClip } from './stress_clip.js'

export async function seedPlaybackStressAlbum(
  albumName: string, apiKey: string, preparedCodec?: 'h264' | 'hevc',
): Promise<SeededAlbum> {
  const directory = mkdtempSync(path.join(tmpdir(), 'immich-playback-stress-'))
  const hevc60 = process.env.E2E_STRESS_HEVC_60 === '1'
  const clips: StressClip[] = [
    { name: 'avc-4k60', duration: 30, rate: '60000/1001', encoder: 'libx264' },
    { name: hevc60 ? 'hevc-4k60' : 'hevc-4k30', duration: 36, rate: hevc60 ? '60000/1001' : '30000/1001', encoder: 'libx265' },
  ]
  const assetIds: string[] = []
  try {
    for (const [index, clip] of clips.entries()) {
      const output = path.join(directory, clip.name + (preparedCodec ? `-prepared-${preparedCodec}` : '') + '.mp4')
      await generateStressClip(clip, output, preparedCodec)
      log(`Generated moving ${clip.name}: ${clip.rate} fps, ${clip.duration}s, ${statSync(output).size} bytes (prepared: ${preparedCodec ?? 'no'})`)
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
