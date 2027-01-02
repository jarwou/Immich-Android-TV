import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { log } from '@giejay/android-e2e-runner/log'
import { captureAsset, type CachedAsset } from './cached_hls.js'
import { api, immichUrl, type SeededAlbum } from './immich.js'
import { inspectLandscapeVideo } from './landscape_rotation_probe.js'
import { seedVideoAlbum, uploadVideo } from './videos.js'

export type LandscapeMode = 'lost' | 'retained' | 'baked' | 'normal' | 'server-180' | 'server-normal' | 'direct-180' | 'direct-normal' | 'direct-1080' | 'quality-native-30' | 'startup-delayed' | 'hdr-lost' | 'hdr-retained' | 'hdr-baked' | 'hdr-normal' | 'server-hdr-180' | 'server-hdr-normal'

function ffmpeg(args: string[]): void {
  execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args], { timeout: 180_000 })
}

/** A 4K60 phone-style source: labels, two constant halves and a moving centre marker. */
function createOriginal(dir: string, rotated: boolean, width: number, height: number, wideMarkers: boolean, topColour = 'blue', fps = 60, hdr = false): string {
  const stored = path.join(dir, 'stored.mp4')
  const original = path.join(dir, 'source.mp4')
  const filters = [
    'drawbox=x=0:y=ih/2:w=iw:h=ih/2:color=orange:t=fill',
    'drawtext=text=TOP:fontcolor=white:fontsize=120:x=80:y=80',
    'drawtext=text=BOTTOM:fontcolor=white:fontsize=120:x=w-tw-80:y=h-th-80',
    'drawbox=x=iw*0.3:y=ih*0.44:w=iw*0.4:h=ih*0.12:color=red:t=fill',
    // Wide marker intervals avoid sampling alias and allow UI checks before frame capture.
    `drawbox=x=iw*0.3:y=ih*0.44:w=iw*0.4:h=ih*0.12:color=lime:t=fill:enable='gte(t,${wideMarkers ? 4 : 1})'`,
    ...(rotated ? ['hflip', 'vflip'] : []),
  ]
  ffmpeg([
    '-f', 'lavfi', '-i', `color=c=${topColour}:s=${width}x${height}:r=${fps}:d=${wideMarkers ? 8 : 2}`,
    '-vf', filters.join(','), '-c:v', hdr ? 'libx265' : 'libx264', '-preset', 'ultrafast', '-threads', '4',
    ...(hdr ? [
      '-x265-params', 'pools=2:frame-threads=2:log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc',
      '-color_primaries', 'bt2020', '-color_trc', 'arib-std-b67', '-colorspace', 'bt2020nc',
    ] : []),
    '-pix_fmt', hdr ? 'yuv420p10le' : 'yuv420p', '-g', String(fps * 2), '-movflags', '+faststart', stored,
  ])
  // Stream-copy the pattern so the entire 16-second clip retains the source frame rate.
  ffmpeg([
    '-stream_loop', wideMarkers ? '1' : '7', '-display_rotation:v:0', rotated ? '180' : '0', '-i', stored,
    '-c', 'copy', '-t', '16', '-movflags', '+faststart', original,
  ])
  if (hdr) verifyHdrSource(original)
  const probe = inspectLandscapeVideo(original)
  assert.equal(probe.width, width)
  assert.equal(probe.height, height)
  assert.equal(probe.frameRate, `${fps}/1`)
  assert.equal(probe.rotation, rotated ? 180 : 0)
  assert.equal(probe.pixels, rotated ? 'inverted' : 'upright')
  assert.equal(probe.marker, 'red')
  if (!rotated) assert.equal(probe.cyanTop, topColour === 'cyan')
  log(`LANDSCAPE ROTATION source: ${JSON.stringify(probe)}`)
  if (wideMarkers) {
    for (const [position, marker] of [[0.5, 'red'], [4.5, 'green'], [8.5, 'red'], [12.5, 'green']] as const) {
      const frame = inspectLandscapeVideo(original, position)
      assert.equal(frame.marker, marker, `Stored source marker at ${position}s`)
      assert.equal(frame.pixels, probe.pixels)
      log(`LANDSCAPE ROTATION source frame ${position}s: ${frame.marker}, ${frame.pixels}`)
    }
  }
  return original
}

