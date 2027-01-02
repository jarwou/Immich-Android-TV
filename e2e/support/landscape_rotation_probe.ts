import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import type { Rgb, ScreenPixels } from './screen_pixels.js'

export type LandscapeOrientation = 'upright' | 'inverted' | 'unknown'
export type LandscapeMarker = 'red' | 'green' | 'unknown'

const GAP = 80
const blue = (pixel: Rgb): boolean => pixel.b - pixel.r > GAP
const orange = (pixel: Rgb): boolean => pixel.r - pixel.b > GAP
const MARKER_GAP = 120
const red = (pixel: Rgb): boolean => pixel.r - pixel.g > MARKER_GAP && pixel.r - pixel.b > MARKER_GAP
const green = (pixel: Rgb): boolean => pixel.g - pixel.r > MARKER_GAP && pixel.g - pixel.b > MARKER_GAP

/** Two points per half reject sideways, blank and mixed frames. */
export function landscapeOrientation(screen: ScreenPixels): LandscapeOrientation {
  const top = [screen.at(0.35, 0.30), screen.at(0.65, 0.30)]
  const bottom = [screen.at(0.35, 0.70), screen.at(0.65, 0.70)]
  if (top.every(blue) && bottom.every(orange)) return 'upright'
  if (top.every(orange) && bottom.every(blue)) return 'inverted'
  return 'unknown'
}

/** The centred marker changes colour independently of the stored rotation. */
export function landscapeMarker(screen: ScreenPixels): LandscapeMarker {
  const points = [screen.at(0.42, 0.49), screen.at(0.58, 0.51)]
  if (points.every(red)) return 'red'
  if (points.every(green)) return 'green'
  return 'unknown'
}

/** Two points identify the cyan clip, irrespective of its album position. */
export function hasCyanLandscapeTop(screen: ScreenPixels): boolean {
  return [screen.at(0.35, 0.30), screen.at(0.65, 0.30)]
    .every(pixel => pixel.g - pixel.r > GAP && pixel.b - pixel.r > GAP)
}

/** Reject mixed cyan/blue, blank and transition frames when expecting the blue clip. */
export function hasBlueLandscapeTop(screen: ScreenPixels): boolean {
  return [screen.at(0.35, 0.30), screen.at(0.65, 0.30)]
    .every(pixel => blue(pixel) && pixel.g - pixel.r <= GAP)
}

type VideoProbe = {
  width: number
  height: number
  avg_frame_rate: string
  side_data_list?: { rotation?: number }[]
}

const SAMPLE_SIZE = 40

/** Inspect the stored pixels, not FFmpeg's automatically rotated presentation. */
export function inspectLandscapeVideo(file: string, positionSeconds = 0) {
  const info = JSON.parse(execFileSync('ffprobe', [
    '-v', 'error', '-select_streams', 'v:0',
    '-show_entries', 'stream=width,height,avg_frame_rate:stream_side_data=rotation',
    '-of', 'json', file,
  ], { encoding: 'utf8', timeout: 20_000 })) as { streams: VideoProbe[] }
  const stream = info.streams[0]
  assert.ok(stream, 'Video probe did not return a video track')
  const bytes = execFileSync('ffmpeg', [
    '-hide_banner', '-loglevel', 'error', '-ss', String(positionSeconds), '-noautorotate', '-i', file, '-map', '0:v:0',
    '-frames:v', '1', '-vf', `scale=${SAMPLE_SIZE}:${SAMPLE_SIZE}`, '-pix_fmt', 'rgb24',
    '-f', 'rawvideo', 'pipe:1',
  ], { timeout: 30_000 })
  assert.equal(bytes.length, SAMPLE_SIZE * SAMPLE_SIZE * 3, 'Expected a decoded first frame')
  const pixels: ScreenPixels = {
    at(x, y) {
      const offset = (Math.floor(y * (SAMPLE_SIZE - 1)) * SAMPLE_SIZE + Math.floor(x * (SAMPLE_SIZE - 1))) * 3
      return { r: bytes[offset], g: bytes[offset + 1], b: bytes[offset + 2] }
    },
  }
  const angle = stream.side_data_list?.find(data => data.rotation !== undefined)?.rotation ?? 0
  return {
    width: stream.width, height: stream.height, frameRate: stream.avg_frame_rate,
    rotation: ((angle % 360) + 360) % 360,
    pixels: landscapeOrientation(pixels), marker: landscapeMarker(pixels), cyanTop: hasCyanLandscapeTop(pixels),
  }
}