function verifyHdrSource(file: string): void {
  const probe = JSON.parse(execFileSync('ffprobe', [
    '-v', 'error', '-select_streams', 'v:0',
    '-show_entries', 'stream=codec_name,profile,pix_fmt,color_primaries,color_transfer,color_space',
    '-of', 'json', file,
  ], { encoding: 'utf8', timeout: 20_000 })).streams[0]
  assert.equal(probe.codec_name, 'hevc')
  assert.equal(probe.profile, 'Main 10')
  assert.equal(probe.pix_fmt, 'yuv420p10le')
  assert.equal(probe.color_primaries, 'bt2020')
  assert.equal(probe.color_transfer, 'arib-std-b67')
  assert.equal(probe.color_space, 'bt2020nc')
}

const lostMatrix = (mode: LandscapeMode) => mode === 'lost' || mode === 'hdr-lost'
const retainedMatrix = (mode: LandscapeMode) => mode === 'retained' || mode === 'hdr-retained'

/** Create the exact three ambiguous stream cases without changing any app metadata. */
function prepareHls(dir: string, original: string, assetId: string, mode: LandscapeMode): CachedAsset {
  const scaled = path.join(dir, 'scaled.mp4')
  const playlist = path.join(dir, 'playlist.m3u8')
  const hdr = mode.startsWith('hdr-')
  const toneMap = 'zscale=matrixin=2020_ncl:transferin=arib-std-b67:primariesin=2020:transfer=linear:matrix=gbr:primaries=2020:npl=100,format=gbrpf32le,tonemap=tonemap=hable:desat=0,zscale=primaries=709:transfer=709:matrix=709:range=limited,format=yuv420p'
  ffmpeg([
    ...(lostMatrix(mode) || retainedMatrix(mode) ? ['-noautorotate'] : []), '-i', original,
    '-vf', hdr ? 'scale=1920:1080,' + toneMap : 'scale=1920:1080', '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2',
    '-pix_fmt', 'yuv420p', '-g', hdr ? '60' : '120', '-sc_threshold', '0', '-movflags', '+faststart', scaled,
  ])
  // Remux with a known matrix, rather than trusting encoder propagation.
  ffmpeg([
    '-display_rotation:v:0', retainedMatrix(mode) ? '180' : '0', '-i', scaled, '-c', 'copy',
    '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0', '-hls_segment_type', 'fmp4',
    '-hls_segment_filename', path.join(dir, 'seg_%d.m4s'), playlist,
  ])
  const basePath = `/api/assets/${assetId}/video/stream/`
  const sessionPath = basePath + randomUUID()
  const variantPath = sessionPath + '/0/'
  const playlistType = 'application/vnd.apple.mpegurl'
  const files: CachedAsset['files'] = new Map()
  const master = `#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080\n${variantPath.slice(basePath.length)}playlist.m3u8\n`
  files.set(basePath + 'main.m3u8', { bytes: Buffer.from(master), contentType: playlistType })
  const media = readFileSync(playlist)
  files.set(variantPath + 'playlist.m3u8', { bytes: media, contentType: playlistType })
  const segments = media.toString().split('\n').filter(line => /^seg_\d+\.m4s$/.test(line))
  assert.ok(segments.length > 1, 'Prepared stream must contain multiple real video segments')
  for (const filename of ['init.mp4', ...segments]) {
    files.set(variantPath + filename, { bytes: readFileSync(path.join(dir, filename)), contentType: 'video/mp4' })
  }
  return { basePath, sessionPath, files }
}

function inspectHls(dir: string, hls: CachedAsset, mode: LandscapeMode) {
  const init = [...hls.files.entries()].find(([name]) => name.endsWith('/init.mp4'))?.[1]
  const segment = [...hls.files.entries()].find(([name]) => name.endsWith('/seg_0.m4s'))?.[1]
  assert.ok(init && segment, 'Actual HLS init and first media segment are required')
  const fragment = path.join(dir, 'first-fragment.mp4')
  writeFileSync(fragment, Buffer.concat([init.bytes, segment.bytes]))
  const probe = inspectLandscapeVideo(fragment)
  log(`LANDSCAPE ROTATION ${mode} HLS: ${JSON.stringify(probe)}`)
  assert.equal(probe.width, 1920)
  assert.equal(probe.height, 1080)
  assert.notEqual(probe.pixels, 'unknown', 'HLS first frame must contain the labelled source pattern')
  if (!mode.startsWith('server-')) {
    assert.equal(probe.rotation, retainedMatrix(mode) ? 180 : 0)
    assert.equal(probe.pixels, lostMatrix(mode) || retainedMatrix(mode) ? 'inverted' : 'upright')
    assert.equal(probe.frameRate, mode === 'quality-native-30' || mode.startsWith('hdr-') ? '30/1' : '60/1')
  }
  return probe
}

export async function seedLandscapeRotation(albumName: string, mode: LandscapeMode, apiKey: string):
Promise<{ album: SeededAlbum; hls?: CachedAsset }> {
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-landscape-rotation-'))
  try {
    const rotated = !['normal', 'server-normal', 'startup-delayed', 'direct-normal', 'quality-native-30', 'hdr-normal', 'server-hdr-normal'].includes(mode)
    const width = mode === 'direct-1080' ? 1920 : 3840
    const height = mode === 'direct-1080' ? 1080 : 2160
    const hdr = mode.includes('hdr-')
    const original = createOriginal(dir, rotated, width, height, mode.startsWith('direct-') || mode === 'quality-native-30', 'blue', hdr || mode === 'quality-native-30' ? 30 : 60, hdr)
    // Reuse the stress-fixture one-shot preview recovery for full-resolution landscape sources.
    // Immich must still serve the real generated preview and byte-identical original.
    const album = await seedVideoAlbum(albumName, original, false, apiKey, immichUrl(), 180_000)
    const id = album.assetIds[0]
    const asset = await api<{ width: number; height: number; exifInfo?: { orientation?: string | number } }>(
      immichUrl(), 'GET', `/assets/${id}`, undefined, apiKey,
    )
    assert.equal(asset.width, width)
    assert.equal(asset.height, height)
    // Log rather than fabricate EXIF; if Immich omits orientation 3, that is relevant evidence.
    log(`LANDSCAPE ROTATION ${mode} Immich metadata: width=${asset.width} height=${asset.height} orientation=${asset.exifInfo?.orientation ?? 'absent'}`)
    // The server's preview may be an independent upright reference. Record its actual
    // stored pixels too; do not assume the preview has applied the source display matrix.
    try {
      const response = await fetch(`${immichUrl()}/api/assets/${id}/thumbnail?size=preview`, {
        headers: { 'x-api-key': apiKey }, signal: AbortSignal.timeout(20_000),
      })
      assert.ok(response.ok, `Preview HTTP ${response.status}`)
      const preview = path.join(dir, 'preview-image')
      writeFileSync(preview, Buffer.from(await response.arrayBuffer()))
      log(`LANDSCAPE ROTATION ${mode} Immich preview: ${JSON.stringify(inspectLandscapeVideo(preview))}`)
    } catch (error) {
      log(`LANDSCAPE ROTATION ${mode} preview probe unavailable: ${String(error)}`)
    }
    if (mode.startsWith('direct-')) return { album }
    const hls = mode.startsWith('server-')
      ? await captureAsset(immichUrl(), id, apiKey)
      : prepareHls(dir, original, id, mode)
    inspectHls(dir, hls, mode)
    if (mode === 'startup-delayed') setStartupDelay(hls, 10_000)
    return { album, hls }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

function setStartupDelay(hls: CachedAsset, delayMs: number): void {
  // Delay availability, not network bandwidth or video quality.
  hls.availabilityMs = new Map([...hls.files.keys()].map(name => [name, /\.(mp4|m4s)$/.test(name) ? delayMs : 0]))
}

/** Verify each marker interval in the actual fragments delivered by the cold-switch proxy. */
function verifyColdSwitchMarkers(dir: string, hls: CachedAsset, cyan: boolean): void {
  const init = [...hls.files.entries()].find(([name]) => name.endsWith('/init.mp4'))?.[1]
  assert.ok(init, 'Cold-switch init segment is required')
  const fragment = path.join(dir, 'switch-fragment.mp4')
  for (const [index, marker] of ['red', 'red', 'green', 'green', 'red', 'red', 'green', 'green'].entries()) {
    const segment = [...hls.files.entries()].find(([name]) => name.endsWith(`/seg_${index}.m4s`))?.[1]
    assert.ok(segment, `Missing cold-switch media segment ${index}`)
    writeFileSync(fragment, Buffer.concat([init.bytes, segment.bytes]))
    const probe = inspectLandscapeVideo(fragment)
    assert.equal(probe.marker, marker, `Cold-switch segment ${index} must contain its intended marker`)
    assert.equal(probe.pixels, 'upright')
    assert.equal(probe.cyanTop, cyan)
    log(`COLD SWITCH fixture segment ${index}: ${probe.marker}, ${probe.pixels}, cyan=${probe.cyanTop}`)
  }
}

/** Distinct clips with independent cold-start clocks, regardless of viewer ordering. */
export async function seedLandscapeSwitchAlbum(albumName: string, apiKey: string,
  mode: 'normal' | 'quality-native-30' = 'normal'):
Promise<{ album: SeededAlbum; clips: Array<{ hls: CachedAsset; cyan: boolean }> }> {
  const dir = mkdtempSync(path.join(tmpdir(), 'immich-landscape-switch-'))
  try {
    const assetIds: string[] = []
    const clips: Array<{ hls: CachedAsset; cyan: boolean }> = []
    const takenAt = Date.now()
    for (const [index, colour] of ['blue', 'cyan'].entries()) {
      const native = mode === 'quality-native-30'
      // Cold transitions perform several remote/UI checks after first frame; give both
      // markers four-second windows, just like the native quality control.
      const original = createOriginal(dir, false, 3840, 2160, true, colour, native ? 30 : 60)
      const id = await uploadVideo(original, new Date(takenAt - index * 60_000), false, apiKey, immichUrl(), 180_000)
      const hls = prepareHls(dir, original, id, mode)
      const hlsProbe = inspectHls(dir, hls, mode)
      assert.equal(hlsProbe.cyanTop, index === 1)
      if (!native) verifyColdSwitchMarkers(dir, hls, index === 1)
      const response = await fetch(`${immichUrl()}/api/assets/${id}/thumbnail?size=preview`, {
        headers: { 'x-api-key': apiKey }, signal: AbortSignal.timeout(20_000),
      })
      assert.ok(response.ok, `Preview HTTP ${response.status}`)
      const preview = path.join(dir, 'switch-preview')
      writeFileSync(preview, Buffer.from(await response.arrayBuffer()))
      const previewProbe = inspectLandscapeVideo(preview)
      assert.equal(previewProbe.cyanTop, index === 1, 'The actual Immich preview must match its clip')
      assert.equal(previewProbe.pixels, 'upright')
      assetIds.push(id)
      if (!native) setStartupDelay(hls, 10_000)
      clips.push({ hls, cyan: index === 1 })
    }
    const album = await api<{ id: string; albumName: string }>(
      immichUrl(), 'POST', '/albums', { albumName, assetIds }, apiKey,
    )
    return { album: { id: album.id, name: album.albumName, assetIds }, clips }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}
